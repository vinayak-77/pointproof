"""Rules a stronger model has already read once, from exactly the documents just fetched.

CLAUDE.md: a cheap model for daily work, a stronger one only for one-off rule extraction. The model
that runs free on a laptop misreads card terms (docs/challenges/REAL-local-model.md, C1), so the
cards in prepared/ were read once by a stronger model from the bank's own pages, and the answer is
kept here with the hash of every text it read. It is used only while the bank's documents say
word for word the same. As soon as one word changes, the configured model reads the new terms.

A prepared answer gets no trust: core-api checks its schema and quotes like any other draft, and a
person approves each rule. The draft shows who read it.
"""

import hashlib
import json
from dataclasses import dataclass
from pathlib import Path

from app.extraction.prompt import DocumentText
from app.extraction.result import ExtractionResult

FOLDER = Path(__file__).resolve().parents[2] / "prepared"


@dataclass(frozen=True)
class Prepared:
    read_by: str
    result: ExtractionResult


def text_hashes(documents: list[DocumentText]) -> list[str]:
    return sorted(hashlib.sha256(d.text.encode()).hexdigest() for d in documents)


def find(card_slug: str, documents: list[DocumentText], root: Path = FOLDER) -> Prepared | None:
    # Compared with file names, never joined into a path: the slug comes from a job.
    file = {p.stem: p for p in root.glob("*.json")}.get(card_slug)
    if file is None:
        return None
    raw = json.loads(file.read_text())
    if raw["text_sha256"] != text_hashes(documents):
        return None
    return Prepared(raw["read_by"], ExtractionResult.model_validate(raw["extraction"]))
