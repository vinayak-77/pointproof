"""Change detection eval (F9): does the diff catch every real change and nothing else?

Runs the diff (diff.py) and the cosmetic check on the constructed pairs in evals/change/pairs.jsonl,
then the Demo Bank Gold pair with the mock labels. No model is called; it costs nothing.

    uv run python -m app.evals.run_change     # writes evals/change/results/latest.json

Scores: caught (each expected change has a passage), wrongly cosmetic (a real change the code
would label cosmetic without asking), false alarms (a passage no expected change explains) and,
for the Demo Bank pair, whether the recorded labels have the right types. tests/test_change_eval.py
holds the gate.
"""

import asyncio
import json
from decimal import Decimal
from pathlib import Path
from typing import Any

from app.changes.classify import ChangeClassifier
from app.changes.diff import Passage, diff, is_cosmetic
from app.extraction.config import get_models
from app.llm.mock import MockAnthropic

ROOT = Path(__file__).resolve().parents[3]
PAIRS = ROOT / "evals" / "change" / "pairs.jsonl"
RESULTS = ROOT / "evals" / "change" / "results" / "latest.json"
TERMS = ROOT / "ai-service" / "tests" / "fixtures" / "terms"

DEMO_EXPECT = [
    {"marker": "everyday spending", "material": False, "type": "cosmetic"},
    {"marker": "Earn 5X Reward Points on dining", "material": True, "type": "earn_rate"},
    {"marker": "insurance or utility", "material": True, "type": "exclusion"},
    {"marker": "₹5,00,000", "material": True, "type": "fee"},
    {"marker": "1800 000 000", "material": False, "type": "cosmetic"},
]


def _texts(p: Passage) -> str:
    return f"{p.old_text or ''}\n{p.new_text or ''}"


def score_case(case: dict[str, Any]) -> dict[str, Any]:
    passages = diff(case["old"], case["new"])
    caught, wrongly_cosmetic, missed = 0, [], []
    explained: set[int] = set()
    for e in case["expect"]:
        hits = [i for i, p in enumerate(passages) if e["marker"] in _texts(p)]
        if not hits:
            missed.append(e["marker"])
            continue
        caught += 1
        explained.update(hits)
        if e["material"] and any(is_cosmetic(passages[i]) for i in hits):
            wrongly_cosmetic.append(e["marker"])
    false_alarms = [p.section for i, p in enumerate(passages) if i not in explained]
    return {
        "id": case["id"],
        "expected": len(case["expect"]),
        "caught": caught,
        "missed": missed,
        "wrongly_cosmetic": wrongly_cosmetic,
        "false_alarms": false_alarms,
        "passages": len(passages),
    }


class _NoCore:
    async def post_llm_call(self, body: dict[str, Any]) -> None:
        return None

    async def llm_total_usd(self, purpose: str) -> Decimal:
        return Decimal("0")


async def demo_bank_labels() -> dict[str, Any]:
    old = (TERMS / "demo-bank-gold-2026.txt").read_text()
    new = (TERMS / "demo-bank-gold-2027.txt").read_text()
    case = score_case({"id": "demo-bank-gold", "old": old, "new": new, "expect": DEMO_EXPECT})
    classifier = ChangeClassifier(
        MockAnthropic("change"), _NoCore(), get_models(), Decimal("0"), free_model="mock"
    )
    labelled, model = await classifier.label(diff(old, new), job_id=0)
    right = 0
    for e in DEMO_EXPECT:
        if any(
            e["marker"] in _texts(lb.passage) and lb.change_type == e["type"] for lb in labelled
        ):
            right += 1
    case.update({"labels_right": right, "labels_expected": len(DEMO_EXPECT), "label_model": model})
    return case


def run() -> dict[str, Any]:
    cases = [json.loads(line) for line in PAIRS.read_text().splitlines() if line.strip()]
    rows = [score_case(c) for c in cases]
    rows.append(asyncio.run(demo_bank_labels()))
    expected = sum(r["expected"] for r in rows)
    return {
        "cases": len(rows),
        "expected_changes": expected,
        "caught": sum(r["caught"] for r in rows),
        "wrongly_cosmetic": sum(len(r["wrongly_cosmetic"]) for r in rows),
        "false_alarms": sum(len(r["false_alarms"]) for r in rows),
        "rows": rows,
    }


def main() -> None:
    result = run()
    RESULTS.parent.mkdir(parents=True, exist_ok=True)
    RESULTS.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n")
    print(
        f"{result['caught']}/{result['expected_changes']} changes caught, "
        f"{result['wrongly_cosmetic']} wrongly cosmetic, {result['false_alarms']} false alarms "
        f"over {result['cases']} cases"
    )


if __name__ == "__main__":
    main()
