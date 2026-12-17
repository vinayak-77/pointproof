"""Polite fetch of a bank terms page or PDF (F2 D8)."""

from dataclasses import dataclass
from urllib.parse import urljoin, urlsplit

import httpx2
from redis.asyncio import Redis

from app.errors import PermanentError, RetryableError
from app.fetch.domains import registrable_domain
from app.fetch.politeness import Politeness
from app.fetch.robots import RobotsChecker

USER_AGENT = "PointProofBot/0.1 (+https://github.com/vinayak-77/pointproof)"
MAX_BYTES = 15 * 1024 * 1024
MAX_REDIRECTS = 5
TIMEOUT_S = 30.0


@dataclass(frozen=True)
class Fetched:
    url: str  # final URL after redirects
    kind: str  # "html" or "pdf"
    body: bytes


def kind_of(content_type: str | None, kind_hint: str | None) -> str:
    media = (content_type or "").split(";")[0].strip().lower()
    if media == "application/pdf":
        return "pdf"
    if media in ("text/html", "application/xhtml+xml"):
        return "html"
    if kind_hint in ("html", "pdf"):
        return kind_hint
    raise PermanentError(f"unsupported content type {media or 'none'}")


def new_client(transport: httpx2.AsyncBaseTransport | None = None) -> httpx2.AsyncClient:
    return httpx2.AsyncClient(
        headers={"User-Agent": USER_AGENT},
        timeout=TIMEOUT_S,
        follow_redirects=False,
        transport=transport,
    )


class Fetcher:
    def __init__(self, client: httpx2.AsyncClient, redis: Redis, politeness: Politeness) -> None:
        self._client = client
        self._politeness = politeness
        self._robots = RobotsChecker(redis, USER_AGENT, self._load_robots)

    async def fetch(self, url: str, kind_hint: str | None = None) -> Fetched:
        home = registrable_domain(_host(url))
        current = url
        for _ in range(MAX_REDIRECTS + 1):
            _require_https(current)
            await self._robots.check(current)
            status, headers, body = await self._get(current)
            if status in (301, 302, 303, 307, 308):
                location = headers.get("location")
                if not location:
                    raise PermanentError(f"redirect without location from {current}")
                target = urljoin(current, location)
                if urlsplit(target).scheme != "https" or registrable_domain(_host(target)) != home:
                    raise PermanentError(f"redirect to another site refused: {target}")
                current = target
                continue
            if status >= 500 or status == 429:
                raise RetryableError(f"{status} from {current}")
            if status >= 400:
                raise PermanentError(f"{status} from {current}")
            return Fetched(current, kind_of(headers.get("content-type"), kind_hint), body)
        raise PermanentError(f"more than {MAX_REDIRECTS} redirects from {url}")

    async def _get(self, url: str) -> tuple[int, httpx2.Headers, bytes]:
        await self._politeness.wait_for_slot(_host(url))
        try:
            async with self._client.stream("GET", url) as response:
                if response.status_code != 200:
                    return response.status_code, response.headers, b""
                chunks: list[bytes] = []
                size = 0
                async for chunk in response.aiter_bytes():
                    size += len(chunk)
                    if size > MAX_BYTES:
                        raise PermanentError(f"document larger than {MAX_BYTES} bytes: {url}")
                    chunks.append(chunk)
                return response.status_code, response.headers, b"".join(chunks)
        except httpx2.TransportError as e:  # timeouts, connection errors
            raise RetryableError(f"{type(e).__name__} fetching {url}") from e

    async def _load_robots(self, robots_url: str) -> tuple[int, str]:
        status, _, body = await self._get(robots_url)
        return status, body.decode("utf-8", errors="replace")


def _host(url: str) -> str:
    host = urlsplit(url).hostname
    if not host:
        raise PermanentError(f"no host in {url}")
    return host


def _require_https(url: str) -> None:
    if urlsplit(url).scheme != "https":
        raise PermanentError(f"only https is fetched: {url}")
