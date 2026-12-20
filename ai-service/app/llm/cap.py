"""R1-S2: one monthly stop for every model call (LLM_MODE=live only).

Each feature keeps its own all-time cap (extraction $5, statements $1, change labels $1). This adds
one more check in front of all of them: before any live call, the month's spend so far (every
purpose, from core-api's llm_call table, UTC calendar month) plus the worst case of this call must
stay within LLM_MONTHLY_CAP_USD. Otherwise the call is refused with a PermanentError, which every
feature already handles: extraction fails the job with the reason, statements say "not supported
yet", change labels stay "unclassified". Nothing is ever spent past the cap.

The wrapper sits around the real client, so a feature cannot forget the check.
"""

import logging
from decimal import Decimal
from types import SimpleNamespace
from typing import Any

from app.errors import PermanentError
from app.extraction.config import ModelsConfig
from app.extraction.costs import to_usd, worst_case_micros

log = logging.getLogger(__name__)


def _prompt_chars(request: dict[str, Any]) -> int:
    system = request.get("system") or ""
    chars = len(system) if isinstance(system, str) else len(str(system))
    for m in request.get("messages", []):
        content = m.get("content")
        chars += len(content) if isinstance(content, str) else len(str(content))
    return chars


class MonthlyCap:
    def __init__(self, core: Any, models: ModelsConfig, cap_usd: Decimal) -> None:
        self._core = core
        self._models = models
        self._cap_usd = cap_usd

    async def check(self, request: dict[str, Any]) -> None:
        spent = await self._core.llm_month_usd()
        worst = to_usd(
            worst_case_micros(
                self._models.prices, _prompt_chars(request), int(request.get("max_tokens", 0))
            )
        )
        if spent + worst > self._cap_usd:
            log.warning("monthly LLM cap reached: spent %s, next call up to %s", spent, worst)
            raise PermanentError(
                f"monthly LLM cap reached: spent ${spent} this month, this call could cost up to "
                f"${worst}, limit ${self._cap_usd} (LLM_MONTHLY_CAP_USD)"
            )


class _CappedStream:
    def __init__(self, cap: MonthlyCap, open_stream: Any, request: dict[str, Any]) -> None:
        self._cap = cap
        self._open = open_stream
        self._request = request
        self._inner: Any = None

    async def __aenter__(self) -> Any:
        await self._cap.check(self._request)
        self._inner = self._open(**self._request)
        return await self._inner.__aenter__()

    async def __aexit__(self, *exc: Any) -> Any:
        return await self._inner.__aexit__(*exc)


class CappedClient:
    """Exposes the two calls the service makes (messages.create, beta.messages.stream and
    beta.messages.create), each checked against the monthly cap first."""

    def __init__(self, client: Any, cap: MonthlyCap) -> None:
        self._client = client
        self._cap = cap
        self.messages = SimpleNamespace(create=self._create)
        self.beta = SimpleNamespace(
            messages=SimpleNamespace(stream=self._stream, create=self._beta_create)
        )

    async def _create(self, **request: Any) -> Any:
        await self._cap.check(request)
        return await self._client.messages.create(**request)

    async def _beta_create(self, **request: Any) -> Any:
        await self._cap.check(request)
        return await self._client.beta.messages.create(**request)

    def _stream(self, **request: Any) -> _CappedStream:
        return _CappedStream(self._cap, self._client.beta.messages.stream, request)
