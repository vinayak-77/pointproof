"""Wires the pipeline handlers (fetch, extract) with their dependencies."""

from typing import Any

from app.errors import PermanentError
from app.extraction.config import get_models
from app.extraction.extract import ExtractHandler
from app.extraction.llm import ClaudeExtractor
from app.fetch.fetcher import Fetcher, new_client
from app.fetch.handler import FetchHandler
from app.fetch.politeness import Politeness


class _NoApiKey:
    """Stands in for the Claude client when ANTHROPIC_API_KEY is not set: extraction fails clearly
    instead of the worker refusing to start (fetching still works without a key)."""

    @property
    def beta(self) -> Any:
        raise PermanentError("ANTHROPIC_API_KEY is not set; extraction is switched off")


def build_pipeline_handlers(settings: Any, core: Any, store: Any, redis: Any) -> dict[str, Any]:
    fetcher = Fetcher(new_client(), redis, Politeness(redis))
    models = get_models()
    if settings.anthropic_api_key:
        import anthropic

        client: Any = anthropic.AsyncAnthropic(api_key=settings.anthropic_api_key, max_retries=2)
    else:
        client = _NoApiKey()
    extract = ExtractHandler(
        core,
        store,
        ClaudeExtractor(client, models.extract),
        models,
        settings.llm_extract_budget_usd,
    )
    return {"fetch": FetchHandler(fetcher, store, core), "extract": extract}
