"""Wires the pipeline handlers (fetch, extract) with their dependencies."""

from typing import Any

from app.changes.classify import PURPOSE as CHANGE_PURPOSE
from app.changes.classify import ChangeClassifier
from app.changes.handler import DiffHandler
from app.demo.bank import DemoBankFetcher
from app.errors import PermanentError
from app.extraction.config import get_models
from app.extraction.extract import PURPOSE, ExtractHandler
from app.extraction.llm import ClaudeExtractor
from app.fetch.fetcher import Fetcher, new_client
from app.fetch.handler import FetchHandler
from app.fetch.politeness import Politeness
from app.llm.cap import MonthlyCap
from app.llm.mock import MockAnthropic, client_for
from app.statements.handler import StatementHandler
from app.statements.llm_reader import PURPOSE as STATEMENT_PURPOSE
from app.statements.llm_reader import LlmStatementReader


class _NoApiKey:
    """Stands in for the Claude client when LLM_MODE=live but ANTHROPIC_API_KEY is not set:
    extraction fails clearly instead of the worker refusing to start (fetching still works
    without a key)."""

    @property
    def beta(self) -> Any:
        raise PermanentError("ANTHROPIC_API_KEY is not set; extraction is switched off")


def build_pipeline_handlers(settings: Any, core: Any, store: Any, redis: Any) -> dict[str, Any]:
    fetcher: Any = Fetcher(new_client(), redis, Politeness(redis))
    if settings.demo_bank:
        fetcher = DemoBankFetcher(fetcher, redis)
    models = get_models()
    cap = MonthlyCap(core, models, settings.llm_monthly_cap_usd)
    if settings.llm_mode == "live" and settings.anthropic_api_key:
        client: Any = client_for(settings, PURPOSE, cap)
    elif settings.llm_mode == "live":
        client = _NoApiKey()
    else:
        client = MockAnthropic(PURPOSE)
    extract = ExtractHandler(
        core,
        store,
        ClaudeExtractor(client, models.extract),
        models,
        settings.llm_extract_budget_usd,
        mocked=isinstance(client, MockAnthropic),
    )
    statement = StatementHandler(core, store, redis, _statement_reader(settings, core, models, cap))
    diff = DiffHandler(core, _change_classifier(settings, core, models, cap))
    return {
        "fetch": FetchHandler(fetcher, store, core),
        "extract": extract,
        "statement": statement,
        "diff": diff,
    }


def _change_classifier(settings: Any, core: Any, models: Any, cap: MonthlyCap) -> ChangeClassifier:
    """Labels changed passages. In live mode without a key every passage is "unclassified"
    (the diff itself needs no model); in mock mode answers come from fixtures/llm/change/."""
    if settings.llm_mode == "live" and not settings.anthropic_api_key:
        client = None
    else:
        client = client_for(settings, CHANGE_PURPOSE, cap)
    return ChangeClassifier(
        client,
        core,
        models,
        settings.llm_change_budget_usd,
        mocked=isinstance(client, MockAnthropic),
    )


def _statement_reader(
    settings: Any, core: Any, models: Any, cap: MonthlyCap
) -> LlmStatementReader | None:
    """The model fallback for unknown layouts. Off in live mode without a key (known layouts
    still work); in mock mode it answers only from fixtures/llm/statement/."""
    if settings.llm_mode == "live" and not settings.anthropic_api_key:
        return None
    client = client_for(settings, STATEMENT_PURPOSE, cap)
    return LlmStatementReader(
        client,
        core,
        models,
        settings.llm_statement_budget_usd,
        mocked=isinstance(client, MockAnthropic),
    )
