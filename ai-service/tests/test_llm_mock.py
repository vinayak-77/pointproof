import json
from types import SimpleNamespace

import pytest

from app.errors import PermanentError
from app.extraction.extract import cache_key
from app.extraction.prompt import PROMPT_VERSION
from app.llm.mock import MODEL, MockAnthropic, client_for
from tests.test_extract import MODELS, SHA, Setup, job


def write(folder, name: str, data: dict) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{name}.json").write_text(json.dumps(data))


@pytest.mark.anyio
async def test_the_first_matching_recording_answers_and_default_catches_the_rest(tmp_path) -> None:
    write(tmp_path / "chat", "default", {"output": "I can only answer about your cards."})
    write(tmp_path / "chat", "dining", {"match": "dinner", "output": {"answer": "dining"}})
    client = MockAnthropic("chat", root=tmp_path)

    ask = [{"role": "user", "content": "Which card for dinner?"}]
    hit = await client.messages.create(model="x", messages=ask)
    assert json.loads(hit.content[0].text) == {"answer": "dining"}
    assert hit.model == MODEL
    assert hit.usage.input_tokens == 0 and hit.usage.output_tokens == 0

    blocks = [{"type": "text", "text": "fuel?"}]
    other = await client.messages.create(model="x", messages=[{"role": "user", "content": blocks}])
    assert other.content[0].text == "I can only answer about your cards."
    assert len(client.calls) == 2


@pytest.mark.anyio
async def test_a_request_without_a_recording_fails_permanently(tmp_path) -> None:
    client = MockAnthropic("summary", root=tmp_path)
    with pytest.raises(PermanentError, match="no recorded summary answer"):
        await client.messages.create(messages=[{"role": "user", "content": "anything"}])


def test_live_mode_needs_a_key_and_mock_is_the_default() -> None:
    mock = client_for(SimpleNamespace(llm_mode="mock", anthropic_api_key="k"), "extract")
    assert isinstance(mock, MockAnthropic)
    with pytest.raises(PermanentError, match="needs ANTHROPIC_API_KEY"):
        client_for(SimpleNamespace(llm_mode="live", anthropic_api_key=""), "extract")


@pytest.mark.anyio
async def test_extraction_runs_end_to_end_on_the_recorded_answer_at_no_cost(fake_core) -> None:
    s = Setup(fake_core, client=MockAnthropic("extract"), mocked=True)
    result = await s.handler(job())

    assert result["cost_usd_micros"] == 0
    assert result["status"] == "in_review"
    logged = s.calls("/internal/llm-calls")[0]
    assert logged["model"] == "mock"
    assert logged["cost_usd_micros"] == 0
    draft = s.calls("/internal/rule-drafts")[0]
    assert draft["extraction"]["rule_set"]["card"] == "demo-bank-gold"
    # Labelled "mock" in the draft and the cache, never as the real extraction model.
    assert draft["model"] == "mock"
    assert result["cache_key"] == cache_key([SHA], PROMPT_VERSION, "mock")
    assert result["cache_key"] != cache_key([SHA], PROMPT_VERSION, MODELS.extract.model)


def test_key_alone_cannot_enable_paid_calls() -> None:
    with pytest.raises(PermanentError, match="Paid models disabled"):
        client_for(SimpleNamespace(llm_mode="live", anthropic_api_key="test"), "extract")
