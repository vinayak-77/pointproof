"""Removes personal data from statement text before it leaves the parser (F7-S3).

Card numbers (full or partly hidden), the card holder's name, phone numbers, emails, UPI ids and
address lines are replaced with tokens. The parser passes the name and address it read from the
statement header; the patterns catch the rest wherever they appear, including inside transaction
descriptions.
"""

import re

CARD = "[CARD]"
NAME = "[NAME]"
PHONE = "[PHONE]"
EMAIL = "[EMAIL]"
UPI = "[UPI]"
ADDRESS = "[ADDRESS]"

_EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
_UPI = re.compile(r"\b[A-Za-z0-9._-]{2,}@[A-Za-z]{2,}\b")
# 12 to 19 card characters: digits, or X/* for hidden ones, in groups of 4 or run together.
_CARD = re.compile(
    r"(?<![\w])(?:[0-9Xx*]{4}[ -]?){2,3}[0-9Xx*]{1,4}(?:[ -]?[0-9Xx*]{1,3})?(?![\w])"
)
_PHONE = re.compile(r"(?<!\d)(?:\+?91[ -]?)?[6-9](?:[ -]?\d){9}(?!\d)")
_PIN = re.compile(r"\b[1-9]\d{5}\b")


def mask(text: str, names: list[str] | None = None, address_lines: list[str] | None = None) -> str:
    out = text
    for line in sorted(
        {a.strip() for a in address_lines or [] if a.strip()}, key=len, reverse=True
    ):
        out = re.sub(re.escape(line), ADDRESS, out, flags=re.IGNORECASE)
    out = _EMAIL.sub(EMAIL, out)
    out = _UPI.sub(UPI, out)
    out = _CARD.sub(lambda m: CARD if _looks_like_card(m.group(0)) else m.group(0), out)
    out = _PHONE.sub(PHONE, out)
    for name in sorted(
        {n.strip() for n in names or [] if len(n.strip()) >= 3}, key=len, reverse=True
    ):
        out = re.sub(re.escape(name), NAME, out, flags=re.IGNORECASE)
        for part in name.split():
            if len(part) >= 3:
                out = re.sub(rf"\b{re.escape(part)}\b", NAME, out, flags=re.IGNORECASE)
    return out


def mask_address_line(line: str) -> str:
    """A header line that holds a PIN code is an address line: it is dropped whole."""
    return ADDRESS if _PIN.search(line) else line


def _looks_like_card(s: str) -> bool:
    chars = re.sub(r"[ -]", "", s)
    hidden = sum(c in "Xx*" for c in chars)
    digits = sum(c.isdigit() for c in chars)
    # A full number (12 or more digits) or a hidden one with its last digits (XXXX XXXX XXXX 1234).
    return 12 <= len(chars) <= 19 and (digits >= 12 or hidden >= 4)
