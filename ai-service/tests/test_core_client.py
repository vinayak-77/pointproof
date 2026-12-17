import pytest

from app.errors import JobAlreadyFinished, PermanentError, RetryableError
from tests.conftest import FakeCore

pytestmark = pytest.mark.anyio


async def test_sends_service_token_and_json():
    core = FakeCore(lambda m, p, b: (200, {"id": 1, "status": "running"}))
    assert (await core.client.start_job(1))["status"] == "running"
    await core.client.fail_attempt(1, "timeout", True)
    assert core.calls[1] == (
        "POST",
        "/internal/jobs/1/fail-attempt",
        {"error": "timeout", "retryable": True},
    )


async def test_409_on_start_means_already_finished():
    core = FakeCore(lambda m, p, b: (409, {"error": "done"}))
    with pytest.raises(JobAlreadyFinished):
        await core.client.start_job(1)


async def test_5xx_is_retryable_and_4xx_permanent():
    core = FakeCore(lambda m, p, b: (503, {}))
    with pytest.raises(RetryableError):
        await core.client.succeed_job(1, {})
    core = FakeCore(lambda m, p, b: (400, {"error": "bad"}))
    with pytest.raises(PermanentError):
        await core.client.succeed_job(1, {})


async def test_llm_total_in_dollars():
    core = FakeCore(lambda m, p, b: (200, {"purpose": "extract", "cost_usd_micros": 1_250_000}))
    assert str(await core.client.llm_total_usd("extract")) == "1.25"
