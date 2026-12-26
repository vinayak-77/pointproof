"""The F9 change detection gate: every change caught, none hidden as cosmetic, no false alarms."""

from app.evals.run_change import run


def test_change_detection_gate() -> None:
    result = run()
    assert result["caught"] == result["expected_changes"]
    assert result["wrongly_cosmetic"] == 0
    assert result["false_alarms"] == 0
    demo = result["rows"][-1]
    assert demo["labels_right"] == demo["labels_expected"] == 5
