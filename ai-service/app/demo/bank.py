"""The fictional Demo Bank's website, for the interview demo (DEMO_BANK=true).

The demo runs the real pipeline: fetch, extract, review, publish, diff. Only the first step is
special, because demo-bank.example does not exist on the internet: its pages are read from
bank_pages/ instead. Every other host still goes through the real fetcher and its rules.

`demo.sh change-terms` sets a Redis key; from then on the Gold page is its later version, with
worse terms, so a change can be shown happening.
"""

from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

from app.errors import PermanentError
from app.fetch.fetcher import Fetched

HOST = "www.demo-bank.example"
PAGES = Path(__file__).parent / "bank_pages"
CHANGED_KEY = "demo:terms-changed"


def page_file(path: str, changed: bool) -> Path | None:
    """The file for /cards/<name>, or None. Only names of files that exist are ever used."""
    name = path.removeprefix("/cards/")
    known = {p.stem for p in PAGES.glob("*.html")}
    if not path.startswith("/cards/") or name not in known or name.endswith("-changed"):
        return None
    if changed and f"{name}-changed" in known:
        name = f"{name}-changed"
    return PAGES / f"{name}.html"


class DemoBankFetcher:
    def __init__(self, real: Any, redis: Any) -> None:
        self._real = real
        self._redis = redis

    async def fetch(self, url: str, kind_hint: str | None = None) -> Fetched:
        parts = urlsplit(url)
        if parts.hostname != HOST:
            fetched: Fetched = await self._real.fetch(url, kind_hint)
            return fetched
        file = page_file(parts.path, bool(await self._redis.exists(CHANGED_KEY)))
        if file is None:
            raise PermanentError(f"404 from {url}")
        return Fetched(url, "html", file.read_bytes())
