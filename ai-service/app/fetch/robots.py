"""robots.txt check, cached per host in Redis for 24 hours (F2 D8)."""

from collections.abc import Awaitable, Callable
from urllib.parse import urlsplit
from urllib.robotparser import RobotFileParser

from redis.asyncio import Redis

from app.errors import PermanentError

CACHE_SECONDS = 24 * 3600
# Fetches robots.txt and returns (status, text). Injected so robots.txt goes
# through the same client and politeness as the pages.
RobotsLoader = Callable[[str], Awaitable[tuple[int, str]]]


class RobotsChecker:
    def __init__(self, redis: Redis, user_agent: str, load: RobotsLoader) -> None:
        self._redis = redis
        self._user_agent = user_agent
        self._load = load

    async def check(self, url: str) -> None:
        """Raises PermanentError when robots.txt disallows the URL for our user agent."""
        parts = urlsplit(url)
        robots_url = f"{parts.scheme}://{parts.netloc}/robots.txt"
        cache_key = f"robots:{parts.netloc}"
        cached = await self._redis.get(cache_key)
        if cached is None:
            status, text = await self._load(robots_url)
            # 4xx: no robots.txt, everything allowed. 5xx: treat the site as fully
            # disallowed, as RFC 9309 recommends, but cache that for an hour only.
            if 400 <= status < 500:
                text, ttl = "", CACHE_SECONDS
            elif status >= 500:
                text, ttl = "User-agent: *\nDisallow: /", 3600
            else:
                ttl = CACHE_SECONDS
            await self._redis.set(cache_key, text, ex=ttl)
        else:
            text = cached.decode() if isinstance(cached, bytes) else cached
        parser = RobotFileParser()
        parser.parse(text.splitlines())
        if not parser.can_fetch(self._user_agent, url):
            raise PermanentError(f"blocked by robots.txt: {url}")
