"""Reading and writing the eval's card files under evals/extraction/cards/.

<slug>.expected.json holds the hand-checked, published rules of one real card, the quote per rule
key, and the names of the document snapshots next to it (<slug>.<n>.txt): the exact normalised text
the reviewer checked, so every eval run reads the same input."""

import hashlib
import json
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from app.extraction.prompt import DocumentText

REPO = Path(__file__).resolve().parents[3]
CARDS_DIR = REPO / "evals" / "extraction" / "cards"
RESULTS_DIR = REPO / "evals" / "extraction" / "results"


@dataclass(frozen=True)
class ExpectedCard:
    slug: str
    rule_set: dict[str, Any]
    citations: list[dict[str, Any]]
    documents: list[DocumentText]


def load_card(path: Path) -> ExpectedCard:
    data = json.loads(path.read_text())
    documents = []
    for d in data["documents"]:
        text = (path.parent / d["file"]).read_text()
        documents.append(
            DocumentText(
                url=d["url"],
                sha256=hashlib.sha256(text.encode()).hexdigest(),
                kind=d["kind"],
                text=text,
            )
        )
    return ExpectedCard(data["card"], data["rule_set"], data.get("citations", []), documents)


def card_files(cards_dir: Path, which: str) -> list[Path]:
    files = sorted(cards_dir.glob("*.expected.json"))
    if which != "all":
        files = [f for f in files if f.name == f"{which}.expected.json"]
    return files


def write_card(cards_dir: Path, draft: dict[str, Any]) -> Path:
    """Writes the expected file and document snapshots from core-api's view of a published
    rule set."""
    slug = draft["card"]["slug"]
    cards_dir.mkdir(parents=True, exist_ok=True)
    cited = {s["source_document_id"] for s in draft["sources"] if s.get("source_document_id")}
    documents = []
    for n, doc in enumerate(d for d in draft["documents"] if d["id"] in cited or not cited):
        name = f"{slug}.{n + 1}.txt"
        (cards_dir / name).write_text(doc["normalised_text"] or "")
        documents.append({"url": doc["url"], "kind": doc["kind"], "file": name})
    expected = {
        "card": slug,
        "rule_set_version": draft["version"],
        "rule_set": draft["rules"],
        "citations": [{"rule_key": s["rule_key"], "quote": s["quote"]} for s in draft["sources"]],
        "documents": documents,
    }
    path = cards_dir / f"{slug}.expected.json"
    path.write_text(json.dumps(expected, indent=2, ensure_ascii=False) + "\n")
    return path
