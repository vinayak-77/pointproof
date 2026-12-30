"""LLM_MODE=local for structured output, against a fake Ollama."""

import json
from typing import Any

import httpx2
import pytest

from app.errors import PermanentError, RetryableError
from app.llm.local import ANSWER_TOKENS, CONTEXT_TOKENS, LocalClient, free_label
from app.llm.mock import MockAnthropic

SCHEMA = {"type": "object", "properties": {"a": {"type": "integer"}}}
REQUEST: dict[str, Any] = {
    "model": "claude-x",
    "max_tokens": 32000,
    "system": "Read it.",
    "messages": [{"role": "user", "content": "text"}],
    "output_config": {"effort": "low", "format": {"type": "json_schema", "schema": SCHEMA}},
}
pytestmark = pytest.mark.anyio


class FakeOllama:
    def __init__(self, status: int = 200, done_reason: str = "stop") -> None:
        self.status, self.done_reason = status, done_reason
        self.requests: list[tuple[str, dict[str, Any]]] = []

    def __call__(self, request: httpx2.Request) -> httpx2.Response:
        self.requests.append((request.url.path, json.loads(request.content)))
        if self.status != 200:
            return httpx2.Response(self.status, json={"error": "the prompt is longer than"})
        body = {
            "message": {"role": "assistant", "content": '{"a": 1}'},
            "done_reason": self.done_reason,
            "prompt_eval_count": 40,
            "eval_count": 7,
        }
        return httpx2.Response(200, json=body)


def client(ollama: Any) -> LocalClient:
    return LocalClient("http://ollama", "m", httpx2.MockTransport(ollama))


async def test_the_schema_is_enforced_by_ollama_and_nothing_is_cut() -> None:
    ollama = FakeOllama()
    answer = await client(ollama).messages.create(**REQUEST)
    path, sent = ollama.requests[0]
    assert path == "/api/chat"
    assert sent["format"] == SCHEMA
    assert sent["model"] == "m"
    assert sent["messages"][0] == {"role": "system", "content": "Read it."}
    assert (sent["truncate"], sent["shift"], sent["think"]) == (False, False, False)
    assert sent["options"]["num_ctx"] == CONTEXT_TOKENS
    assert sent["options"]["num_predict"] == ANSWER_TOKENS
    assert (answer.model, answer.stop_reason) == ("local/m", "end_turn")
    assert answer.content[0].text == '{"a": 1}'
    assert (answer.usage.input_tokens, answer.usage.output_tokens) == (40, 7)


async def test_the_extractors_stream_gives_the_same_answer() -> None:
    async with client(FakeOllama()).beta.messages.stream(**REQUEST, betas=["x"]) as stream:
        assert (await stream.get_final_message()).content[0].text == '{"a": 1}'


async def test_a_cut_answer_is_reported_as_cut() -> None:
    answer = await client(FakeOllama(done_reason="length")).messages.create(**REQUEST)
    assert answer.stop_reason == "max_tokens"


async def test_a_document_that_does_not_fit_fails_and_a_stopped_ollama_is_tried_again() -> None:
    with pytest.raises(PermanentError, match="longer"):
        await client(FakeOllama(status=400)).messages.create(**REQUEST)
    with pytest.raises(RetryableError):
        await client(FakeOllama(status=500)).messages.create(**REQUEST)

    def down(request: httpx2.Request) -> httpx2.Response:
        raise httpx2.ConnectError("refused")

    with pytest.raises(RetryableError, match="unreachable"):
        await client(down).messages.create(**REQUEST)


async def test_only_recordings_and_local_models_are_free() -> None:
    assert free_label(MockAnthropic("extract")) == "mock"
    assert free_label(client(FakeOllama())) == "local/m"
    assert free_label(object()) is None


@pytest.mark.parametrize(
    "body",
    [
        "invalid",
        "[]",
        "{}",
        '{"message":{"content":42}}',
        '{"message":{"content":"ok"},"eval_count":-1}',
    ],
)
async def test_bad_envelopes_are_retryable(body: str) -> None:
    with pytest.raises(RetryableError):
        await client(lambda _: httpx2.Response(200, text=body)).messages.create(**REQUEST)


async def test_error_does_not_echo_document() -> None:
    with pytest.raises(PermanentError) as error:
        await client(lambda _: httpx2.Response(400, text="private fragment")).messages.create(
            **REQUEST
        )
    assert "private fragment" not in str(error.value)
