"""A stand-in for anthropic.AsyncAnthropic that answers from a recorded response file."""

import json
from pathlib import Path
from types import SimpleNamespace
from typing import Any

FIXTURE = Path(__file__).parent / "fixtures" / "llm" / "extract_demo_bank_gold.json"


def recorded(**overrides: Any) -> dict[str, Any]:
    data = json.loads(FIXTURE.read_text())
    data.update(overrides)
    return data


def message_from(data: dict[str, Any]) -> SimpleNamespace:
    content = []
    if "output" in data:
        text = data["output"] if isinstance(data["output"], str) else json.dumps(data["output"])
        content.append(SimpleNamespace(type="text", text=text))
    usage = SimpleNamespace(**data["usage"])
    return SimpleNamespace(
        model=data["model"],
        stop_reason=data["stop_reason"],
        stop_details=None,
        usage=usage,
        content=content,
    )


class _Stream:
    def __init__(self, message: SimpleNamespace) -> None:
        self._message = message

    async def __aenter__(self) -> "_Stream":
        return self

    async def __aexit__(self, *exc: object) -> None:
        return None

    async def get_final_message(self) -> SimpleNamespace:
        return self._message


class FakeAnthropic:
    def __init__(self, data: dict[str, Any] | None = None, error: Exception | None = None) -> None:
        self.data = data or recorded()
        self.error = error
        self.calls: list[dict[str, Any]] = []
        self.beta = SimpleNamespace(messages=SimpleNamespace(stream=self._stream))

    def _stream(self, **kwargs: Any) -> _Stream:
        self.calls.append(kwargs)
        if self.error:
            raise self.error
        return _Stream(message_from(self.data))
