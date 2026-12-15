import hashlib

import fakeredis
import httpx2
import pytest

from app.errors import PermanentError
from app.fetch.fetcher import Fetcher, new_client
from app.fetch.handler import FetchHandler
from app.fetch.politeness import Politeness
from app.object_store import MemoryObjectStore
from tests.test_fetcher import PAGE, FakeSleep, html, site

BODY = "<h2>Rewards</h2><p>Earn 4 Reward Points per ₹150 spent</p>"
SHA = hashlib.sha256(BODY.encode()).hexdigest()


def job(job_id: int = 7) -> dict:
    return {
        "id": job_id,
        "type": "terms.fetch",
        "payload": {
            "card_id": 1,
            "card_source_id": 3,
            "url": PAGE,
            "kind_hint": None,
            "refresh_id": 2,
        },
    }


def handler(fake_core, pages, changed=True):
    def route(method, path, body):
        return 200, {"changed": changed, "source_document_id": 11}

    core = fake_core(route)
    redis = fakeredis.FakeAsyncRedis()
    r, _ = site(pages)
    politeness = Politeness(redis, interval_ms=1, sleep=FakeSleep())
    fetcher = Fetcher(new_client(httpx2.MockTransport(r)), redis, politeness)
    store = MemoryObjectStore()
    return FetchHandler(fetcher, store, core.client), store, core


@pytest.mark.anyio
async def test_stores_raw_once_and_reports_document(fake_core) -> None:
    h, store, core = handler(fake_core, {PAGE: html(BODY)})

    first = await h(job())
    second = await h(job())

    assert store.puts == 1
    assert store.objects[f"raw/{SHA}"][1] == "text/html"
    assert first == {"changed": True, "source_document_id": 11, "sha256": SHA, "kind": "html"}
    assert second["sha256"] == SHA
    method, path, body = core.calls[0]
    assert (method, path) == ("POST", "/internal/source-documents")
    assert body == {
        "job_id": 7,
        "card_source_id": 3,
        "url": PAGE,
        "kind": "html",
        "sha256": SHA,
        "object_key": f"raw/{SHA}",
    }


@pytest.mark.anyio
async def test_unchanged_is_passed_through(fake_core) -> None:
    h, _, _ = handler(fake_core, {PAGE: html(BODY)}, changed=False)
    assert (await h(job()))["changed"] is False


@pytest.mark.anyio
async def test_fetch_error_reports_nothing(fake_core) -> None:
    h, store, core = handler(fake_core, {})
    with pytest.raises(PermanentError):
        await h(job())
    assert core.calls == []
    assert store.puts == 0
