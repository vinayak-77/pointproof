import fakeredis
import pytest

from app.errors import PermanentError, RetryableError
from app.worker.consumer import BLOCK_MS, Consumer, redis_for_worker
from tests.conftest import FakeCore

pytestmark = pytest.mark.anyio

STREAM = "jobs:terms.fetch"


def job_route(job_type: str = "terms.fetch", start_status: int = 200):
    def route(method: str, path: str, body):
        if path.endswith("/start"):
            if start_status != 200:
                return start_status, {"error": "already succeeded"}
            return 200, {
                "id": 7,
                "type": job_type,
                "payload": {"url": "https://www.demo-bank.example/x"},
            }
        return 200, {}

    return route


async def setup(core: FakeCore, handlers, **kwargs):
    redis = fakeredis.FakeAsyncRedis()
    consumer = Consumer(redis, core.client, handlers, streams=(STREAM,), block_ms=10, **kwargs)
    await consumer.ensure_groups()
    await redis.xadd(STREAM, {"job_id": "7", "type": "terms.fetch"})
    return redis, consumer


async def pending(redis) -> int:
    return (await redis.xpending(STREAM, "ai-service"))["pending"]


async def test_success_starts_runs_succeeds_and_acks():
    core = FakeCore(job_route())
    seen = []

    async def handler(job):
        seen.append(job["payload"]["url"])
        return {"changed": True}

    redis, consumer = await setup(core, {"terms.fetch": handler})
    assert await consumer.run_once() == 1

    assert seen == ["https://www.demo-bank.example/x"]
    assert core.paths() == ["POST /internal/jobs/7/start", "POST /internal/jobs/7/succeed"]
    assert core.calls[1][2] == {"result": {"changed": True}}
    assert await pending(redis) == 0


async def test_ordinary_error_is_reported_retryable_then_acked():
    core = FakeCore(job_route())

    async def handler(job):
        raise ValueError("boom")

    redis, consumer = await setup(core, {"terms.fetch": handler})
    await consumer.run_once()

    assert core.calls[1][1] == "/internal/jobs/7/fail-attempt"
    assert core.calls[1][2] == {"error": "ValueError: boom", "retryable": True}
    assert await pending(redis) == 0


async def test_permanent_error_is_reported_not_retryable():
    core = FakeCore(job_route())

    async def handler(job):
        raise PermanentError("blocked by robots.txt")

    redis, consumer = await setup(core, {"terms.fetch": handler})
    await consumer.run_once()

    assert core.calls[1][2] == {"error": "blocked by robots.txt", "retryable": False}


async def test_finished_job_is_acked_without_running_the_handler():
    core = FakeCore(job_route(start_status=409))
    called = []

    async def handler(job):
        called.append(job)
        return {}

    redis, consumer = await setup(core, {"terms.fetch": handler})
    await consumer.run_once()

    assert called == []
    assert core.paths() == ["POST /internal/jobs/7/start"]
    assert await pending(redis) == 0


async def test_unknown_job_type_fails_permanently():
    core = FakeCore(job_route(job_type="terms.unknown"))
    redis, consumer = await setup(core, {})
    await consumer.run_once()
    assert core.calls[1][2]["retryable"] is False


async def test_core_down_while_reporting_leaves_the_message_pending():
    def route(method, path, body):
        if path.endswith("/start"):
            return 200, {"id": 7, "type": "terms.fetch", "payload": {}}
        return 503, {}

    core = FakeCore(route)

    async def handler(job):
        return {}

    redis, consumer = await setup(core, {"terms.fetch": handler})
    with pytest.raises(RetryableError):
        await consumer.run_once()
    assert await pending(redis) == 1


async def test_message_of_a_crashed_worker_is_reclaimed_and_processed():
    core = FakeCore(job_route())
    done = []

    async def handler(job):
        done.append(job["id"])
        return {}

    redis, consumer = await setup(core, {"terms.fetch": handler}, claim_idle_ms=0)
    # Another worker reads the message and dies before acknowledging it.
    await redis.xreadgroup("ai-service", "crashed-worker", {STREAM: ">"}, count=1)
    assert await pending(redis) == 1

    assert await consumer.reclaim() == 1
    assert done == [7]
    assert await pending(redis) == 0


async def test_a_job_queued_before_the_first_worker_started_is_done():
    core = FakeCore(job_route())
    redis = fakeredis.FakeAsyncRedis()
    await redis.xadd(STREAM, {"job_id": "7", "type": "terms.fetch"})

    async def handler(job):
        return {}

    consumer = Consumer(
        redis, core.client, {"terms.fetch": handler}, streams=(STREAM,), block_ms=10
    )
    await consumer.ensure_groups()
    assert await consumer.run_once() == 1


async def test_the_socket_waits_longer_than_the_blocking_read():
    options = redis_for_worker("redis://localhost:6379").connection_pool.connection_kwargs
    assert options["socket_timeout"] > BLOCK_MS / 1000
