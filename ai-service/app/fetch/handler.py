"""The terms.fetch job: fetch, hash, store the raw bytes once, report the document to core-api."""

import asyncio
import hashlib
from typing import Any

from app.core_client import CoreClient
from app.errors import PermanentError
from app.fetch.fetcher import Fetcher
from app.normalise.normalise import normalise
from app.normalise.pages import pages_in, with_pages
from app.object_store import ObjectStore


def raw_key(sha256: str) -> str:
    return f"raw/{sha256}"


async def _text_sha256(body: bytes, kind: str, url: str) -> str | None:
    """Hash of the text people read, so a hidden id that changes on every load is no change.
    None when there is no text: the extract job reports that problem."""
    try:
        text = await asyncio.to_thread(normalise, body, kind, pages_in(url))
    except PermanentError:
        return None
    return hashlib.sha256(text.encode()).hexdigest()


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
        url = with_pages(fetched.url, payload["url"])
        intake = await self._core.post_source_document(
            {
                "job_id": job["id"],
                "card_source_id": payload["card_source_id"],
                "url": url,
                "kind": fetched.kind,
                "sha256": sha,
                "object_key": key,
                "text_sha256": await _text_sha256(fetched.body, fetched.kind, url),
            }
        )
        return {
            "changed": intake["changed"],
            "source_document_id": intake["source_document_id"],
            "sha256": sha,
            "kind": fetched.kind,
        }
