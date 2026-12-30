"""R1-S2: the monthly stop in front of every live model call."""

from decimal import Decimal
from types import SimpleNamespace
from typing import Any

import pytest

from app.errors import PermanentError
from app.extraction.config import get_models
from app.llm.cap import CappedClient, MonthlyCap
from app.llm.mock import client_for


class Core:
    def __init__(self, spent: str) -> None:
        self.spent = Decimal(spent)
        self.asked = 0

    async def llm_month_usd(self) -> Decimal:
        self.asked += 1
        return self.spent


class _Stream:
    async def __aenter__(self) -> str:
        return "streaming"

    async def __aexit__(self, *exc: Any) -> None:
        return None


class Live:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.messages = SimpleNamespace(create=self._create)
        self.beta = SimpleNamespace(
            messages=SimpleNamespace(stream=self._stream, create=self._create)
        )

    async def _create(self, **request: Any) -> str:
        self.calls.append(request)
        return "answer"

    def _stream(self, **request: Any) -> _Stream:
        self.calls.append(request)
        return _Stream()


REQUEST = {
    "model": "claude-haiku-5-5",
    "max_tokens": 4000,
    "system": "s",
    "messages": [{"role": "user", "content": "hello"}],
}


@pytest.mark.anyio
async def test_calls_go_through_while_the_month_has_room() -> None:
    live, core = Live(), Core("1.00")
    client = CappedClient(live, MonthlyCap(core, get_models(), Decimal("10")))

    assert await client.messages.create(**REQUEST) == "answer"
    assert await client.beta.messages.create(**REQUEST) == "answer"
    async with client.beta.messages.stream(**REQUEST) as s:
        assert s == "streaming"
    assert len(live.calls) == 3
    assert core.asked == 3


@pytest.mark.anyio
async def test_no_call_is_made_once_the_worst_case_would_pass_the_cap() -> None:
    live = Live()
    # Priced as Opus output ($20 per million): 4,000 tokens could cost $0.08; $9.95 is too close.
    client = CappedClient(live, MonthlyCap(Core("9.95"), get_models(), Decimal("10")))

    with pytest.raises(PermanentError, match="LLM_MONTHLY_CAP_USD"):
        await client.messages.create(**REQUEST)
    with pytest.raises(PermanentError):
        async with client.beta.messages.stream(**REQUEST):
            pass
    assert live.calls == []


def test_live_clients_are_wrapped_and_mock_clients_are_not() -> None:
    cap = MonthlyCap(Core("0"), get_models(), Decimal("10"))
    live = client_for(
        SimpleNamespace(llm_mode="live", anthropic_api_key="k", allow_paid_models=True),
        "extract",
        cap,
    )
    assert isinstance(live, CappedClient)
    mock = client_for(SimpleNamespace(llm_mode="mock", anthropic_api_key="k"), "extract", cap)
    assert not isinstance(mock, CappedClient)
