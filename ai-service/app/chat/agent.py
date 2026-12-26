"""The chat agent (F6-S1): a manual tool loop on the Claude Messages API, run by us so that tool
budgets, logging and the grounding check stay in code.

One turn:
1. The question (personal data masked) and the last few turns go to the model with the tools.
2. While the model asks for tools, run them against core-api (at most MAX_ROUNDS rounds) and send
   a status event for each, so the user sees progress.
3. An answer given before any tool ran is sent back once with the request to look it up; a second
   one is not shown, because nothing can be checked against. Only a question back to the user or
   the fixed reply for other topics needs no tool.
4. Check the final text (grounding.py). A failure gets one regeneration with the reason; a second
   failure, a round or token limit, or a refusal gives the templated answer built from the tool
   output. The answer is sent only after it passes, so an unchecked number never reaches the
   screen (F6 D2).
5. Store the answer in core-api, then send it.

LLM_MODE=mock plays recorded turns from fixtures/llm/chat/ at $0. LLM_MODE=local asks a free model
on this machine (Ollama) and is logged at $0; the same checks apply. LLM_MODE=live spends money
within LLM_MONTHLY_CAP_USD (the client is wrapped by the monthly stop) and the per-user quota.
"""

import json
import logging
import re
import time
from collections.abc import AsyncIterator
from dataclasses import dataclass
from typing import Any

import anthropic

from app.chat.grounding import Checked, Evidence, check, template
from app.chat.prompt import DECLINE, LOOK_IT_UP, REGENERATE, SYSTEM
from app.chat.tools import STATUS, TOOLS, ToolRunner
from app.errors import PermanentError, RetryableError
from app.extraction.config import ModelsConfig
from app.extraction.costs import cost_micros, priciest
from app.llm.mock import MODEL as MOCK_MODEL
from app.statements.masking import mask

log = logging.getLogger(__name__)

PURPOSE = "chat"
MAX_ROUNDS = 4
TURN_OUTPUT_TOKENS = 6000
# A question with one of these words is never off topic, so a refusal of it is asked about again.
ABOUT_CARDS = re.compile(
    r"\b(?:cards?|fees?|lounges?|points?|rewards?|cashback|milestones?|waive\w*|vouchers?)\b",
    re.IGNORECASE,
)
UNAVAILABLE = "The assistant is not available right now. The best-card form still works."


@dataclass(frozen=True)
class Event:
    name: str
    data: dict[str, Any]

    def sse(self) -> str:
        return f"event: {self.name}\ndata: {json.dumps(self.data, ensure_ascii=False)}\n\n"


def _block_dict(block: Any) -> dict[str, Any]:
    """An answer's content block as a plain dict for the next request (thinking blocks included,
    unchanged, as the API needs them back)."""
    if hasattr(block, "model_dump"):
        return dict(block.model_dump(exclude_none=True))
    if block.type == "tool_use":
        return {"type": "tool_use", "id": block.id, "name": block.name, "input": block.input}
    return {"type": "text", "text": block.text}


def _text(response: Any) -> str:
    return "".join(
        getattr(b, "text", "") for b in response.content if getattr(b, "type", "") == "text"
    ).strip()


class ChatAgent:
    def __init__(
        self,
        client: Any,
        core: Any,
        models: ModelsConfig,
        mocked: bool,
        local_model: str | None = None,
    ) -> None:
        self._client = client
        self._core = core
        self._models = models
        self._task = models.chat
        self._mocked = mocked
        self._local_model = local_model

    async def aclose(self) -> None:
        close = getattr(self._core, "aclose", None)
        if close is not None:
            await close()

    def _messages(self, request: dict[str, Any]) -> list[dict[str, Any]]:
        messages: list[dict[str, Any]] = []
        for turn in request.get("history") or []:
            role = turn.get("role")
            text = str(turn.get("text") or "")
            if role not in ("user", "assistant") or not text:
                continue
            if messages and messages[-1]["role"] == role:
                messages[-1]["content"] += "\n\n" + text
            else:
                messages.append({"role": role, "content": mask(text) if role == "user" else text})
        question = mask(str(request["message"]))
        summary = request.get("summary")
        content = (
            f"<earlier_questions>{summary}</earlier_questions>\n\n{question}"
            if summary
            else question
        )
        if messages and messages[-1]["role"] == "user":
            messages[-1]["content"] += "\n\n" + content
        else:
            messages.append({"role": "user", "content": content})
        return messages

    def _look_again(self, request: dict[str, Any]) -> list[dict[str, Any]]:
        """The question once more, without earlier answers: a small model copies them, and they
        show an answer with no lookup before it."""
        asked = [
            mask(str(t["text"]))
            for t in request.get("history") or []
            if t.get("role") == "user" and t.get("text")
        ]
        parts = [str(request["summary"])] if request.get("summary") else []
        parts += asked
        earlier = "\n".join(parts)
        content = f"<earlier_questions>{earlier}</earlier_questions>\n\n" if earlier else ""
        content += f"{mask(str(request['message']))}\n\n({LOOK_IT_UP})"
        return [{"role": "user", "content": content}]

    async def turn(self, request: dict[str, Any]) -> AsyncIterator[Event]:
        """Yields status events, then one answer event, then done."""
        conversation_id = int(request["conversation_id"])
        user_id = int(request["user_id"])
        runner = ToolRunner(self._core, user_id)
        evidence = Evidence()
        evidence.add_question(str(request["message"]))
        messages = self._messages(request)
        rounds = 0
        output_tokens = 0
        regenerated = False
        sent_to_look = False
        outcome = "error"
        checked: Checked | None = None
        while True:
            try:
                response = await self._ask(messages, conversation_id)
            except (PermanentError, RetryableError) as e:
                log.warning("chat turn %s: no model answer (%s)", conversation_id, e)
                checked, outcome = self._template_or_unavailable(evidence)
                break
            output_tokens += int(getattr(response.usage, "output_tokens", 0) or 0)
            if response.stop_reason == "tool_use":
                if rounds >= MAX_ROUNDS or output_tokens > TURN_OUTPUT_TOKENS:
                    checked, outcome = template(evidence), "limited"
                    break
                rounds += 1
                messages.append(
                    {"role": "assistant", "content": [_block_dict(b) for b in response.content]}
                )
                results = []
                for block in response.content:
                    if getattr(block, "type", "") != "tool_use":
                        continue
                    yield Event("status", {"text": STATUS.get(block.name, "Looking this up")})
                    result = await runner.run(block.name, block.input)
                    evidence.add(result)
                    content = result.text
                    if evidence.sources:
                        content += f"\n\nSources you may cite, copied exactly: {evidence.markers()}"
                    results.append(
                        {"type": "tool_result", "tool_use_id": block.id, "content": content}
                    )
                messages.append({"role": "user", "content": results})
                continue
            text = _text(response).replace("**", "")  # the page shows plain text
            if response.stop_reason != "end_turn" or not text:
                checked, outcome = template(evidence), "template"
                break
            declined = text.startswith(DECLINE)
            if (
                not evidence.results
                and not text.endswith("?")
                and not (declined and not ABOUT_CARDS.search(str(request["message"])))
            ):
                # A small model sometimes declines or answers from memory without looking.
                if not sent_to_look and output_tokens <= TURN_OUTPUT_TOKENS:
                    sent_to_look = True
                    messages = self._look_again(request)
                    continue
                if not declined:
                    log.info("chat turn %s: answered twice without a tool", conversation_id)
                    checked, outcome = template(evidence), "template"
                    break
            attempt = check(text, evidence)
            if attempt.ok:
                checked = attempt
                outcome = "regenerated" if regenerated else "grounded"
                if declined:
                    outcome = "declined"
                break
            if regenerated or output_tokens > TURN_OUTPUT_TOKENS:
                log.info(
                    "chat turn %s: answer failed the check twice (%s %s)",
                    conversation_id,
                    attempt.unknown_numbers,
                    attempt.unknown_sources,
                )
                checked, outcome = template(evidence), "template"
                break
            regenerated = True
            yield Event("status", {"text": "Checking the figures"})
            what = []
            if attempt.unknown_numbers:
                what.append("the numbers " + ", ".join(attempt.unknown_numbers))
            if attempt.unknown_sources:
                what.append("the source keys " + ", ".join(attempt.unknown_sources))
            retry = REGENERATE.format(
                what=" and ".join(what), markers=evidence.markers() or "none, so cite nothing"
            )
            messages.append(
                {"role": "assistant", "content": [_block_dict(b) for b in response.content]}
            )
            messages.append({"role": "user", "content": retry})
        answer = {"text": checked.text, "citations": checked.citations, "outcome": outcome}
        try:
            await self._core.post_chat_answer(
                {"conversation_id": conversation_id, "user_id": user_id, **answer}
            )
        except (PermanentError, RetryableError) as e:
            log.warning("chat turn %s: answer not stored (%s)", conversation_id, e)
        yield Event("answer", answer)
        yield Event("done", {})

    def _template_or_unavailable(self, evidence: Evidence) -> tuple[Checked, str]:
        if evidence.results:
            return template(evidence), "template"
        return Checked(UNAVAILABLE, [], [], []), "error"

    async def _ask(self, messages: list[dict[str, Any]], conversation_id: int) -> Any:
        if self._client is None or self._task is None:
            raise PermanentError("chat has no model (LLM_MODE=live without ANTHROPIC_API_KEY)")
        started = time.monotonic()
        try:
            response = await self._client.messages.create(
                max_tokens=self._task.max_tokens,
                tools=TOOLS,
                messages=messages,
                **self._model_options(),
            )
        except anthropic.APIConnectionError as e:  # includes timeouts
            raise RetryableError(f"model unreachable: {type(e).__name__}") from e
        except anthropic.APIStatusError as e:
            raise PermanentError(f"model answered {e.status_code}: {e.message}") from e
        await self._log(response, int((time.monotonic() - started) * 1000))
        return response

    def _model_options(self) -> dict[str, Any]:
        assert self._task is not None
        if self._local_model:
            # A small local model answers in seconds without thinking. Ollama has no prompt caching.
            return {
                "model": self._local_model,
                "thinking": {"type": "disabled"},
                "system": SYSTEM,
            }
        return {
            "model": self._task.model,
            "output_config": {"effort": self._task.effort},
            # Tools render before the system prompt, so this one breakpoint caches both (F6-S4).
            "system": [{"type": "text", "text": SYSTEM, "cache_control": {"type": "ephemeral"}}],
        }

    async def _log(self, response: Any, latency_ms: int) -> None:
        assert self._task is not None
        usage = response.usage
        free = self._mocked or self._local_model is not None
        if self._mocked:
            model = MOCK_MODEL
        elif self._local_model:
            model = f"local/{self._local_model}"
        else:
            model = getattr(response, "model", self._task.model)
        price = self._models.prices.get(model) or priciest(self._models.prices)
        cache_read = getattr(usage, "cache_read_input_tokens", 0) or 0
        cost = (
            0 if free else cost_micros(price, usage.input_tokens, usage.output_tokens, cache_read)
        )
        try:
            await self._core.post_llm_call(
                {
                    "job_id": None,
                    "purpose": PURPOSE,
                    "model": model,
                    "input_tokens": usage.input_tokens,
                    "output_tokens": usage.output_tokens,
                    "cache_read_tokens": cache_read,
                    "cost_usd_micros": cost,
                    "latency_ms": latency_ms,
                    "cache_hit": cache_read > 0,
                    "stop_reason": response.stop_reason or "unknown",
                }
            )
        except (PermanentError, RetryableError) as e:
            log.warning("chat: model call not logged (%s)", e)
