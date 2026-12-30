"""LLM_MODE=local: a free model on this computer (Ollama) behind the calls the service makes.

Ollama's Claude-compatible endpoint ignores a JSON schema (checked 2026-12-26: it answers prose),
but its own /api/chat enforces one. So a request that asks for structured output is translated to
/api/chat here, and the answer comes back in the shape of a Claude message. Chat needs tools, not a
schema, and keeps using the Claude-compatible endpoint (client_for in mock.py).

Nothing leaves the computer and nothing costs money. A small model makes more mistakes than Claude,
so every check after the call matters: quotes against the document, figures in summaries, row checks
and a person's review.
"""

import json
from types import SimpleNamespace
from typing import Any

import httpx2

from app.errors import PermanentError, RetryableError

# Room for a bank page or a statement and the answer: about 5 GB for the model plus 2.4 GB on a
# 16 GB laptop. The same number as in the model pointproof.sh creates, so Ollama does not load the
# model again between a chat question and a document.
CONTEXT_TOKENS = 16_384
# Kept free for the answer. A full rule set was about 1,200 tokens, a long statement needs more.
ANSWER_TOKENS = 6_144
# A laptop writes a full rule set in a few minutes.
TIMEOUT_S = 1_800.0


def label(model: str) -> str:
    """How a local answer is named in the call log and on a draft."""
    return f"local/{model}"


class LocalClient:
    def __init__(
        self, base_url: str, model: str, transport: httpx2.AsyncBaseTransport | None = None
    ) -> None:
        self.model = model
        self._http = httpx2.AsyncClient(
            base_url=base_url.rstrip("/"), timeout=TIMEOUT_S, transport=transport, trust_env=False
        )
        self.messages = SimpleNamespace(create=self._create)
        self.beta = SimpleNamespace(messages=SimpleNamespace(stream=self._stream))

    async def _create(self, **request: Any) -> SimpleNamespace:
        schema = request["output_config"]["format"]["schema"]
        body = {
            "model": self.model,
            "stream": False,
            "think": False,
            "format": schema,
            # Too long is an error, never a document read half way.
            "truncate": False,
            "shift": False,
            "messages": [{"role": "system", "content": request["system"]}, *request["messages"]],
            "options": {
                "num_ctx": CONTEXT_TOKENS,
                "num_predict": min(request["max_tokens"], ANSWER_TOKENS),
                "temperature": 0,
            },
        }
        try:
            response = await self._http.post("/api/chat", json=body)
        except httpx2.TransportError as e:
            raise RetryableError(f"local model unreachable: {type(e).__name__}") from e
        if response.status_code >= 500:
            raise RetryableError(f"local model answered {response.status_code}")
        if response.status_code >= 400:
            # The server may echo document fragments. Never forward its response body.
            if "prompt is longer" in response.text.lower():
                raise PermanentError("The prompt is longer than the local model context.")
            raise PermanentError(f"local model answered {response.status_code}")
        try:
            data = json.loads(response.text)
        except ValueError:
            raise RetryableError("local model returned invalid JSON") from None
        if not isinstance(data, dict) or not isinstance(data.get("message"), dict):
            raise RetryableError("local model returned no message")
        if not isinstance(data["message"].get("content"), str):
            raise RetryableError("local model returned no text")
        for key in ("prompt_eval_count", "eval_count"):
            count = data.get(key, 0)
            if type(count) is not int or count < 0:
                raise RetryableError("local model returned invalid token counts")
        tokens_in = data.get("prompt_eval_count", 0)
        return SimpleNamespace(
            id="local",
            model=label(self.model),
            stop_reason="end_turn" if data.get("done_reason") == "stop" else "max_tokens",
            stop_details=None,
            usage=SimpleNamespace(
                input_tokens=tokens_in,
                output_tokens=data.get("eval_count") or 0,
                cache_read_input_tokens=0,
            ),
            content=[SimpleNamespace(type="text", text=data["message"]["content"])],
        )

    def _stream(self, **request: Any) -> "_Stream":
        return _Stream(self, request)


class _Stream:
    """The one way the extractor reads a stream: open it, take the final message."""

    def __init__(self, client: LocalClient, request: dict[str, Any]) -> None:
        self._client = client
        self._request = request

    async def __aenter__(self) -> "_Stream":
        return self

    async def __aexit__(self, *exc: object) -> None:
        return None

    async def get_final_message(self) -> SimpleNamespace:
        return await self._client._create(**self._request)


def free_label(client: Any) -> str | None:
    """The model name to log for a client that costs nothing, or None for a paid one."""
    from app.llm.mock import MODEL, MockAnthropic

    if isinstance(client, MockAnthropic):
        return MODEL
    if isinstance(client, LocalClient):
        return label(client.model)
    return None
