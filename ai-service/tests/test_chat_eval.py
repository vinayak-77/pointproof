"""The F6 grounding gate: every bad reply in evals/chat/grounding.jsonl is caught, no good reply
is refused. And the question runner scores answers the way the README says."""

import pytest

from app.evals import run_chat
from app.evals.run_chat import run_grounding, score_answer


def test_grounding_gate() -> None:
    result = run_grounding()
    assert result["bad_caught"] == result["bad_replies"] >= 14
    assert result["false_alarms"] == 0


def test_question_scoring() -> None:
    q = {
        "id": "q1",
        "expect_card": "demo-bank-gold",
        "expect_figure": "80.00",
        "expect_citation": "demo-bank-gold/dining-10x",
    }
    good = {
        "text": "Use Demo Bank Gold: ₹80.00 [1].",
        "citations": [{"key": "demo-bank-gold/dining-10x"}],
        "outcome": "grounded",
    }
    assert score_answer(q, good) == {
        "id": "q1",
        "outcome": "grounded",
        "card": True,
        "figure": True,
        "citation": True,
        "grounded": True,
    }
    bad = {"text": "Use Demo Cashback.", "citations": [], "outcome": "template"}
    scored = score_answer(q, bad)
    assert not (scored["card"] or scored["figure"] or scored["citation"] or scored["grounded"])


@pytest.mark.anyio
async def test_live_questions_need_spend(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.settings import Settings

    monkeypatch.setattr(
        "app.settings.get_settings", lambda: Settings(llm_mode="live", anthropic_api_key="k")
    )
    with pytest.raises(SystemExit, match="--spend"):
        await run_chat.run_questions(1, spend=False)
