"""Finds what changed between two versions of a card's normalised terms (F9-S2).

The normalised text (app/normalise) is Markdown: "## " headings, paragraphs separated by blank
lines, lists, and tables with one row per line. Both versions are split into sections by heading,
and sections are matched by heading text. Inside a matched section, the blocks (paragraphs, and
each list item and table row on its own) are compared with difflib; every run of changed blocks
becomes one passage with the old and the new text. A section that appears or disappears is one
passage.

This step is plain code, so it costs nothing and is the same every time. The model only labels
the passages afterwards (classify.py); it never decides what changed.
"""

import difflib
import re
from dataclasses import dataclass

MAX_PASSAGES = 200
MAX_TEXT = 4000
_HEADING = re.compile(r"^#{1,6}\s+(.*)$")
_SPACE = re.compile(r"\s+")
# A numbered clause or a bullet: bank PDFs list their terms this way with no blank lines between.
_ITEM = re.compile(r"^(?:[-*•▪]|\d{1,2}[.)])\s")
_ITEM_NUMBER = re.compile(r"^\d{1,2}[.)]\s+")
_PAGE = re.compile(r"^\[page \d+\]$")
_TABLE_RULE = re.compile(r"^\|?\s*:?-{2,}")


@dataclass(frozen=True)
class Passage:
    section: str
    old_text: str | None
    new_text: str | None


@dataclass(frozen=True)
class _Section:
    heading: str
    blocks: list[str]


def sections(text: str) -> list[_Section]:
    """Splits the text into sections. Text before the first heading is the section ""."""
    out: list[_Section] = []
    heading = ""
    blocks: list[str] = []
    paragraph: list[str] = []

    def end_paragraph() -> None:
        if paragraph:
            blocks.append(" ".join(paragraph))
            paragraph.clear()

    for raw in text.splitlines():
        line = raw.strip()
        match = _HEADING.match(line)
        if match:
            end_paragraph()
            if heading or blocks:
                out.append(_Section(heading, list(blocks)))
            heading, blocks = match.group(1).strip(), []
        elif not line or _PAGE.match(line):
            end_paragraph()
        elif line.startswith("|"):
            end_paragraph()
            if not _TABLE_RULE.match(line):
                blocks.append(line)  # one table row is one block, so one changed fee is one passage
        else:
            if _ITEM.match(line):
                end_paragraph()
            paragraph.append(line)
    end_paragraph()
    if heading or blocks:
        out.append(_Section(heading, blocks))
    return out


def _key(text: str) -> str:
    """How blocks are compared. The clause number is left out: one new clause renumbers the rest."""
    return _SPACE.sub(" ", _ITEM_NUMBER.sub("", text.strip())).casefold()


def _join(blocks: list[str]) -> str | None:
    text = "\n".join(blocks).strip()
    return text[:MAX_TEXT] if text else None


def diff(old: str, new: str) -> list[Passage]:
    """The changed passages, in the order they appear in the new text (removed sections last)."""
    before = {_key(s.heading): s for s in sections(old)}
    after = sections(new)
    seen: set[str] = set()
    out: list[Passage] = []
    for section in after:
        key = _key(section.heading)
        seen.add(key)
        previous = before.get(key)
        if previous is None:
            out.append(Passage(section.heading, None, _join(section.blocks)))
            continue
        a = [_key(b) for b in previous.blocks]
        b = [_key(x) for x in section.blocks]
        matcher = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
        for tag, i1, i2, j1, j2 in matcher.get_opcodes():
            if tag == "equal":
                continue
            if tag == "replace" and i2 - i1 == j2 - j1:
                # As many blocks out as in: each old paragraph was reworded into the new one.
                for k in range(i2 - i1):
                    out.append(
                        Passage(
                            section.heading,
                            _join(previous.blocks[i1 + k : i1 + k + 1]),
                            _join(section.blocks[j1 + k : j1 + k + 1]),
                        )
                    )
                continue
            out.append(
                Passage(
                    section.heading,
                    _join(previous.blocks[i1:i2]),
                    _join(section.blocks[j1:j2]),
                )
            )
    for key, section in before.items():
        if key not in seen:
            out.append(Passage(section.heading, _join(section.blocks), None))
    return [p for p in out if p.old_text or p.new_text][:MAX_PASSAGES]


_NUMBER = re.compile(r"\d[\d,]*(?:\.\d+)?")
_WORDS = re.compile(r"[^\w]+|\d+")


def is_cosmetic(passage: Passage) -> bool:
    """True when only spacing, punctuation or letter case changed, so no model call is needed.
    Numbers must match exactly as written: "2,500" and "25.00" are a real change."""
    if passage.old_text is None or passage.new_text is None:
        return False
    old, new = passage.old_text, passage.new_text
    if _NUMBER.findall(old) != _NUMBER.findall(new):
        return False
    return _WORDS.sub("", old).casefold() == _WORDS.sub("", new).casefold()
