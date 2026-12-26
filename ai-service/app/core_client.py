"""Client for core-api's /internal endpoints. The AI service never touches Postgres directly."""

from decimal import Decimal
from typing import Any

import httpx2

from app.errors import JobAlreadyFinished, PermanentError, RetryableError


class CoreClient:
    def __init__(
        self,
        base_url: str,
        service_token: str,
        transport: httpx2.AsyncBaseTransport | None = None,
        timeout: float = 10.0,
    ) -> None:
        self._client = httpx2.AsyncClient(
            base_url=base_url.rstrip("/"),
            headers={"Authorization": f"Bearer {service_token}"},
            timeout=timeout,
            transport=transport,
        )

    async def aclose(self) -> None:
        await self._client.aclose()

    async def _call(self, method: str, path: str, json: Any = None, params: Any = None) -> Any:
        try:
            response = await self._client.request(method, path, json=json, params=params)
        except httpx2.TransportError as e:
            raise RetryableError(f"core-api unreachable: {e}") from e
        if response.status_code == 409 and path.endswith("/start"):
            raise JobAlreadyFinished(path)
        if response.status_code >= 500:
            raise RetryableError(f"core-api {response.status_code} on {path}")
        if response.status_code >= 400:
            raise PermanentError(
                f"core-api {response.status_code} on {path}: {response.text[:500]}"
            )
        if not response.content:
            return None
        return response.json()

    # Job lifecycle
    async def start_job(self, job_id: int) -> dict[str, Any]:
        return await self._call("POST", f"/internal/jobs/{job_id}/start")

    async def succeed_job(self, job_id: int, result: dict[str, Any]) -> dict[str, Any]:
        return await self._call("POST", f"/internal/jobs/{job_id}/succeed", json={"result": result})

    async def fail_attempt(self, job_id: int, error: str, retryable: bool) -> dict[str, Any]:
        return await self._call(
            "POST",
            f"/internal/jobs/{job_id}/fail-attempt",
            json={"error": error, "retryable": retryable},
        )

    # Pipeline
    async def post_source_document(self, body: dict[str, Any]) -> dict[str, Any]:
        return await self._call("POST", "/internal/source-documents", json=body)

    async def put_document_text(self, document_id: int, text: str) -> None:
        await self._call(
            "PUT", f"/internal/source-documents/{document_id}/text", json={"text": text}
        )

    async def document_text(self, document_id: int) -> str:
        body = await self._call("GET", f"/internal/source-documents/{document_id}/text")
        return str(body["text"])

    async def post_term_changes(self, body: dict[str, Any]) -> dict[str, Any]:
        return await self._call("POST", "/internal/term-changes", json=body)

    async def post_llm_call(self, body: dict[str, Any]) -> None:
        await self._call("POST", "/internal/llm-calls", json=body)

    async def llm_total_usd(self, purpose: str) -> Decimal:
        body = await self._call("GET", "/internal/llm-calls/total", params={"purpose": purpose})
        return Decimal(body["cost_usd_micros"]) / Decimal(1_000_000)

    async def llm_month_usd(self) -> Decimal:
        body = await self._call("GET", "/internal/llm-calls/month")
        return Decimal(body["cost_usd_micros"]) / Decimal(1_000_000)

    async def post_rule_draft(self, body: dict[str, Any]) -> dict[str, Any]:
        return await self._call("POST", "/internal/rule-drafts", json=body)

    # Statements (F7)
    async def post_statement_parsed(
        self, statement_id: int, body: dict[str, Any]
    ) -> dict[str, Any]:
        return await self._call("POST", f"/internal/statements/{statement_id}/parsed", json=body)

    async def statement_failed(self, statement_id: int, message: str) -> None:
        await self._call(
            "POST", f"/internal/statements/{statement_id}/failed", json={"message": message}
        )

    async def statement_file_deleted(self, statement_id: int) -> None:
        await self._call("POST", f"/internal/statements/{statement_id}/file-deleted")

    # F6 chat: the agent's tools (one core endpoint each) and the checked answer of a turn
    async def agent_raw(self, method: str, path: str, json: Any = None, params: Any = None) -> str:
        """A tool call: the response body as text, so the model and the number check read the
        same characters. A 4xx answer is returned as an error object, not raised: the model
        can correct its input (a missing category, a card not in the wallet)."""
        try:
            response = await self._client.request(method, path, json=json, params=params)
        except httpx2.TransportError as e:
            raise RetryableError(f"core-api unreachable: {e}") from e
        if response.status_code >= 500:
            raise RetryableError(f"core-api {response.status_code} on {path}")
        if response.status_code >= 400:
            return response.text or f'{{"error": "{response.status_code}"}}'
        return response.text

    async def post_chat_answer(self, body: dict[str, Any]) -> None:
        await self._call("POST", "/internal/chat/answers", json=body)
