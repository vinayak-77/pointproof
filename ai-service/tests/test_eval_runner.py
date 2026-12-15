import json
from datetime import date
from pathlib import Path

import pytest

from app.evals.cards import REPO, card_files, load_card, write_card
from app.evals.check_results import check
from app.evals.run_extraction import budget_problem, results_name, run, worst_case
from app.extraction.config import load_models
from app.extraction.llm import ClaudeExtractor
from tests.llm_fakes import FakeAnthropic, recorded

TEXT = (REPO / "core-api/app/src/test/resources/demo-bank/gold-features.txt").read_text()
MODELS = load_models()


class FakeCore:
    def __init__(self) -> None:
        self.logged: list[dict] = []

    async def post_llm_call(self, body: dict) -> None:
        self.logged.append(body)


def published_draft() -> dict:
    output = recorded()["output"]
    return {
        "card": {"slug": "demo-bank-gold"},
        "version": 3,
        "status": "published",
        "rules": output["rule_set"],
        "sources": [
            {"rule_key": c["rule_key"], "quote": c["quote"], "source_document_id": 11}
            for c in output["citations"]
        ],
        "documents": [
            {
                "id": 11,
                "url": "https://demo-bank.example/cards/gold",
                "kind": "html",
                "normalised_text": TEXT,
            },
            {
                "id": 12,
                "url": "https://demo-bank.example/cards/gold/old",
                "kind": "html",
                "normalised_text": "x",
            },
        ],
    }


def test_export_writes_the_expected_file_and_cited_documents_only(tmp_path: Path):
    path = write_card(tmp_path, published_draft())
    data = json.loads(path.read_text())
    assert data["card"] == "demo-bank-gold"
    assert data["rule_set_version"] == 3
    assert [d["file"] for d in data["documents"]] == ["demo-bank-gold.1.txt"]
    card = load_card(path)
    assert card.documents[0].text == TEXT
    assert card_files(tmp_path, "all") == [path]
    assert card_files(tmp_path, "other-card") == []


@pytest.mark.anyio
async def test_a_run_scores_logs_and_prices_every_card(tmp_path: Path):
    card = load_card(write_card(tmp_path, published_draft()))
    core = FakeCore()
    extractor = ClaudeExtractor(FakeAnthropic(), MODELS.extract)
    report = await run([card], core, extractor, MODELS)
    assert report["overall"]["f1"] == 1.0  # the recorded answer is the published one
    assert report["overall"]["quote_match_rate"] == 1.0
    assert report["cost_usd"] == "0.15"  # 35K in + 8K out on Sonnet
    assert [c["purpose"] for c in core.logged] == ["extract"]
    assert core.logged[0]["job_id"] is None


@pytest.mark.anyio
async def test_a_refused_answer_scores_zero_and_is_still_charged(tmp_path: Path):
    card = load_card(write_card(tmp_path, published_draft()))
    core = FakeCore()
    refused = recorded(stop_reason="refusal")
    refused.pop("output")
    report = await run(
        [card], core, ClaudeExtractor(FakeAnthropic(refused), MODELS.extract), MODELS
    )
    assert report["overall"]["recall"] == 0.0
    assert report["cards"]["demo-bank-gold"]["problem"].startswith("model refused")
    assert len(core.logged) == 1


def test_the_budget_stop_counts_the_whole_run(tmp_path: Path):
    card = load_card(write_card(tmp_path, published_draft()))
    worst = worst_case([card, card], MODELS)
    assert worst == 2 * worst_case([card], MODELS)
    assert budget_problem(4_900_000, worst, 5_000_000) is not None
    assert budget_problem(0, worst, 5_000_000) is None


def _result(dir: Path, name: str, f1: float) -> None:
    (dir / name).write_text(json.dumps({"overall": {"f1": f1}}))


def test_ci_check_passes_without_cards(tmp_path: Path):
    ok, message = check(tmp_path, tmp_path, "m", "p.v1")
    assert ok and "no eval cards" in message


def test_ci_check_needs_a_result_for_the_current_prompt(tmp_path: Path):
    write_card(tmp_path, published_draft())
    _result(tmp_path, "2026-12-20-m-p.v1.json", 0.9)
    ok, message = check(tmp_path, tmp_path, "m", "p.v2")
    assert not ok and "p.v2" in message


def test_ci_check_fails_on_a_drop_of_more_than_two_points(tmp_path: Path):
    write_card(tmp_path, published_draft())
    _result(tmp_path, "2026-12-20-m-p.v1.json", 0.90)
    _result(tmp_path, "2026-12-27-m-p.v2.json", 0.87)
    assert not check(tmp_path, tmp_path, "m", "p.v2")[0]
    _result(tmp_path, "2026-12-27-m-p.v2.json", 0.89)
    assert check(tmp_path, tmp_path, "m", "p.v2")[0]


def test_results_are_named_by_date_model_and_prompt():
    assert results_name(date(2026, 12, 20), "claude-sonnet-5-5") == (
        "2026-12-20-claude-sonnet-5-5-extract_rules.v1.json"
    )
