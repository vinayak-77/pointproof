"""LLM_MODE=mock: a stand-in for anthropic.AsyncAnthropic that never calls the API and costs
nothing.

Answers come from recorded files in ai-service/fixtures/llm/<purpose>/*.json. Each file has a
"match" string; the first file whose match appears in the request's last user message answers
(files are read in name order). A file named default.json answers anything else. With no match the
call fails as a permanent error, so a missing recording is visible instead of a made-up answer.

A recording for a tool-using feature (chat, F6) has "steps" instead of "output": step N answers the
Nth model call after the user's question (tool rounds count), each with its stop_reason and content
blocks (text or tool_use), so one recording plays a whole turn.

Every answer reports model "mock" and zero tokens, so it is logged like a real call at $0.
Recorded answers are written by hand from the fictional Demo Bank fixtures; they are not model
output.
"""

import copy
import json
from dataclasses import dataclass
from pathlib import Path
from types import SimpleNamespace
from typing import Any

from app.errors import PermanentError

FIXTURES = Path(__file__).resolve().parents[2] / "fixtures" / "llm"
MODEL = "mock"


@dataclass(frozen=True)
class Recording:
    name: str
    match: str | None
    stop_reason: str
    output: Any
    steps: list[dict[str, Any]] | None = None


def load(purpose: str, root: Path = FIXTURES) -> list[Recording]:
    folder = root / purpose
    if not folder.is_dir():
        return []
    out = []
    for path in sorted(folder.glob("*.json")):
        raw = json.loads(path.read_text())
        out.append(
            Recording(
                name=path.stem,
                match=None if path.stem == "default" else raw["match"],
                stop_reason=raw.get("stop_reason", "end_turn"),
                output=raw.get("output"),
                steps=raw.get("steps"),
            )
        )
    # default.json last, whatever its name sorts to.
    return sorted(out, key=lambda r: r.match is None)


def _text(content: Any) -> str:
    if isinstance(content, str):
        return content
    parts = [
        b.get("text", "") if isinstance(b, dict) else getattr(b, "text", "") for b in content or []
    ]
    return "\n".join(p for p in parts if p)


def _question_index(messages: list[dict[str, Any]]) -> int:
    """Index of the last user message with text; tool results alone are not a question."""
    for i in range(len(messages) - 1, -1, -1):
        m = messages[i]
        if m.get("role") == "user" and _text(m.get("content")):
            return i
    return -1


def last_user_text(messages: list[dict[str, Any]]) -> str:
    i = _question_index(messages)
    return _text(messages[i].get("content")) if i >= 0 else ""


def _step(messages: list[dict[str, Any]]) -> int:
    """How many model answers this turn already has: assistant messages after the question."""
    i = _question_index(messages)
    return sum(1 for m in messages[i + 1 :] if m.get("role") == "assistant")


def _block(raw: dict[str, Any]) -> SimpleNamespace:
    if raw["type"] == "tool_use":
        return SimpleNamespace(type="tool_use", id=raw["id"], name=raw["name"], input=raw["input"])
    return SimpleNamespace(type="text", text=raw["text"])


def message(recording: Recording, step: int = 0) -> SimpleNamespace:
    if recording.steps is not None:
        if step >= len(recording.steps):
            raise PermanentError(f"LLM_MODE=mock recording {recording.name} has no step {step + 1}")
        raw = recording.steps[step]
        stop_reason = raw.get("stop_reason", "end_turn")
        content = [_block(b) for b in raw["content"]]
    else:
        out = recording.output
        text = out if isinstance(out, str) else json.dumps(out)
        stop_reason = recording.stop_reason
        content = [SimpleNamespace(type="text", text=text)]
    return SimpleNamespace(
        id=f"mock_{recording.name}",
        model=MODEL,
        stop_reason=stop_reason,
        stop_details=None,
        usage=SimpleNamespace(input_tokens=0, output_tokens=0, cache_read_input_tokens=0),
        content=content,
    )


class _Stream:
    def __init__(self, msg: SimpleNamespace) -> None:
        self._msg = msg

    async def __aenter__(self) -> "_Stream":
        return self

    async def __aexit__(self, *exc: object) -> None:
        return None

    async def get_final_message(self) -> SimpleNamespace:
        return self._msg


class MockAnthropic:
    """Implements the two calls the service makes: messages.create and beta.messages.stream."""

    def __init__(self, purpose: str, root: Path = FIXTURES) -> None:
        self.purpose = purpose
        self.recordings = load(purpose, root)
        self.calls: list[dict[str, Any]] = []
        self.messages = SimpleNamespace(create=self._create)
        beta_messages = SimpleNamespace(stream=self._stream, create=self._create)
        self.beta = SimpleNamespace(messages=beta_messages)

    def answer(self, request: dict[str, Any]) -> SimpleNamespace:
        # A copy: the caller keeps appending to its messages list for the next round.
        self.calls.append(copy.deepcopy(request))
        messages = request.get("messages", [])
        text = last_user_text(messages)
        for r in self.recordings:
            if r.match is None or r.match in text:
                return message(r, _step(messages))
        raise PermanentError(
            f"LLM_MODE=mock has no recorded {self.purpose} answer for this request "
            f"(add one under fixtures/llm/{self.purpose}/)"
        )

    async def _create(self, **request: Any) -> SimpleNamespace:
        return self.answer(request)

    def _stream(self, **request: Any) -> _Stream:
        return _Stream(self.answer(request))


def client_for(settings: Any, purpose: str, cap: Any = None) -> Any:
    """The client every LLM feature should use: the mock unless LLM_MODE=live and a key is set.
    LLM_MODE=local uses a free model on this machine for every purpose. Chat needs tools and uses
    Ollama's Claude-compatible endpoint; the others need structured output (app/llm/local.py).
    In live mode a MonthlyCap (app/llm/cap.py), when given, is checked before every call."""
    if settings.llm_mode == "live":
        if not settings.anthropic_api_key:
            raise PermanentError("LLM_MODE=live needs ANTHROPIC_API_KEY")
        if not getattr(settings, "allow_paid_models", False):
            raise PermanentError("Paid models disabled. Use LLM_MODE=local or mock.")
        import anthropic

        client = anthropic.AsyncAnthropic(api_key=settings.anthropic_api_key, max_retries=2)
        if cap is not None:
            from app.llm.cap import CappedClient

            return CappedClient(client, cap)
        return client
    if settings.llm_mode == "local" and purpose != "chat":
        from app.llm.local import LocalClient

        return LocalClient(settings.local_llm_url, settings.local_llm_model)
    if settings.llm_mode == "local":
        import anthropic

        # Ollama ignores the key, but the SDK needs one. It never sees the real key. No retries: a
        # person is waiting, and the chat already falls back to a templated answer.
        return anthropic.AsyncAnthropic(
            base_url=settings.local_llm_url, api_key="local", max_retries=0, timeout=120.0
        )
    return MockAnthropic(purpose)
