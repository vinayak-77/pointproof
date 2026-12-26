"""The statement.parse job (F7-S2..S5).

1. Read the password from Redis when the upload had one (kept 1 hour, never in the database).
2. Read the PDF from the object store and pull out each page's text.
3. Parse it: the bank's layout parser if one matches, else the model (flagged "please check").
4. Send the masked transactions to core-api, which adds spends and tells the user.
5. Delete the PDF and tell core-api it is gone, on success and on any permanent failure.

A problem the user can fix (wrong password, unsupported layout) is sent to core-api as the
message to show; any other failure shows core-api's generic message. Retryable failures (core-api
or the store down) keep the PDF so the retry can read it. The password is never logged.
"""

import logging
from typing import Any

from app.errors import PermanentError
from app.statements import errors
from app.statements.errors import StatementProblem
from app.statements.layouts import demo_bank
from app.statements.model import ParsedStatement
from app.statements.pdf import page_texts

log = logging.getLogger(__name__)

PARSERS = (demo_bank.parse,)


def password_key(statement_id: int) -> str:
    return f"statement:password:{statement_id}"


class StatementHandler:
    def __init__(self, core: Any, store: Any, redis: Any, reader: Any | None) -> None:
        self._core = core
        self._store = store
        self._redis = redis
        self._reader = reader  # LlmStatementReader, or None to support known layouts only

    async def __call__(self, job: dict[str, Any]) -> dict[str, Any]:
        payload = job["payload"]
        statement_id = int(payload["statement_id"])
        key = payload["object_key"]
        try:
            parsed = await self._parse(
                job["id"], statement_id, key, bool(payload.get("has_password"))
            )
            result = await self._core.post_statement_parsed(statement_id, parsed.body())
        except StatementProblem as e:
            await self._core.statement_failed(statement_id, str(e))
            await self._delete(statement_id, key)
            raise
        except PermanentError:
            await self._delete(statement_id, key)
            raise
        await self._delete(statement_id, key)
        return {
            "statement_id": statement_id,
            "layout": parsed.layout,
            "transactions": len(parsed.transactions),
            "spends": result.get("spends", 0) if result else 0,
        }

    async def _parse(
        self, job_id: int, statement_id: int, key: str, has_password: bool
    ) -> ParsedStatement:
        password = None
        if has_password:
            raw = await self._redis.get(password_key(statement_id))
            if raw is None:
                raise StatementProblem(errors.PASSWORD_EXPIRED)
            password = raw.decode() if isinstance(raw, bytes) else str(raw)
        if not await self._store.exists(key):
            raise StatementProblem(errors.FILE_EXPIRED)
        pages = page_texts(await self._store.get(key), password)
        parsed = next((p for p in (parse(pages) for parse in PARSERS) if p is not None), None)
        if parsed is None:
            if self._reader is None:
                raise StatementProblem(errors.UNSUPPORTED)
            parsed = await self._reader.read(pages, job_id)
        if not parsed.transactions:
            raise StatementProblem(errors.NO_TRANSACTIONS)
        return parsed

    async def _delete(self, statement_id: int, key: str) -> None:
        await self._store.delete(key)
        await self._core.statement_file_deleted(statement_id)
        log.info("statement %s: PDF deleted", statement_id)
