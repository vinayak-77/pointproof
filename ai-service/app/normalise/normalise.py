"""Bank terms (HTML or PDF) to plain, deterministic text (F2-S3).

The text produced here is what the model reads, what quotes are checked against (Task 8) and
what the reviewer sees (Task 11), so the same bytes must always give the same text.
"""

import io
import re
import unicodedata

import pdfplumber
import trafilatura

from app.errors import PermanentError
from app.normalise.columns import page_text

_HEADING = re.compile(r"^#{1,6}\s+(.*)$")
_SPACES = re.compile(r"[ \t\f\v]+")
_BLANKS = re.compile(r"\n{3,}")
# Characters that look like spaces or are invisible: NBSP, narrow NBSP, thin space, zero-width.
_ODD_SPACES = {" ": " ", " ": " ", " ": " ", " ": " ", "​": "", "﻿": ""}


def normalise(raw: bytes, kind: str, pages: list[int] | None = None) -> str:
    """pages limits a PDF to those pages (from the source URL, see pages.py)."""
    if kind == "pdf":
        text = _pdf_text(raw, pages)
    elif kind == "html":
        text = _html_text(raw)
    else:
        raise PermanentError(f"cannot normalise kind {kind!r}")
    return _clean(text)


def _html_text(raw: bytes) -> str:
    markdown = trafilatura.extract(
        raw.decode("utf-8", errors="replace"),
        output_format="markdown",
        include_tables=True,
        include_comments=False,
        include_images=False,
        include_links=False,
        favor_recall=True,
        deduplicate=False,
    )
    if not markdown:
        raise PermanentError("no main text found in the HTML page")
    lines = []
    for line in markdown.splitlines():
        heading = _HEADING.match(line.strip())
        # Every heading level becomes "## " so the model and the reviewer see one marker.
        lines.append(f"## {heading.group(1).strip()}" if heading else line)
    # Bold markers would sit inside sentences and break word-for-word quotes.
    return "\n".join(lines).replace("**", "")


def _pdf_text(raw: bytes, wanted: list[int] | None) -> str:
    try:
        with pdfplumber.open(io.BytesIO(raw)) as pdf:
            pages = [
                f"[page {n}]\n{page_text(page)}"
                for n, page in enumerate(pdf.pages, 1)
                if wanted is None or n in wanted
            ]
    except Exception as e:  # pdfminer raises many types for broken files
        raise PermanentError(f"unreadable PDF: {type(e).__name__}") from e
    if not any(p.split("\n", 1)[1].strip() for p in pages):
        raise PermanentError("PDF has no text layer (scanned?)")
    return "\n\n".join(pages)


def _clean(text: str) -> str:
    text = unicodedata.normalize("NFC", text)
    for odd, plain in _ODD_SPACES.items():
        text = text.replace(odd, plain)
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    lines = [_SPACES.sub(" ", line).strip() for line in text.split("\n")]
    text = "\n".join(lines)
    return _BLANKS.sub("\n\n", text).strip() + "\n"
