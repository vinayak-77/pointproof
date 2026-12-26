"""Which pages of a PDF a card's rules come from, written in its source URL.

A bank's service guide can be 90 pages for one card, far more than the rules need and more than a
model reads well. The person who registers the card names the pages in the URL fragment:
https://bank/guide.pdf#page=2,22-24. Browsers open the PDF at the first one, and the fragment is
never sent to the bank. The page numbers count from the start of the file.
"""

import re
from urllib.parse import urldefrag

from app.errors import PermanentError

_PAGES = re.compile(r"page=(\d+(?:-\d+)?(?:,\d+(?:-\d+)?)*)")


def pages_in(url: str) -> list[int] | None:
    """The pages named in the URL, or None for the whole document."""
    fragment = urldefrag(url).fragment
    if not fragment.startswith("page="):
        return None
    match = _PAGES.fullmatch(fragment)
    if not match:
        raise PermanentError(f"unreadable page list in {url}")
    out: set[int] = set()
    for part in match.group(1).split(","):
        first, _, last = part.partition("-")
        low, high = int(first), int(last or first)
        if low < 1 or high < low or high - low > 200:
            raise PermanentError(f"unreadable page list in {url}")
        out.update(range(low, high + 1))
    return sorted(out)


def with_pages(final_url: str, asked_url: str) -> str:
    """The URL after redirects, keeping the page list of the one that was registered."""
    if pages_in(asked_url) is None:
        return final_url
    return f"{urldefrag(final_url).url}#{urldefrag(asked_url).fragment}"
