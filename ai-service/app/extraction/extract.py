"""The terms.extract job.

Normalise the documents, then reuse a cached extraction or ask Claude once,
log the call and its cost, and hand the draft to core-api for validation and review."""

import asyncio
import hashlib
from typing import Any

from app.core_client import CoreClient
from app.errors import PermanentError
from app.extraction.config import ModelsConfig
from app.extraction.costs import cost_micros, priciest, to_usd, worst_case_micros
from app.extraction.llm import ClaudeExtractor, LlmResponse
from app.extraction.prompt import PROMPT_VERSION, DocumentText, system_prompt, user_message
from app.extraction.result import ExtractionResult
from app.normalise.normalise import normalise
from app.object_store import ObjectStore

PURPOSE = "extract"
MOCK_MODEL = "mock"


def cache_key(document_hashes: list[str], prompt_version: str, model: str) -> str:
    joined = "\n".join([*sorted(document_hashes), prompt_version, model])
    return hashlib.sha256(joined.encode()).hexdigest()


class ExtractHandler:
    def __init__(
        self,
        core: CoreClient,
        store: ObjectStore,
        extractor: ClaudeExtractor,
        models: ModelsConfig,
        budget_usd,
        mocked: bool = False,
    ) -> None:
        self._core = core
        # LLM_MODE=mock: drafts and cache entries are labelled "mock", so a recorded answer can
        # never be reused or reviewed as if a real model had read the documents.
        self._mocked = mocked
        self._store = store
        self._extractor = extractor
        self._models = models
        self._budget_micros = int(budget_usd * 1_000_000)

    async def __call__(self, job: dict[str, Any]) -> dict[str, Any]:
        payload = job["payload"]
        documents = await self._normalise_all(payload["documents"])
        task = self._models.extract
        model = MOCK_MODEL if self._mocked else task.model
        key = cache_key([d.sha256 for d in documents], PROMPT_VERSION, model)
        object_key = f"extractions/{key}.json"

        if await self._store.exists(object_key):
            result = ExtractionResult.model_validate_json(await self._store.get(object_key))
            await self._log(job["id"], model, cache_hit=True)
            cost, cache_hit = 0, True
        else:
            cache_hit = False
            result, cost = await self._call_claude(job["id"], payload["card_slug"], documents)
            # Stored before core-api is called: a retry after a failed callback does not pay again.
            await self._store.put(
                object_key, result.model_dump_json(by_alias=True).encode(), "application/json"
            )

        draft = await self._core.post_rule_draft(
            {
                "job_id": job["id"],
                "card_id": payload["card_id"],
                "refresh_id": payload["refresh_id"],
                "extraction": result.model_dump(mode="json", by_alias=True, exclude_none=True),
                "model": model,
                "prompt_version": PROMPT_VERSION,
            }
        )
        return {
            "rule_set_id": draft.get("rule_set_id"),
            "status": draft.get("status"),
            "cache_key": key,
            "cache_hit": cache_hit,
            "cost_usd_micros": cost,
        }

    async def _normalise_all(self, docs: list[dict[str, Any]]) -> list[DocumentText]:
        out = []
        for d in docs:
            raw = await self._store.get(d["object_key"])
            text = await asyncio.to_thread(normalise, raw, d["kind"])
            # Core keeps exactly the text the model saw, for the quote check and the review page.
            await self._core.put_document_text(d["source_document_id"], text)
            out.append(DocumentText(url=d["url"], sha256=d["sha256"], kind=d["kind"], text=text))
        return out

    async def _call_claude(
        self, job_id: int, card_slug: str, documents: list[DocumentText]
    ) -> tuple[ExtractionResult, int]:
        system = system_prompt()
        user = user_message(card_slug, documents)
        task = self._models.extract
        spent = await self._core.llm_total_usd(PURPOSE)
        worst = worst_case_micros(self._models.prices, len(system) + len(user), task.max_tokens)
        spent_micros = int(spent * 1_000_000)
        if spent_micros + worst > self._budget_micros:
            raise PermanentError(
                f"extraction budget reached: spent ${to_usd(spent_micros)}, "
                f"this call could cost up to ${to_usd(worst)}, "
                f"limit ${to_usd(self._budget_micros)} (LLM_EXTRACT_BUDGET_USD)"
            )
        response = await self._extractor.run(system, user)
        cost = self._cost(response)
        await self._log(job_id, response.model, response=response, cost=cost)
        if response.result is None:
            raise PermanentError(response.problem or "no usable answer")
        return response.result, cost

    def _cost(self, response: LlmResponse) -> int:
        # An unknown model (for example a fallback) is charged at the highest known prices.
        price = self._models.prices.get(response.model) or priciest(self._models.prices)
        return cost_micros(
            price, response.input_tokens, response.output_tokens, response.cache_read_tokens
        )

    async def _log(
        self,
        job_id: int,
        model: str,
        cache_hit: bool = False,
        response: LlmResponse | None = None,
        cost: int = 0,
    ) -> None:
        await self._core.post_llm_call(
            {
                "job_id": job_id,
                "purpose": PURPOSE,
                "model": model,
                "input_tokens": response.input_tokens if response else 0,
                "output_tokens": response.output_tokens if response else 0,
                "cache_read_tokens": response.cache_read_tokens if response else 0,
                "cost_usd_micros": cost,
                "latency_ms": response.latency_ms if response else 0,
                "cache_hit": cache_hit,
                "stop_reason": response.stop_reason if response else "cache_hit",
            }
        )
