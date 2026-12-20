"""Job type to handler. A handler takes the job (as core-api returned it) and returns its result."""

from app.worker.consumer import Handler


def build_handlers(**handlers: Handler) -> dict[str, Handler]:
    """Maps job types to handlers: build_handlers(fetch=..., extract=..., statement=...)."""
    names = {"fetch": "terms.fetch", "extract": "terms.extract", "statement": "statement.parse"}
    return {names[k]: v for k, v in handlers.items()}
