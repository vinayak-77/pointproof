"""The terms.fetch job: fetch, hash, store the raw bytes once, report the document to core-api."""

import hashlib
from typing import Any

from app.core_client import CoreClient
from app.fetch.fetcher import Fetcher
from app.normalise.pages import with_pages
from app.object_store import ObjectStore


def raw_key(sha256: str) -> str:
    return f"raw/{sha256}"


class FetchHandler:
    def __init__(self, fetcher: Fetcher, store: ObjectStore, core: CoreClient) -> None:
        self._fetcher = fetcher
        self._store = store
        self._core = core

    async def __call__(self, job: dict[str, Any]) -> dict[str, Any]:
        payload = job["payload"]
        fetched = await self._fetcher.fetch(payload["url"], payload.get("kind_hint"))
        sha = hashlib.sha256(fetched.body).hexdigest()
        key = raw_key(sha)
        if not await self._store.exists(key):
            content_type = "application/pdf" if fetched.kind == "pdf" else "text/html"
            await self._store.put(key, fetched.body, content_type)
        intake = await self._core.post_source_document(
            {
                "job_id": job["id"],
                "card_source_id": payload["card_source_id"],
                "url": with_pages(fetched.url, payload["url"]),
                "kind": fetched.kind,
                "sha256": sha,
                "object_key": key,
            }
        )
        return {
            "changed": intake["changed"],
            "source_document_id": intake["source_document_id"],
            "sha256": sha,
            "kind": fetched.kind,
        }
