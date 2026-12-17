"""CI check for changes to the extraction (no model call, no spend).

    uv run python -m app.evals.check_results

The eval runs on a laptop, where the spend ledger is (run_extraction.py), and its result file is
committed. This check fails when the current model and prompt version have no committed result
while eval cards exist, or when that result's field F1 is more than 2 points below the previous
result's."""

import argparse
import json
import sys
from pathlib import Path

from app.evals.cards import CARDS_DIR, RESULTS_DIR
from app.extraction.config import get_models
from app.extraction.prompt import PROMPT_VERSION

MAX_F1_DROP = 0.02


def check(results_dir: Path, cards_dir: Path, model: str, prompt_version: str) -> tuple[bool, str]:
    if not list(cards_dir.glob("*.expected.json")):
        return True, "no eval cards yet: nothing to check"
    results = sorted(results_dir.glob("*.json"))
    current = [r for r in results if r.name.endswith(f"-{model}-{prompt_version}.json")]
    if not current:
        return False, (
            f"no eval result for {model} with prompt {prompt_version}: run "
            "`uv run python -m app.evals.run_extraction --cards all --spend` and commit the file"
        )
    latest = current[-1]
    f1 = json.loads(latest.read_text())["overall"]["f1"]
    earlier = results[: results.index(latest)]
    if not earlier:
        return True, f"{latest.name}: F1 {f1:.3f} (first result)"
    previous = earlier[-1]
    before = json.loads(previous.read_text())["overall"]["f1"]
    if f1 < before - MAX_F1_DROP:
        return False, f"F1 fell from {before:.3f} ({previous.name}) to {f1:.3f} ({latest.name})"
    return True, f"{latest.name}: F1 {f1:.3f}, previous {before:.3f}"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--results-dir", default=str(RESULTS_DIR))
    parser.add_argument("--cards-dir", default=str(CARDS_DIR))
    args = parser.parse_args(argv)
    models = get_models()
    ok, message = check(
        Path(args.results_dir), Path(args.cards_dir), models.extract.model, PROMPT_VERSION
    )
    print(message)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
