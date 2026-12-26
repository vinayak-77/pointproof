"""F6 chat agent: the tool loop, the grounding check and the templated answer, all in mock mode
against a fake core-api that returns what the real tools return for Demo Bank (RecommendIT)."""

import json
from decimal import Decimal
from pathlib import Path
from typing import Any

import anthropic
import httpx2
import pytest
from fastapi.testclient import TestClient

from app.chat.agent import DECLINE, MAX_ROUNDS, UNAVAILABLE, ChatAgent, Event
from app.chat.api import agent_factory
from app.chat.grounding import Evidence, check, numbers, rupees, template
from app.chat.tools import ToolResult, ToolRunner
from app.extraction.config import get_models
from app.llm.local import LocalClient
from app.llm.mock import MockAnthropic, client_for
from app.main import app
from app.settings import Settings, get_settings

GOLD_SOURCES = [
    {
        "rule_key": "dining-10x",
        "quote": "Earn 10X Reward Points on dining, capped at 2,500 bonus Reward Points per "
        "statement cycle.",
        "url": "https://www.demo-bank.example/cards/gold",
        "fetched_at": "2026-12-01T10:00:00Z",
    },
    {
        "rule_key": "statement-credit",
        "quote": "Redeem Reward Points against your statement balance at ₹0.20 per Reward Point.",
        "url": "https://www.demo-bank.example/cards/gold",
        "fetched_at": "2026-12-01T10:00:00Z",
    },
]
RECOMMEND = {
    "merchant_name": "Starbucks",
    "category": "dining",
    "amount": 1500.00,
    "cards": [
        {
            "rank": 1,
            "card": {"slug": "demo-bank-gold", "name": "Demo Bank Gold", "issuer": "Demo Bank"},
            "earned": 400,
            "unit": "points",
            "value": "80.00",
            "less_than_best": "0.00",
            "sources": GOLD_SOURCES,
        },
        {
            "rank": 2,
            "card": {"slug": "demo-cashback", "name": "Demo Cashback", "issuer": "Demo Bank"},
            "earned": 1500,
            "unit": "paise",
            "value": "15.00",
            "less_than_best": "65.00",
            "sources": [],
        },
    ],
}
RULES = {
    "card": "demo-bank-gold",
    "name": "Demo Bank Gold",
    "rules": {"fees": {"key": "fees", "annual_fee": 2500, "waiver_spend": 300000}},
    "sources": [
        {
            "rule_key": "fees",
            "quote": "₹2,500, waived on spends of ₹3,00,000 in a year",
            "url": "https://www.demo-bank.example/cards/gold",
            "fetched_at": "2026-12-01T10:00:00Z",
        }
    ],
}


class FakeCore:
    def __init__(self) -> None:
        self.tool_calls: list[tuple[str, str, Any]] = []
        self.answers: list[dict[str, Any]] = []
        self.llm_calls: list[dict[str, Any]] = []

    async def agent_raw(self, method: str, path: str, json: Any = None, params: Any = None) -> str:
        import json as j

        self.tool_calls.append((method, path, json or params))
        if path.endswith("/recommend"):
            return j.dumps(RECOMMEND, ensure_ascii=False)
        if path.endswith("/rules"):
            return j.dumps(RULES, ensure_ascii=False)
        if path.endswith("/terms"):
            return "[]"
        if path.endswith("/wallet"):
            return '[{"slug": "demo-bank-gold", "name": "Demo Bank Gold", "rules_verified": true}]'
        return "{}"

    async def post_chat_answer(self, body: dict[str, Any]) -> None:
        self.answers.append(body)

    async def post_llm_call(self, body: dict[str, Any]) -> None:
        self.llm_calls.append(body)

    async def llm_month_usd(self) -> Decimal:
        return Decimal("0")


def agent(core: FakeCore, root: Path | None = None) -> tuple[ChatAgent, MockAnthropic]:
    client = MockAnthropic("chat") if root is None else MockAnthropic("chat", root)
    return ChatAgent(client, core, get_models(), mocked=True), client


async def run(a: ChatAgent, message: str, **extra: Any) -> list[Event]:
    request = {"conversation_id": 7, "user_id": 3, "message": message, **extra}
    return [e async for e in a.turn(request)]


def answer_of(events: list[Event]) -> dict[str, Any]:
    return next(e.data for e in events if e.name == "answer")


def write_case(root: Path, name: str, match: str, steps: list[dict[str, Any]]) -> None:
    folder = root / "chat"
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{name}.json").write_text(json.dumps({"match": match, "steps": steps}))


def recommend_step() -> dict[str, Any]:
    return {
        "stop_reason": "tool_use",
        "content": [
            {
                "type": "tool_use",
                "id": "t1",
                "name": "recommend_card",
                "input": {"merchant": "Starbucks", "amount": 1500, "channel": "offline"},
            }
        ],
    }


def text_step(text: str) -> dict[str, Any]:
    return {"stop_reason": "end_turn", "content": [{"type": "text", "text": text}]}


@pytest.mark.anyio
async def test_a_recorded_turn_runs_the_tool_checks_and_stores_the_answer() -> None:
    core = FakeCore()
    a, client = agent(core)
    events = await run(a, "Which card for ₹1,500 at Starbucks?")

    assert [e.name for e in events] == ["status", "answer", "done"]
    assert events[0].data == {"text": "Working out what each card earns"}
    answer = answer_of(events)
    assert answer["outcome"] == "grounded"
    assert answer["text"].startswith("Use Demo Bank Gold: it earns ₹80.00 here")
    assert "[1] [2]" in answer["text"] and "[ref:" not in answer["text"]
    assert [c["key"] for c in answer["citations"]] == [
        "demo-bank-gold/dining-10x",
        "demo-bank-gold/statement-credit",
    ]
    assert answer["citations"][1]["quote"].startswith("Redeem Reward Points")
    assert core.answers == [{"conversation_id": 7, "user_id": 3, **answer}]
    # The user id comes from core-api's request, never from the model.
    assert core.tool_calls[0][1] == "/internal/agent/users/3/recommend"
    assert len(core.llm_calls) == 2 and core.llm_calls[0]["purpose"] == "chat"
    assert core.llm_calls[0]["cost_usd_micros"] == 0 and core.llm_calls[0]["model"] == "mock"
    # The second call carries the tool result back.
    second = client.calls[1]["messages"]
    assert second[-1]["content"][0]["type"] == "tool_result"
    assert second[-2]["content"][0]["name"] == "recommend_card"


@pytest.mark.anyio
async def test_rules_and_terms_answers_cite_their_sources() -> None:
    fee = answer_of(await run(agent(FakeCore())[0], "What is the annual fee on Gold?"))
    assert fee["outcome"] == "grounded"
    assert fee["text"].endswith("in a year [1].")
    assert fee["citations"][0]["key"] == "demo-bank-gold/fees"

    lounge = answer_of(await run(agent(FakeCore())[0], "Do I get lounge access?"))
    assert lounge["outcome"] == "grounded" and lounge["citations"] == []


@pytest.mark.anyio
async def test_out_of_scope_questions_are_declined() -> None:
    answer = answer_of(await run(agent(FakeCore())[0], "Should I invest in gold ETFs?"))
    assert answer["outcome"] == "declined"
    assert answer["text"].startswith("I can only help with credit card rewards")


@pytest.mark.anyio
async def test_a_wrong_number_gets_one_regeneration(tmp_path: Path) -> None:
    write_case(
        tmp_path,
        "a",
        "Starbucks",
        [recommend_step(), text_step("Use Demo Bank Gold: it earns ₹85.00 here.")],
    )
    write_case(
        tmp_path,
        "b",
        "the numbers 85",
        [text_step("Use Demo Bank Gold: it earns ₹80.00 here [ref:demo-bank-gold/dining-10x].")],
    )
    core = FakeCore()
    a, client = agent(core, tmp_path)
    events = await run(a, "Starbucks dinner, which card?")
    answer = answer_of(events)
    assert answer["outcome"] == "regenerated"
    assert answer["text"] == "Use Demo Bank Gold: it earns ₹80.00 here [1]."
    assert {"text": "Checking the figures"} in [e.data for e in events if e.name == "status"]
    retry = client.calls[-1]["messages"][-1]["content"]
    assert "the numbers 85" in retry
    assert "[ref:demo-bank-gold/dining-10x]" in retry  # the model copies a marker, never builds one


@pytest.mark.anyio
async def test_two_failures_give_the_templated_answer_from_tool_output(tmp_path: Path) -> None:
    write_case(
        tmp_path,
        "a",
        "Starbucks",
        [recommend_step(), text_step("Gold earns 5% back, about ₹85 [ref:made-up/key].")],
    )
    write_case(tmp_path, "b", "Answer again", [text_step("Gold earns ₹86.")])
    answer = answer_of(await run(agent(FakeCore(), tmp_path)[0], "Starbucks?"))
    assert answer["outcome"] == "template"
    assert "Demo Bank Gold: ₹80.00 [1]." in answer["text"]
    assert "Demo Cashback: ₹15.00." in answer["text"]
    assert answer["citations"][0]["key"] == "demo-bank-gold/dining-10x"


@pytest.mark.anyio
async def test_a_recording_made_stale_by_new_terms_gives_the_engine_answer(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    # The demo's "bank changed its terms" step: the committed recording still says ₹80.00.
    gold, cashback = RECOMMEND["cards"]
    changed = {**RECOMMEND, "cards": [{**gold, "earned": 200, "value": "40.00"}, cashback]}
    monkeypatch.setitem(globals(), "RECOMMEND", changed)
    answer = answer_of(await run(agent(FakeCore())[0], "Which card for ₹1,500 at Starbucks?"))
    assert answer["outcome"] == "template"
    assert "Demo Bank Gold: ₹40.00" in answer["text"] and "80.00" not in answer["text"]


@pytest.mark.anyio
async def test_the_tool_round_limit_ends_the_turn(tmp_path: Path) -> None:
    write_case(tmp_path, "a", "loop", [recommend_step()] * (MAX_ROUNDS + 1))
    core = FakeCore()
    answer = answer_of(await run(agent(core, tmp_path)[0], "loop forever"))
    assert answer["outcome"] == "limited"
    assert len(core.tool_calls) == MAX_ROUNDS
    assert "₹80.00" in answer["text"]


@pytest.mark.anyio
async def test_no_model_answer_and_no_tool_output_is_an_apology(tmp_path: Path) -> None:
    (tmp_path / "chat").mkdir()
    answer = answer_of(await run(agent(FakeCore(), tmp_path)[0], "anything"))
    assert answer == {"text": UNAVAILABLE, "citations": [], "outcome": "error"}


@pytest.mark.anyio
async def test_personal_data_is_masked_and_history_is_sent() -> None:
    a, client = agent(FakeCore())
    await run(
        a,
        "My card 4111 1111 1111 1111 and phone 9876543210: which card at Starbucks?",
        history=[
            {"role": "user", "text": "Hi"},
            {"role": "assistant", "text": "Hello."},
        ],
        summary="Earlier in this chat the user asked: fuel?",
    )
    messages = client.calls[0]["messages"]
    assert [m["role"] for m in messages] == ["user", "assistant", "user"]
    question = messages[-1]["content"]
    assert "4111" not in question and "9876543210" not in question
    assert "[CARD]" in question and "[PHONE]" in question
    assert question.startswith("<earlier_questions>Earlier in this chat")
    assert client.calls[0]["system"][0]["cache_control"] == {"type": "ephemeral"}


def test_numbers_are_compared_as_values() -> None:
    assert numbers("₹1,50,000 and 80.00 and 4X") == {Decimal("150000"), Decimal("80"), Decimal("4")}
    evidence = Evidence()
    evidence.add(ToolResult("recommend_card", {}, json.dumps(RECOMMEND, ensure_ascii=False)))
    assert check("₹80 and ₹15.00 and 400 points", evidence).ok
    bad = check("₹80 and ₹16", evidence)
    assert bad.unknown_numbers == ["16"] and not bad.ok
    unknown = check("Gold [ref:demo-bank-gold/nope]", evidence)
    assert unknown.unknown_sources == ["demo-bank-gold/nope"] and unknown.text == "Gold"
    # Numbers inside a citation marker or the [1] it becomes are not claims.
    assert check("Gold [ref:demo-bank-gold/dining-10x] [1]", evidence).ok


def test_rupees_use_indian_grouping() -> None:
    assert rupees("150000") == "₹1,50,000.00"
    assert rupees(80) == "₹80.00"
    assert rupees("12345678.5") == "₹1,23,45,678.50"
    assert rupees("-999") == "-₹999.00"


def test_template_without_figures_says_so() -> None:
    assert template(Evidence()).text.startswith("I could not answer that")


def test_the_endpoint_needs_the_service_token_and_streams_events() -> None:
    settings = Settings(service_token="svc", llm_mode="mock")
    core = FakeCore()
    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[agent_factory] = lambda: agent(core)[0]
    try:
        client = TestClient(app)
        body = {"conversation_id": 1, "user_id": 2, "message": "Starbucks?"}
        assert client.post("/agent/turn", json=body).status_code == 401
        assert (
            client.post("/agent/turn", json=body, headers={"Authorization": "Bearer x"}).status_code
            == 401
        )
        r = client.post("/agent/turn", json=body, headers={"Authorization": "Bearer svc"})
        assert r.status_code == 200
        assert r.headers["content-type"].startswith("text/event-stream")
        assert r.text.startswith("event: status\ndata: ")
        assert "event: answer" in r.text and r.text.endswith("event: done\ndata: {}\n\n")
    finally:
        app.dependency_overrides.clear()


@pytest.mark.parametrize("message", ["", "x" * 1001])
def test_questions_are_length_checked(message: str) -> None:
    app.dependency_overrides[get_settings] = lambda: Settings(service_token="svc")
    try:
        r = TestClient(app).post(
            "/agent/turn",
            json={"conversation_id": 1, "user_id": 2, "message": message},
            headers={"Authorization": "Bearer svc"},
        )
        assert r.status_code == 422
    finally:
        app.dependency_overrides.clear()


# ---- LLM_MODE=local: a free model on this machine (Ollama) ----


def local_settings() -> Settings:
    return Settings(
        _env_file=None, llm_mode="local", anthropic_api_key="real-key", local_llm_model="m"
    )


def test_local_mode_uses_the_local_model_everywhere_and_never_gets_the_real_key() -> None:
    chat = client_for(local_settings(), "chat")
    assert isinstance(chat, anthropic.AsyncAnthropic)
    assert str(chat.base_url).startswith("http://localhost:11434")
    assert chat.api_key == "local"
    for purpose in ("extract", "statement", "change"):
        assert isinstance(client_for(local_settings(), purpose), LocalClient)


def local_agent(core: FakeCore, handler: Any) -> ChatAgent:
    client = anthropic.AsyncAnthropic(
        base_url="http://model.test",
        api_key="local",
        max_retries=0,
        http_client=anthropic.DefaultAsyncHttpxClient(transport=httpx2.MockTransport(handler)),
    )
    return ChatAgent(client, core, get_models(), mocked=False, local_model="m")


@pytest.mark.anyio
async def test_a_local_turn_is_checked_and_logged_at_zero_cost() -> None:
    core = FakeCore()
    sent: list[dict[str, Any]] = []

    def handler(request: httpx2.Request) -> httpx2.Response:
        body = json.loads(request.content)
        sent.append(body)
        # The first answer invents a figure; the check sends it back once, then gives the template.
        step = recommend_step() if len(sent) == 1 else text_step("Demo Bank Gold earns ₹999.")
        usage = {"input_tokens": 50, "output_tokens": 9}
        return httpx2.Response(
            200, json={"id": "x", "type": "message", "role": "assistant", "model": "m",
                       "usage": usage, **step}
        )  # fmt: skip

    events = await run(local_agent(core, handler), "₹1,500 at Starbucks, which card?")
    assert answer_of(events)["outcome"] == "template"
    assert "999" not in answer_of(events)["text"]
    assert len(sent) == 3
    assert sent[0]["model"] == "m" and isinstance(sent[0]["system"], str)
    assert "output_config" not in sent[0]
    assert {(c["model"], c["cost_usd_micros"]) for c in core.llm_calls} == {("local/m", 0)}


@pytest.mark.anyio
async def test_a_model_that_is_not_running_is_an_apology_not_a_crash() -> None:
    def refuse(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ConnectError("refused")

    events = await run(local_agent(FakeCore(), refuse), "Which card at Starbucks?")
    assert answer_of(events)["text"] == UNAVAILABLE

    def missing(request: httpx2.Request) -> httpx2.Response:
        return httpx2.Response(404, json={"error": {"type": "not_found", "message": "no model"}})

    events = await run(local_agent(FakeCore(), missing), "Which card at Starbucks?")
    assert answer_of(events)["text"] == UNAVAILABLE


def say(text: str) -> dict[str, Any]:
    return {"stop_reason": "end_turn", "content": [{"type": "text", "text": text}]}


@pytest.mark.anyio
async def test_an_answer_from_memory_is_sent_back_to_look_it_up(tmp_path: Path) -> None:
    write_case(tmp_path, "default", "", [say("Both cards give lounge access.")] * 2)
    core = FakeCore()
    a, client = agent(core, tmp_path)
    answer = answer_of(await run(a, "Do my cards give airport lounge access?"))
    # No number and no source, so only the missing lookup gives it away.
    assert answer["outcome"] == "template"
    assert "lounge access" not in answer["text"]
    assert len(core.llm_calls) == 2


@pytest.mark.anyio
async def test_a_refusal_of_a_card_question_is_asked_about_again(tmp_path: Path) -> None:
    refusal = DECLINE
    write_case(tmp_path, "default", "", [say(refusal)] * 2)
    core = FakeCore()
    a, _ = agent(core, tmp_path)
    await run(a, "Do my cards give airport lounge access?")
    assert len(core.llm_calls) == 2
    core.llm_calls.clear()
    assert answer_of(await run(a, "Should I invest in gold?"))["outcome"] == "declined"
    assert len(core.llm_calls) == 1


@pytest.mark.anyio
async def test_a_question_back_to_the_person_needs_no_lookup(tmp_path: Path) -> None:
    write_case(tmp_path, "default", "", [say("Which merchant is it?")])
    core = FakeCore()
    a, _ = agent(core, tmp_path)
    assert answer_of(await run(a, "Which card is best?"))["text"] == "Which merchant is it?"
    assert len(core.llm_calls) == 1


@pytest.mark.anyio
async def test_after_being_sent_back_the_model_can_look_and_answer(tmp_path: Path) -> None:
    write_case(tmp_path, "default", "", [say("Use any card.")])
    looked = [recommend_step(), say("**Demo Bank Gold** earns ₹80.00 there.")]
    write_case(tmp_path, "looked", "Look this up before answering", looked)
    core = FakeCore()
    a, client = agent(core, tmp_path)
    history = [
        {"role": "user", "text": "What is the fee?"},
        {"role": "assistant", "text": "Gold charges ₹2,500."},
    ]
    events = await run(a, "Which card for ₹1,500 at Starbucks?", history=history)
    answer = answer_of(events)
    assert answer["outcome"] == "grounded"
    assert answer["text"] == "Demo Bank Gold earns ₹80.00 there."
    # The second request keeps the earlier question but not the earlier answer to copy.
    sent = str(client.calls[1]["messages"])
    assert "What is the fee?" in sent
    assert "Gold charges" not in sent


@pytest.mark.anyio
async def test_a_misspelt_card_in_a_terms_search_searches_every_card() -> None:
    core = FakeCore()
    await ToolRunner(core, 3).run("search_terms", {"query": "lounge", "card_slug": "gold_card"})
    assert [c[2] for c in core.tool_calls] == [
        {"q": "lounge", "card": "gold_card"},
        {"q": "lounge"},
    ]
