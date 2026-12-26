"""Text of a PDF page, reading two columns of prose one after the other.

pdfplumber reads straight across the page, so on a two-column page each line mixes two unrelated
sentences and no quote can be found word for word. A page of two columns has one clear empty strip
down its middle: the left side is read first and then the right. A table has several such strips
(one per table column) and must keep its rows, so it is read straight across.
"""

from typing import Any

MIDDLE = (0.30, 0.70)
MIN_WORDS = 80
# A stray heading may cross the strip, so it counts as empty up to 1 word in 200.
MAX_CROSSING = 0.005
# Each side holds at least this share of the words; otherwise the strip is just a margin.
MIN_SIDE = 0.25
STEP = 2.0


def gutter(page: Any) -> float | None:
    """The x position between two columns of prose, or None when the page reads straight across."""
    words = page.extract_words()
    if len(words) < MIN_WORDS:
        return None
    strips: list[list[float]] = []  # runs of neighbouring empty positions
    x = page.width * MIDDLE[0]
    previous_empty = False
    while x <= page.width * MIDDLE[1]:
        empty = sum(1 for w in words if w["x0"] < x < w["x1"]) <= MAX_CROSSING * len(words)
        if empty and previous_empty:
            strips[-1].append(x)
        elif empty:
            strips.append([x])
        previous_empty = empty
        x += STEP
    strips.sort(key=len, reverse=True)
    if not strips or (len(strips) > 1 and len(strips[1]) * 2 > len(strips[0])):
        return None
    middle = (strips[0][0] + strips[0][-1]) / 2
    left = sum(1 for w in words if w["x1"] <= middle)
    right = sum(1 for w in words if w["x0"] >= middle)
    return middle if min(left, right) >= MIN_SIDE * len(words) else None


def page_text(page: Any) -> str:
    x = gutter(page)
    if x is None:
        return page.extract_text() or ""
    sides = ((0, 0, x, page.height), (x, 0, page.width, page.height))
    return "\n".join(page.crop(box, strict=False).extract_text() or "" for box in sides)
