"""Chat evals (F6-S5).

grounding (default, free): runs the number-and-source check on the hand-labelled replies in
evals/chat/grounding.jsonl. Each case gives one tool result, a question and a reply that should
pass or fail. Scores: bad replies caught, good replies passed (false alarms are good replies that
failed). No model is called.

    uv run python -m app.evals.run_chat                 # writes evals/chat/results/latest.json

questions: asks the agent every question in evals/chat/questions.jsonl through a running core-api
as one Demo Bank user, and scores correct card, figure, citation and grounding. With LLM_MODE=mock
only the recorded turns answer; with LLM_MODE=live it spends money, so it needs --spend.

    uv run python -m app.evals.run_chat --questions --user-id 1 [--spend]
"""

import argparse
import asyncio
import json
from pathlib import Path
from typing import Any

from app.chat.grounding import Evidence, check
from app.chat.tools import ToolResult

ROOT = Path(__file__).resolve().parents[3]
GROUNDING = ROOT / "evals" / "chat" / "grounding.jsonl"
QUESTIONS = ROOT / "evals" / "chat" / "questions.jsonl"
RESULTS = ROOT / "evals" / "chat" / "results" / "latest.json"


def load(path: Path) -> list[dict[str, Any]]:
    return [json.loads(line) for line in path.read_text().splitlines() if line.strip()]


def score_grounding(case: dict[str, Any]) -> dict[str, Any]:
    evidence = Evidence()
    evidence.add_question(case["question"])
    if case.get("tool"):
        text = json.dumps(case["result"], ensure_ascii=False)
        evidence.add(ToolResult(case["tool"], {}, text))
    result = check(case["reply"], evidence)
    got = "pass" if result.ok else "fail"
    return {
        "id": case["id"],
        "why": case["why"],
        "expect": case["expect"],
        "got": got,
        "right": got == case["expect"],
        "unknown_numbers": result.unknown_numbers,
        "unknown_sources": result.unknown_sources,
    }


def run_grounding(path: Path = GROUNDING) -> dict[str, Any]:
    rows = [score_grounding(c) for c in load(path)]
    bad = [r for r in rows if r["expect"] == "fail"]
    good = [r for r in rows if r["expect"] == "pass"]
    return {
        "cases": len(rows),
        "bad_replies": len(bad),
        "bad_caught": sum(r["right"] for r in bad),
        "good_replies": len(good),
        "false_alarms": sum(not r["right"] for r in good),
        "rows": rows,
    }


def score_answer(q: dict[str, Any], answer: dict[str, Any]) -> dict[str, Any]:
    text = answer["text"]
    keys = [c["key"] for c in answer["citations"]]
    card = q.get("expect_card")
    figure = q.get("expect_figure")
    cite = q.get("expect_citation")
    return {
        "id": q["id"],
        "outcome": answer["outcome"],
        "card": card is None or any(k.startswith(f"{card}/") for k in keys) or card in text,
        "figure": figure is None or figure in text,
        "citation": cite is None or cite in keys,
        "grounded": answer["outcome"] in ("grounded", "regenerated", "declined"),
    }


async def run_questions(user_id: int, spend: bool) -> dict[str, Any]:
    from app.chat.agent import PURPOSE, ChatAgent
    from app.core_client import CoreClient
    from app.extraction.config import get_models
    from app.llm.cap import MonthlyCap
    from app.llm.mock import MockAnthropic, client_for
    from app.settings import get_settings

    settings = get_settings()
    if settings.llm_mode == "live" and not spend:
        raise SystemExit("LLM_MODE=live costs money: add --spend to run the questions")
    core = CoreClient(settings.core_api_url, settings.service_token, timeout=20.0)
    models = get_models()
    client = client_for(settings, PURPOSE, MonthlyCap(core, models, settings.llm_monthly_cap_usd))
    agent = ChatAgent(client, _NoStore(core), models, mocked=isinstance(client, MockAnthropic))
    rows = []
    try:
        for i, q in enumerate(load(QUESTIONS)):
            request = {"conversation_id": -1 - i, "user_id": user_id, "message": q["question"]}
            answer = next(e.data async for e in agent.turn(request) if e.name == "answer")
            rows.append(score_answer(q, answer))
    finally:
        await core.aclose()
    return {
        "questions": len(rows),
        **{k: sum(r[k] for r in rows) for k in ("card", "figure", "citation", "grounded")},
        "rows": rows,
    }


class _NoStore:
    """The eval's answers are not stored in any conversation."""

    def __init__(self, core: Any) -> None:
        self._core = core

    def __getattr__(self, name: str) -> Any:
        return getattr(self._core, name)

    async def post_chat_answer(self, body: dict[str, Any]) -> None:
        return None


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--questions", action="store_true")
    parser.add_argument("--user-id", type=int)
    parser.add_argument("--spend", action="store_true")
    args = parser.parse_args()
    if args.questions:
        if args.user_id is None:
            raise SystemExit(
                "--questions needs --user-id (a local user holding the Demo Bank cards)"
            )
        result = asyncio.run(run_questions(args.user_id, args.spend))
        print(json.dumps({k: v for k, v in result.items() if k != "rows"}, indent=1))
        return
    result = run_grounding()
    RESULTS.parent.mkdir(parents=True, exist_ok=True)
    RESULTS.write_text(json.dumps(result, ensure_ascii=False, indent=1) + "\n")
    print(json.dumps({k: v for k, v in result.items() if k != "rows"}, indent=1))
    for r in result["rows"]:
        if not r["right"]:
            print("wrong:", r["id"], r["why"], r["unknown_numbers"], r["unknown_sources"])


if __name__ == "__main__":
    main()
