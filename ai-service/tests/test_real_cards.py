"""The two real cards: the prepared rules, the setup that registers them, and PDF columns.

No bank text is committed, only its hash and the short quotes behind each rule.
"""

import json
from pathlib import Path
from typing import Any

import httpx2
import pytest

from app.errors import PermanentError
from app.extraction import prepared
from app.extraction.prompt import DocumentText
from app.extraction.result import ExtractionResult
from app.local.setup import CARDS, Admin, register, wait_for_drafts
from app.normalise.columns import gutter, page_text
from app.normalise.pages import pages_in, with_pages

SLUGS = sorted(p.stem for p in prepared.FOLDER.glob("*.json"))


def test_every_prepared_card_is_one_the_setup_registers() -> None:
    assert sorted(c["slug"] for c in CARDS) == SLUGS


@pytest.mark.parametrize("slug", SLUGS)
def test_every_prepared_rule_has_a_quote(slug: str) -> None:
    raw = json.loads((prepared.FOLDER / f"{slug}.json").read_text())
    result = ExtractionResult.model_validate(raw["extraction"])
    assert result.rule_set.card.root == slug
    assert set(result.rule_keys()) == {c.rule_key for c in result.citations}


def doc(text: str) -> DocumentText:
    return DocumentText(url="https://bank.example/x", sha256="a" * 64, kind="html", text=text)


def test_prepared_rules_are_used_only_for_the_very_same_text(tmp_path: Path) -> None:
    raw = json.loads((prepared.FOLDER / f"{SLUGS[0]}.json").read_text())
    raw["text_sha256"] = prepared.text_hashes([doc("one"), doc("two")])
    (tmp_path / "card.json").write_text(json.dumps(raw))
    found = prepared.find("card", [doc("two"), doc("one")], tmp_path)
    assert found and found.read_by.startswith("claude")
    assert prepared.find("card", [doc("two"), doc("one, changed")], tmp_path) is None
    assert prepared.find("card", [doc("one")], tmp_path) is None
    assert prepared.find("../card", [doc("two"), doc("one")], tmp_path) is None


class FakeCore:
    def __init__(self) -> None:
        self.cards: list[dict[str, Any]] = []
        self.examples: list[dict[str, Any]] = []
        self.paths: list[str] = []

    def __call__(self, request: httpx2.Request) -> httpx2.Response:
        path = request.url.path
        self.paths.append(f"{request.method} {path}")
        if request.method == "GET":
            return httpx2.Response(200, json=self.cards)
        body = json.loads(request.content)
        if path == "/admin/cards":
            card = {"id": len(self.cards) + 1, "slug": body["slug"], "name": body["name"]}
            self.cards.append({"card": card, "open_draft_id": 1})
        else:
            self.examples.append(body)
        return httpx2.Response(201, json={})


def test_setup_registers_once_and_never_approves_or_publishes() -> None:
    core = FakeCore()
    admin = Admin("http://core", "t", httpx2.MockTransport(core))
    assert register(admin) == ["hdfc-regalia-gold", "hsbc-live-plus"]
    wait_for_drafts(admin, ["hsbc-live-plus"], seconds=1)
    assert register(admin) == []
    assert len(core.examples) == sum(len(c["examples"]) for c in CARDS)
    assert not [p for p in core.paths if "approve" in p or "publish" in p]


def test_pages_come_from_the_url() -> None:
    assert pages_in("https://b.example/g.pdf") is None
    assert pages_in("https://b.example/g.pdf#terms") is None
    assert pages_in("https://b.example/g.pdf#page=2,22-24") == [2, 22, 23, 24]
    for bad in ("#page=", "#page=0", "#page=5-2", "#page=1-999", "#page=2;3"):
        with pytest.raises(PermanentError):
            pages_in(f"https://b.example/g.pdf{bad}")
    asked = "https://old.example/g.pdf#page=2"
    assert with_pages("https://new.example/g.pdf", asked) == "https://new.example/g.pdf#page=2"
    assert with_pages("https://new.example/g.pdf", "https://old.example/g.pdf") == (
        "https://new.example/g.pdf"
    )


class FakePage:
    """Words as (x0, x1, text), one list per line, like a pdfplumber page."""

    width, height = 600, 800

    def __init__(self, lines: list[list[tuple[float, float, str]]]) -> None:
        self.lines = lines

    def extract_words(self) -> list[dict[str, Any]]:
        return [{"x0": a, "x1": b, "text": t} for line in self.lines for a, b, t in line]

    def extract_text(self) -> str:
        return "\n".join(" ".join(t for _, _, t in line) for line in self.lines if line)

    def crop(self, box: tuple[float, float, float, float], strict: bool = True) -> "FakePage":
        x0, _, x1, _ = box
        return FakePage([[w for w in line if w[0] >= x0 and w[1] <= x1] for line in self.lines])


def words(start: float, n: int, name: str, width: float = 48) -> list[tuple[float, float, str]]:
    # Lines start a little apart, so the gaps between words do not line up, as in real prose.
    return [(start + i * 50, start + i * 50 + width, f"{name}{i}") for i in range(n)]


def test_two_columns_are_read_one_after_the_other() -> None:
    lines = [
        words(20 + row % 5 * 4, 5, f"L{row}-") + words(320 + row % 5 * 4, 5, f"R{row}-")
        for row in range(12)
    ]
    text = page_text(FakePage(lines))
    assert text.index("L11-4") < text.index("R0-0")


def test_a_table_and_a_single_column_keep_their_rows() -> None:
    table = [
        [(x, x + 60, f"c{row}{x}") for x in (40, 140, 240, 340, 440, 540)] for row in range(20)
    ]
    assert gutter(FakePage(table)) is None
    one = [words(20 + row % 25 * 2, 11, f"w{row}-", 49.9) for row in range(12)]
    assert gutter(FakePage(one)) is None
