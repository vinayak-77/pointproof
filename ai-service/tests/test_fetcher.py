from collections.abc import Callable

import fakeredis
import httpx2
import pytest

from app.errors import PermanentError, RetryableError
from app.fetch.domains import registrable_domain
from app.fetch.fetcher import USER_AGENT, Fetcher, kind_of, new_client
from app.fetch.politeness import Politeness

Route = Callable[[httpx2.Request], httpx2.Response]

PAGE = "https://www.demo-bank.example/cards/gold"


def site(pages: dict[str, httpx2.Response], robots: str = "") -> tuple[Route, list[str]]:
    seen: list[str] = []

    def handle(request: httpx2.Request) -> httpx2.Response:
        assert request.headers["User-Agent"] == USER_AGENT
        url = str(request.url)
        seen.append(url)
        if url.endswith("/robots.txt"):
            return httpx2.Response(200, text=robots)
        return pages.get(url, httpx2.Response(404))

    return handle, seen


class FakeSleep:
    def __init__(self) -> None:
        self.calls: list[float] = []

    async def __call__(self, seconds: float) -> None:
        self.calls.append(seconds)


def make(route: Route, redis=None, sleep=None) -> tuple[Fetcher, fakeredis.FakeAsyncRedis]:
    redis = redis or fakeredis.FakeAsyncRedis()
    politeness = Politeness(redis, interval_ms=1, sleep=sleep or FakeSleep())
    return Fetcher(new_client(httpx2.MockTransport(route)), redis, politeness), redis


def html(body: str = "<h1>Gold</h1>") -> httpx2.Response:
    return httpx2.Response(200, text=body, headers={"Content-Type": "text/html; charset=utf-8"})


@pytest.mark.anyio
async def test_fetches_html_page() -> None:
    route, _ = site({PAGE: html()})
    fetcher, _ = make(route)
    fetched = await fetcher.fetch(PAGE)
    assert fetched.kind == "html"
    assert fetched.body == b"<h1>Gold</h1>"


@pytest.mark.anyio
async def test_robots_disallow_is_permanent_and_page_never_requested() -> None:
    route, seen = site({PAGE: html()}, robots="User-agent: *\nDisallow: /cards/")
    fetcher, _ = make(route)
    with pytest.raises(PermanentError, match="robots.txt"):
        await fetcher.fetch(PAGE)
    assert PAGE not in seen


@pytest.mark.anyio
async def test_robots_is_cached_per_host() -> None:
    other = "https://www.demo-bank.example/cards/platinum"
    route, seen = site({PAGE: html(), other: html()})
    fetcher, _ = make(route)
    await fetcher.fetch(PAGE)
    await fetcher.fetch(other)
    assert sum(url.endswith("/robots.txt") for url in seen) == 1


@pytest.mark.anyio
async def test_second_request_to_same_domain_waits_for_the_slot() -> None:
    redis = fakeredis.FakeAsyncRedis()
    sleep = FakeSleep()

    async def release_after_two_polls(seconds: float) -> None:
        await sleep(seconds)
        if len(sleep.calls) == 2:  # the 5 s slot "ends"
            await redis.delete("fetch:next:www.demo-bank.example")

    politeness = Politeness(redis, interval_ms=5000, sleep=release_after_two_polls)
    await politeness.wait_for_slot("www.demo-bank.example")
    assert sleep.calls == []
    assert 0 < await redis.pttl("fetch:next:www.demo-bank.example") <= 5000
    await politeness.wait_for_slot("www.demo-bank.example")
    assert len(sleep.calls) == 2


@pytest.mark.anyio
async def test_pdf_content_type_gives_pdf_kind() -> None:
    url = "https://www.demo-bank.example/docs/gold-mitc.pdf"
    pdf = httpx2.Response(200, content=b"%PDF-1.7", headers={"Content-Type": "application/pdf"})
    route, _ = site({url: pdf})
    fetcher, _ = make(route)
    assert (await fetcher.fetch(url)).kind == "pdf"


def test_kind_falls_back_to_hint() -> None:
    assert kind_of("application/octet-stream", "pdf") == "pdf"
    with pytest.raises(PermanentError):
        kind_of("image/png", None)


@pytest.mark.anyio
async def test_redirect_within_same_site_is_followed() -> None:
    new = "https://cards.demo-bank.example/gold"
    moved = httpx2.Response(301, headers={"Location": new})
    route, _ = site({PAGE: moved, new: html()})
    fetcher, _ = make(route)
    assert (await fetcher.fetch(PAGE)).url == new


@pytest.mark.anyio
async def test_redirect_to_another_site_is_refused() -> None:
    moved = httpx2.Response(302, headers={"Location": "https://evil.example/gold"})
    route, seen = site({PAGE: moved})
    fetcher, _ = make(route)
    with pytest.raises(PermanentError, match="another site"):
        await fetcher.fetch(PAGE)
    assert not any("evil.example" in url for url in seen)


@pytest.mark.anyio
async def test_redirect_to_http_is_refused() -> None:
    moved = httpx2.Response(302, headers={"Location": "http://www.demo-bank.example/gold"})
    route, _ = site({PAGE: moved})
    fetcher, _ = make(route)
    with pytest.raises(PermanentError):
        await fetcher.fetch(PAGE)


@pytest.mark.anyio
async def test_503_is_retryable() -> None:
    route, _ = site({PAGE: httpx2.Response(503)})
    fetcher, _ = make(route)
    with pytest.raises(RetryableError):
        await fetcher.fetch(PAGE)


@pytest.mark.anyio
async def test_404_is_permanent() -> None:
    route, _ = site({})
    fetcher, _ = make(route)
    with pytest.raises(PermanentError, match="404"):
        await fetcher.fetch(PAGE)


@pytest.mark.anyio
async def test_timeout_is_retryable() -> None:
    def route(request: httpx2.Request) -> httpx2.Response:
        if str(request.url).endswith("/robots.txt"):
            return httpx2.Response(404)
        raise httpx2.ReadTimeout("slow bank", request=request)

    fetcher, _ = make(route)
    with pytest.raises(RetryableError):
        await fetcher.fetch(PAGE)


def test_registrable_domain() -> None:
    assert registrable_domain("www.hdfcbank.com") == "hdfcbank.com"
    assert registrable_domain("www.hsbc.co.in") == "hsbc.co.in"
    assert registrable_domain("cards.demo-bank.example") == "demo-bank.example"
