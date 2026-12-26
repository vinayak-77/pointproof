"""Redis Streams consumer (F2 D6).

For each message: tell core-api the job started, run the handler for its type, report success or
failure, then XACK. Retries are scheduled by core-api, so a message is acknowledged once its outcome
is reported. If reporting itself fails (core-api down), the message stays pending and is reclaimed
later with XAUTOCLAIM, as are messages of a worker that crashed mid-job.
"""

import asyncio
import logging
from collections.abc import Awaitable, Callable
from typing import Any

from redis.asyncio import Redis
from redis.exceptions import ResponseError

from app.core_client import CoreClient
from app.errors import JobAlreadyFinished, PermanentError

log = logging.getLogger(__name__)

Handler = Callable[[dict[str, Any]], Awaitable[dict[str, Any]]]

STREAMS = (
    "jobs:terms.fetch",
    "jobs:terms.extract",
    "jobs:statement.parse",
    "jobs:terms.diff",
)


BLOCK_MS = 5000


def redis_for_worker(url: str) -> Redis:
    """The worker waits BLOCK_MS inside one read. redis-py gives up on any read after 5 seconds by
    default, which is the same moment: it would drop the connection, and with it a job just sent."""
    return Redis.from_url(url, socket_timeout=BLOCK_MS / 1000 + 25)


class Consumer:
    def __init__(
        self,
        redis: Redis,
        core: CoreClient,
        handlers: dict[str, Handler],
        streams: tuple[str, ...] = STREAMS,
        group: str = "ai-service",
        consumer: str = "worker-1",
        block_ms: int = BLOCK_MS,
        claim_idle_ms: int = 600_000,
    ) -> None:
        self.redis = redis
        self.core = core
        self.handlers = handlers
        self.streams = streams
        self.group = group
        self.consumer = consumer
        self.block_ms = block_ms
        self.claim_idle_ms = claim_idle_ms

    async def ensure_groups(self) -> None:
        for stream in self.streams:
            try:
                # From the start of the stream: jobs queued before the first worker ever ran count
                # too. An existing group keeps its place (BUSYGROUP below).
                await self.redis.xgroup_create(stream, self.group, id="0", mkstream=True)
            except ResponseError as e:
                if "BUSYGROUP" not in str(e):
                    raise

    async def run_once(self) -> int:
        """Reads and processes at most one message per stream. Returns how many it processed."""
        response = await self.redis.xreadgroup(
            self.group,
            self.consumer,
            {s: ">" for s in self.streams},
            count=1,
            block=self.block_ms,
        )
        processed = 0
        for stream, messages in response or []:
            for message_id, fields in messages:
                await self.process(_text(stream), _text(message_id), fields)
                processed += 1
        return processed

    async def reclaim(self) -> int:
        """Claims messages left pending by a crashed worker (idle longer than claim_idle_ms)."""
        processed = 0
        for stream in self.streams:
            result = await self.redis.xautoclaim(
                stream, self.group, self.consumer, min_idle_time=self.claim_idle_ms, count=10
            )
            for message_id, fields in result[1]:
                if fields:  # deleted entries come back empty
                    await self.process(stream, _text(message_id), fields)
                    processed += 1
        return processed

    async def process(self, stream: str, message_id: str, fields: dict[Any, Any]) -> None:
        values = {_text(k): _text(v) for k, v in fields.items()}
        job_id = int(values["job_id"])
        try:
            job = await self.core.start_job(job_id)
        except JobAlreadyFinished:
            log.info("job %s already finished, dropping duplicate message", job_id)
            await self.redis.xack(stream, self.group, message_id)
            return

        handler = self.handlers.get(job["type"])
        try:
            if handler is None:
                raise PermanentError(f"no handler for job type {job['type']}")
            result = await handler(job)
        except PermanentError as e:
            log.warning("job %s failed permanently: %s", job_id, e)
            await self.core.fail_attempt(job_id, str(e), retryable=False)
        except Exception as e:  # noqa: BLE001 - every other failure is reported as retryable
            log.warning("job %s attempt failed: %s", job_id, e)
            await self.core.fail_attempt(job_id, f"{type(e).__name__}: {e}", retryable=True)
        else:
            await self.core.succeed_job(job_id, result)
        await self.redis.xack(stream, self.group, message_id)

    async def run_forever(self, stop: asyncio.Event, reclaim_every_s: float = 60.0) -> None:
        await self.ensure_groups()
        loop = asyncio.get_running_loop()
        next_reclaim = loop.time()
        while not stop.is_set():
            try:
                if loop.time() >= next_reclaim:
                    await self.reclaim()
                    next_reclaim = loop.time() + reclaim_every_s
                await self.run_once()
            except Exception:  # noqa: BLE001 - keep the worker alive; pending messages are reclaimed later
                log.exception("worker loop error")
                await asyncio.sleep(1)


def _text(value: Any) -> str:
    return value.decode() if isinstance(value, bytes) else str(value)
