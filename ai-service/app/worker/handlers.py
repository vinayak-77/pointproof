"""Job type to handler. A handler takes the job (as core-api returned it) and returns its result."""

from app.worker.consumer import Handler


def build_handlers(**handlers: Handler) -> dict[str, Handler]:
    """Maps job types to handlers: build_handlers(fetch=..., extract=..., diff=...)."""
    names = {
        "fetch": "terms.fetch",
        "extract": "terms.extract",
        "statement": "statement.parse",
        "diff": "terms.diff",
    }
    return {names[k]: v for k, v in handlers.items()}
