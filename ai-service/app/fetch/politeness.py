"""At most one request per domain every few seconds, across all workers (F2 D8)."""

import asyncio
from collections.abc import Awaitable, Callable

from redis.asyncio import Redis

Sleep = Callable[[float], Awaitable[None]]


class Politeness:
    def __init__(
        self,
        redis: Redis,
        interval_ms: int = 5000,
        poll_s: float = 0.25,
        sleep: Sleep = asyncio.sleep,
    ) -> None:
        self._redis = redis
        self._interval_ms = interval_ms
        self._poll_s = poll_s
        self._sleep = sleep

    async def wait_for_slot(self, domain: str) -> None:
        """Takes the domain's slot.

        The key expires after the interval, so the next request waits until then.
        """
        key = f"fetch:next:{domain}"
        while not await self._redis.set(key, "1", nx=True, px=self._interval_ms):
            await self._sleep(self._poll_s)
