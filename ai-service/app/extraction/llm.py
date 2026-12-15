"""One Claude call for an extraction. Streams (32,000 output tokens can take longer than the SDK's
10-minute limit for a plain request), asks for JSON matching ExtractionResult, and returns the usage
even when the answer cannot be used, so every call is logged and charged against the budget."""

import json
import time
from dataclasses import dataclass
from functools import lru_cache
from typing import Any

import anthropic
from pydantic import ValidationError

from app.errors import PermanentError, RetryableError
from app.extraction.config import TaskModel
from app.extraction.result import ExtractionResult

FALLBACK_BETA = "server-side-fallback-2026-07-01"


@dataclass(frozen=True)
class LlmResponse:
    model: str  # the model that answered (a refusal fallback can change it)
    stop_reason: str | None
    input_tokens: int
    output_tokens: int
    cache_read_tokens: int
    latency_ms: int
    result: ExtractionResult | None
    problem: str | None  # why result is None


@lru_cache
def output_schema() -> dict[str, Any]:
    """ExtractionResult's JSON Schema in the form structured outputs accept (the SDK strips what the
    API cannot enforce; we validate those constraints ourselves after the call)."""
    return anthropic.transform_schema(ExtractionResult.model_json_schema())


class ClaudeExtractor:
    def __init__(self, client: Any, task: TaskModel, clock=time.monotonic) -> None:
        self._client = client
        self._task = task
        self._clock = clock

    async def run(self, system: str, user: str) -> LlmResponse:
        started = self._clock()
        try:
            async with self._client.beta.messages.stream(
                model=self._task.model,
                max_tokens=self._task.max_tokens,
                betas=[FALLBACK_BETA],
                fallbacks="default",
                output_config={
                    "effort": self._task.effort,
                    "format": {"type": "json_schema", "schema": output_schema()},
                },
                system=system,
                messages=[{"role": "user", "content": user}],
            ) as stream:
                message = await stream.get_final_message()
        except anthropic.APIConnectionError as e:  # includes timeouts
            raise RetryableError(f"Claude API unreachable: {type(e).__name__}") from e
        except anthropic.APIStatusError as e:
            if e.status_code == 429 or e.status_code >= 500:
                raise RetryableError(f"Claude API {e.status_code}") from e
            raise PermanentError(f"Claude API {e.status_code}: {e.message}") from e
        latency_ms = int((self._clock() - started) * 1000)
        usage = message.usage
        result, problem = _parse(message)
        return LlmResponse(
            model=message.model,
            stop_reason=message.stop_reason,
            input_tokens=usage.input_tokens or 0,
            output_tokens=usage.output_tokens or 0,
            cache_read_tokens=getattr(usage, "cache_read_input_tokens", None) or 0,
            latency_ms=latency_ms,
            result=result,
            problem=problem,
        )


def _parse(message: Any) -> tuple[ExtractionResult | None, str | None]:
    if message.stop_reason == "refusal":
        details = getattr(message, "stop_details", None)
        category = getattr(details, "category", None) if details else None
        return None, f"model refused (category {category})"
    if message.stop_reason == "max_tokens":
        return None, "answer cut off at max_tokens"
    text = next((b.text for b in message.content if b.type == "text"), None)
    if text is None:
        return None, f"no text in the answer (stop_reason {message.stop_reason})"
    try:
        return ExtractionResult.model_validate(json.loads(text)), None
    except (json.JSONDecodeError, ValidationError) as e:
        return None, f"answer does not match ExtractionResult: {str(e)[:500]}"
