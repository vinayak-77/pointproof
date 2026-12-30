"""Runs the real extraction on the eval cards and scores it. This spends money.

    uv run python -m app.evals.run_extraction --cards all          # dry run: worst-case cost
    uv run python -m app.evals.run_extraction --cards all --spend  # calls Claude, logs, scores

Uses the worker's prompt, model and client (no cache), logs every call to core-api as purpose
"extract", and stops before starting if the all-time extraction spend plus this run's worst case
would pass LLM_EXTRACT_BUDGET_USD. It needs core-api running, because the ledger is there."""

import argparse
import asyncio
import json
import sys
from datetime import date
from pathlib import Path
from typing import Any

from app.core_client import CoreClient
from app.evals.cards import CARDS_DIR, RESULTS_DIR, ExpectedCard, card_files, load_card
from app.evals.scoring import CardScore, overall, score
from app.extraction.config import ModelsConfig, get_models
from app.extraction.costs import cost_micros, priciest, to_usd, worst_case_micros
from app.extraction.extract import PURPOSE
from app.extraction.llm import ClaudeExtractor
from app.extraction.prompt import PROMPT_VERSION, system_prompt, user_message
from app.settings import get_settings


def worst_case(cards: list[ExpectedCard], models: ModelsConfig) -> int:
    system = system_prompt()
    return sum(
        worst_case_micros(
            models.prices,
            len(system) + len(user_message(c.slug, c.documents)),
            models.extract.max_tokens,
        )
        for c in cards
    )


def budget_problem(spent_micros: int, worst_micros: int, budget_micros: int) -> str | None:
    if spent_micros + worst_micros > budget_micros:
        return (
            f"stopping: spent ${to_usd(spent_micros)} so far, this run could cost up to "
            f"${to_usd(worst_micros)}, limit ${to_usd(budget_micros)} (LLM_EXTRACT_BUDGET_USD)"
        )
    return None


def results_name(day: date, model: str) -> str:
    return f"{day.isoformat()}-{model}-{PROMPT_VERSION}.json"


def table(rows: list[tuple[str, CardScore]]) -> str:
    lines = [f"{'card':<32}{'P':>7}{'R':>7}{'F1':>7}{'rules':>7}{'quotes':>8}"]
    for name, s in rows:
        lines.append(
            f"{name:<32}{s.precision:>7.2f}{s.recall:>7.2f}{s.f1:>7.2f}"
            f"{s.rule_recall:>7.2f}{s.quote_match_rate:>8.2f}"
        )
    return "\n".join(lines)


async def run(cards: list[ExpectedCard], core: Any, extractor: Any, models: ModelsConfig) -> dict:
    rows: list[tuple[str, CardScore]] = []
    total_cost = 0
    per_card: dict[str, Any] = {}
    for card in cards:
        response = await extractor.run(system_prompt(), user_message(card.slug, card.documents))
        price = models.prices.get(response.model) or priciest(models.prices)
        cost = cost_micros(
            price, response.input_tokens, response.output_tokens, response.cache_read_tokens
        )
        total_cost += cost
        await core.post_llm_call(
            {
                "job_id": None,
                "purpose": PURPOSE,
                "model": response.model,
                "input_tokens": response.input_tokens,
                "output_tokens": response.output_tokens,
                "cache_read_tokens": response.cache_read_tokens,
                "cost_usd_micros": cost,
                "latency_ms": response.latency_ms,
                "cache_hit": False,
                "stop_reason": response.stop_reason,
            }
        )
        if response.result is None:
            s = score(card.rule_set, {}, [], [])
            per_card[card.slug] = {**s.as_dict(), "problem": response.problem}
        else:
            extracted = response.result.model_dump(mode="json", by_alias=True, exclude_none=True)
            texts = [d.text for d in card.documents]
            s = score(card.rule_set, extracted["rule_set"], extracted["citations"], texts)
            per_card[card.slug] = s.as_dict()
        per_card[card.slug]["cost_usd"] = str(to_usd(cost))
        rows.append((card.slug, s))
    total = overall([s for _, s in rows])
    rows.append(("overall", total))
    print(table(rows))
    print(f"cost of this run: ${to_usd(total_cost)}")
    return {
        "date": date.today().isoformat(),
        "model": models.extract.model,
        "effort": models.extract.effort,
        "prompt_version": PROMPT_VERSION,
        "cards": per_card,
        "overall": total.as_dict(),
        "cost_usd": str(to_usd(total_cost)),
    }


async def main_async(args: argparse.Namespace) -> int:
    settings = get_settings()
    models = get_models()
    files = card_files(Path(args.cards_dir), args.cards)
    if not files:
        print(f"no expected files for '{args.cards}' in {args.cards_dir}", file=sys.stderr)
        return 2
    cards = [load_card(f) for f in files]
    worst = worst_case(cards, models)
    print(f"{len(cards)} cards, model {models.extract.model}, prompt {PROMPT_VERSION}")
    print(f"worst-case cost of this run: ${to_usd(worst)}")
    if not args.spend:
        print("dry run: add --spend to call Claude")
        return 0
    if not settings.allow_paid_models:
        print("Paid models disabled. Run without --spend for a dry run.", file=sys.stderr)
        return 2
    if not settings.anthropic_api_key:
        print("ANTHROPIC_API_KEY is not set", file=sys.stderr)
        return 2
    core = CoreClient(settings.core_api_url, settings.service_token)
    try:
        spent = int(await core.llm_total_usd(PURPOSE) * 1_000_000)
        problem = budget_problem(spent, worst, int(settings.llm_extract_budget_usd * 1_000_000))
        if problem:
            print(problem, file=sys.stderr)
            return 1
        import anthropic

        client = anthropic.AsyncAnthropic(api_key=settings.anthropic_api_key, max_retries=2)
        report = await run(cards, core, ClaudeExtractor(client, models.extract), models)
    finally:
        await core.aclose()
    out = Path(args.results_dir) / results_name(date.today(), models.extract.model)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=2) + "\n")
    print(f"wrote {out}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cards", default="all", help="all, or one card slug")
    parser.add_argument("--cards-dir", default=str(CARDS_DIR))
    parser.add_argument("--results-dir", default=str(RESULTS_DIR))
    parser.add_argument("--spend", action="store_true", help="call Claude (costs money)")
    return asyncio.run(main_async(parser.parse_args(argv)))


if __name__ == "__main__":
    sys.exit(main())
