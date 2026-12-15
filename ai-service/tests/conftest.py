import json
from collections.abc import Callable
from typing import Any

import httpx2
import pytest

from app.core_client import CoreClient


@pytest.fixture
def anyio_backend() -> str:
    return "asyncio"


class FakeCore:
    """Records every call to core-api and answers from a routing function."""

    def __init__(self, route: Callable[[str, str, Any], tuple[int, Any]] | None = None) -> None:
        self.calls: list[tuple[str, str, Any]] = []
        self.route = route or (lambda method, path, body: (200, {}))
        self.client = CoreClient(
            "http://core.test", "svc-token", transport=httpx2.MockTransport(self._handle)
        )

    def _handle(self, request: httpx2.Request) -> httpx2.Response:
        assert request.headers["Authorization"] == "Bearer svc-token"
        body = json.loads(request.content) if request.content else None
        self.calls.append((request.method, request.url.path, body))
        status, payload = self.route(request.method, request.url.path, body)
        return httpx2.Response(status, json=payload)

    def paths(self) -> list[str]:
        return [f"{m} {p}" for m, p, _ in self.calls]


@pytest.fixture
def fake_core() -> Callable[..., FakeCore]:
    return FakeCore
