import re
from pathlib import Path

import pytest
from fpdf import FPDF

from app.errors import PermanentError
from app.normalise.normalise import normalise

FIXTURES = Path(__file__).parent / "fixtures" / "demo-bank"
NEXT = {"new_x": "LMARGIN", "new_y": "NEXT"}
CAP = "Bonus Reward Points on dining are capped at 2,500 per statement cycle."


def gold_html() -> bytes:
    return (FIXTURES / "gold-features.html").read_bytes()


def two_page_pdf() -> bytes:
    pdf = FPDF()
    pdf.set_font("Helvetica", size=11)
    pdf.add_page()
    pdf.multi_cell(0, 6, "Demo Bank Gold Most Important Terms and Conditions", **NEXT)
    pdf.multi_cell(0, 6, "Earn 4 Reward Points per Rs. 150 spent on retail purchases.", **NEXT)
    pdf.add_page()
    # Narrow cell: the cap sentence wraps over two lines, as it would in a real MITC.
    pdf.multi_cell(60, 6, CAP, **NEXT)
    return bytes(pdf.output())


def squash(text: str) -> str:
    return re.sub(r"\s+", " ", text)


def test_html_keeps_headings_and_sentences_and_drops_navigation() -> None:
    text = normalise(gold_html(), "html")
    assert "## Rewards" in text.splitlines()
    assert "Earn 4 Reward Points per ₹150 spent on all retail purchases." in text.splitlines()
    assert "Net banking login" not in text
    assert "All rights reserved" not in text
    assert "₹2,500" in text  # table kept


def test_html_bold_inside_a_sentence_does_not_break_it() -> None:
    raw = gold_html().replace(b"Earn 4 Reward", b"Earn <b>4</b> Reward")
    assert "Earn 4 Reward Points per ₹150 spent" in normalise(raw, "html")


def test_pdf_pages_are_marked_in_order_and_cap_is_on_page_two() -> None:
    text = normalise(two_page_pdf(), "pdf")
    first, second = text.index("[page 1]"), text.index("[page 2]")
    assert first < second
    assert squash(CAP) in squash(text[second:])
    assert CAP not in text  # wrapped over lines: only a whitespace-insensitive search finds it


def test_normalising_twice_gives_identical_text() -> None:
    assert normalise(gold_html(), "html") == normalise(gold_html(), "html")
    pdf = two_page_pdf()
    assert normalise(pdf, "pdf") == normalise(pdf, "pdf")


def test_whitespace_is_tidied() -> None:
    raw = b"<html><body><article><h3>Fees</h3><p>Annual\xc2\xa0fee   is  \xe2\x82\xb9500.</p>" + (
        b"<p>Waived on spends of \xe2\x82\xb950,000 in a year, as stated in the schedule.</p>"
        b"</article></body></html>"
    )
    text = normalise(raw, "html")
    assert "## Fees" in text
    assert "Annual fee is ₹500." in text
    assert "\n\n\n" not in text


def test_broken_pdf_is_permanent() -> None:
    with pytest.raises(PermanentError):
        normalise(b"%PDF-1.7 not really", "pdf")
