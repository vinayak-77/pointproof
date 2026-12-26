import hashlib
from decimal import Decimal
from pathlib import Path
from typing import Any

import anthropic
import httpx2
import pytest

from app.errors import PermanentError, RetryableError
from app.extraction.config import Price, load_models
from app.extraction.costs import cost_micros, worst_case_micros
from app.extraction.extract import ExtractHandler, cache_key
from app.extraction.llm import FALLBACK_BETA, ClaudeExtractor
from app.extraction.prompt import PROMPT_VERSION
from app.object_store import MemoryObjectStore
from tests.llm_fakes import FakeAnthropic, recorded

HTML = (Path(__file__).parent / "fixtures" / "demo-bank" / "gold-features.html").read_bytes()
SHA = hashlib.sha256(HTML).hexdigest()
MODELS = load_models()


def job() -> dict:
    return {
        "id": 21,
        "type": "terms.extract",
        "payload": {
            "card_id": 1,
            "card_slug": "demo-bank-gold",
            "refresh_id": 4,
            "documents": [
                {
                    "source_document_id": 9,
                    "url": "https://www.demo-bank.example/cards/gold",
                    "kind": "html",
                    "sha256": SHA,
                    "object_key": f"raw/{SHA}",
                }
            ],
        },
    }


class Setup:
    def __init__(self, fake_core, spent_micros: int = 0, client: Any = None, mocked: bool = False):
        def route(method, path, body):
            if path == "/internal/llm-calls/total":
                return 200, {"purpose": "extract", "cost_usd_micros": spent_micros, "calls": 0}
            if path == "/internal/rule-drafts":
                return 202, {"rule_set_id": 5, "status": "in_review"}
            return 200, {}

        self.core = fake_core(route)
        self.store = MemoryObjectStore()
        self.store.objects[f"raw/{SHA}"] = (HTML, "text/html")
        self.client = client or FakeAnthropic()
        extractor = ClaudeExtractor(self.client, MODELS.extract)
        self.handler = ExtractHandler(
            self.core.client,
            self.store,
            extractor,
            MODELS,
            Decimal("5"),
            free_model="mock" if mocked else None,
        )

    def calls(self, path: str) -> list:
        return [body for _, p, body in self.core.calls if p == path]


def test_cost_is_integer_micro_dollars() -> None:
    sonnet = MODELS.prices["claude-sonnet-5-5"]
    assert cost_micros(sonnet, 35_000, 8_000) == 150_000
    assert (
        cost_micros(Price(Decimal("0.1"), Decimal("0.5"), Decimal("0.1")), 3, 1) == 1
    )  # 0.8 rounds up


def test_worst_case_uses_the_priciest_model_and_full_output() -> None:
    # 100,000 chars -> 50,000 tokens at $4/M input + 32,000 tokens at $20/M output.
    assert worst_case_micros(MODELS.prices, 100_000, 32_000) == 50_000 * 4 + 32_000 * 20


@pytest.mark.anyio
async def test_extracts_logs_cost_stores_cache_and_posts_the_draft(fake_core) -> None:
    s = Setup(fake_core)
    result = await s.handler(job())

    # The normalised text went to core before the model was asked.
    paths = [p for _, p, _ in s.core.calls]
    assert paths.index("/internal/source-documents/9/text") < paths.index("/internal/llm-calls")
    text = s.calls("/internal/source-documents/9/text")[0]["text"]
    assert "Earn 4 Reward Points per ₹150 spent on all retail purchases." in text

    (call,) = s.calls("/internal/llm-calls")
    assert call["cost_usd_micros"] == 150_000
    assert call["cache_hit"] is False
    assert (call["model"], call["input_tokens"], call["output_tokens"]) == (
        "claude-sonnet-5-5",
        35_000,
        8_000,
    )

    (draft,) = s.calls("/internal/rule-drafts")
    extraction = draft["extraction"]
    keys = {
        "base",
        "dining-10x",
        "dining-cap",
        "no-fuel-rent-wallet",
        "statement-credit",
        "fees",
    }
    assert {c["rule_key"] for c in extraction["citations"]} == keys
    assert draft["prompt_version"] == PROMPT_VERSION
    assert result["cache_hit"] is False and result["rule_set_id"] == 5

    key = cache_key([SHA], PROMPT_VERSION, "claude-sonnet-5-5")
    assert f"extractions/{key}.json" in s.store.objects


@pytest.mark.anyio
async def test_request_uses_streaming_structured_output_and_refusal_fallback(fake_core) -> None:
    s = Setup(fake_core)
    await s.handler(job())
    (kwargs,) = s.client.calls
    assert kwargs["model"] == "claude-sonnet-5-5"
    assert kwargs["max_tokens"] == 32_000
    assert kwargs["betas"] == [FALLBACK_BETA] and kwargs["fallbacks"] == "default"
    assert kwargs["output_config"]["effort"] == "high"
    assert kwargs["output_config"]["format"]["type"] == "json_schema"
    assert "Earn 4 Reward Points" not in kwargs["system"]
    assert "Earn 4 Reward Points" in kwargs["messages"][0]["content"]


@pytest.mark.anyio
async def test_second_run_is_a_cache_hit_with_no_model_call(fake_core) -> None:
    s = Setup(fake_core)
    await s.handler(job())
    second = await s.handler(job())

    assert len(s.client.calls) == 1
    calls = s.calls("/internal/llm-calls")
    assert calls[1]["cache_hit"] is True and calls[1]["cost_usd_micros"] == 0
    assert second["cache_hit"] is True
    assert len(s.calls("/internal/rule-drafts")) == 2


@pytest.mark.anyio
async def test_budget_stop_makes_no_model_call(fake_core) -> None:
    s = Setup(fake_core, spent_micros=4_950_000)
    with pytest.raises(PermanentError, match="budget"):
        await s.handler(job())
    assert s.client.calls == []
    assert s.calls("/internal/llm-calls") == []


@pytest.mark.anyio
async def test_under_budget_still_calls(fake_core) -> None:
    s = Setup(fake_core, spent_micros=1_000_000)
    await s.handler(job())
    assert len(s.client.calls) == 1


@pytest.mark.anyio
@pytest.mark.parametrize("stop", ["max_tokens", "refusal"])
async def test_unusable_stop_is_permanent_but_still_logged(fake_core, stop) -> None:
    s = Setup(fake_core, client=FakeAnthropic(recorded(stop_reason=stop)))
    with pytest.raises(PermanentError):
        await s.handler(job())
    (call,) = s.calls("/internal/llm-calls")
    assert call["stop_reason"] == stop and call["cost_usd_micros"] == 150_000
    assert s.calls("/internal/rule-drafts") == []
    assert not any(k.startswith("extractions/") for k in s.store.objects)


@pytest.mark.anyio
async def test_answer_that_does_not_match_the_model_is_permanent(fake_core) -> None:
    s = Setup(fake_core, client=FakeAnthropic(recorded(output='{"rule_set": {}}')))
    with pytest.raises(PermanentError, match="does not match"):
        await s.handler(job())
    assert len(s.calls("/internal/llm-calls")) == 1


@pytest.mark.anyio
async def test_fallback_model_is_logged_and_charged_at_its_price(fake_core) -> None:
    s = Setup(fake_core, client=FakeAnthropic(recorded(model="claude-opus-5-5")))
    await s.handler(job())
    (call,) = s.calls("/internal/llm-calls")
    assert call["model"] == "claude-opus-5-5"
    assert call["cost_usd_micros"] == 35_000 * 4 + 8_000 * 20


@pytest.mark.anyio
async def test_overloaded_api_is_retryable(fake_core) -> None:
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    error = anthropic.APIStatusError(
        "overloaded", response=httpx2.Response(529, request=request), body=None
    )
    s = Setup(fake_core, client=FakeAnthropic(error=error))
    with pytest.raises(RetryableError):
        await s.handler(job())
