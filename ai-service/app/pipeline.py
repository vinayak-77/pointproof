"""Wires the pipeline handlers (fetch, extract) with their dependencies."""

from typing import Any

from app.fetch.fetcher import Fetcher, new_client
from app.fetch.handler import FetchHandler
from app.fetch.politeness import Politeness


def build_pipeline_handlers(settings: Any, core: Any, store: Any, redis: Any) -> dict[str, Any]:
    fetcher = Fetcher(new_client(), redis, Politeness(redis))
    return {"fetch": FetchHandler(fetcher, store, core)}
