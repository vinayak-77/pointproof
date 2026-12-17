"""Errors the worker reports to core-api. core-api decides retries (F2 D6)."""


class PermanentError(Exception):
    """A failure that retrying cannot fix: robots block, 404, refusal, budget reached."""


class RetryableError(Exception):
    """A temporary failure: timeouts, 5xx, connection errors."""


class JobAlreadyFinished(Exception):
    """core-api answered 409 to start: the job succeeded or failed already (a duplicate message)."""
