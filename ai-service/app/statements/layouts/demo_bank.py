"""The fictional Demo Bank's statement layout (the only one until real, redacted samples exist).

    DEMO BANK
    Credit Card Statement
    Name: <card holder>
    Address: <first line>
    <more address lines>
    Card number: XXXX XXXX XXXX 4321
    Statement period: 01 Nov 2026 to 30 Nov 2026
    Date Description Amount (Rs)
    03 Nov 2026 SWIGGY BENGALURU 450.00
    10 Nov 2026 PAYMENT RECEIVED THANK YOU 5,000.00 Cr

"Cr" marks a credit (payment or refund). FOREX or a foreign currency code marks an international
purchase. Rows can continue on later pages; every other line is ignored.
"""

import re
from datetime import date, datetime
from decimal import Decimal

from app.statements.masking import mask
from app.statements.model import ParsedStatement, Txn

LAYOUT = "demo-bank"

_DATE = r"\d{2} [A-Z][a-z]{2} \d{4}"
_ROW = re.compile(rf"^({_DATE}) (.+?) ((?:\d{{1,3}}(?:,\d{{2,3}})*|\d+)\.\d{{2}})( Cr)?$")
_PERIOD = re.compile(rf"Statement period: ({_DATE}) to ({_DATE})")
_FOREIGN = re.compile(r"\b(FOREX|USD|EUR|GBP|AED|SGD|THB|JPY)\b")


def matches(pages: list[str]) -> bool:
    lines = [ln.strip() for ln in pages[0].splitlines() if ln.strip()] if pages else []
    return len(lines) >= 2 and lines[0] == "DEMO BANK" and lines[1] == "Credit Card Statement"


def parse(pages: list[str]) -> ParsedStatement | None:
    if not matches(pages):
        return None
    lines = [ln.strip() for page in pages for ln in page.splitlines() if ln.strip()]
    names, address = _holder(lines)
    period = next((m for m in map(_PERIOD.search, lines) if m), None)
    txns: list[Txn] = []
    for ln in lines:
        row = _ROW.match(ln)
        if not row:
            continue
        when, description, amount, credit = row.groups()
        txns.append(
            Txn(
                line=len(txns) + 1,
                date=_date(when),
                description=mask(description, names, address),
                amount=Decimal(amount.replace(",", "")),
                kind="credit" if credit else "debit",
                international=bool(_FOREIGN.search(description)),
            )
        )
    return ParsedStatement(
        layout=LAYOUT,
        needs_check=False,
        period_start=_date(period.group(1)) if period else None,
        period_end=_date(period.group(2)) if period else None,
        transactions=txns,
    )


def _holder(lines: list[str]) -> tuple[list[str], list[str]]:
    """The card holder's name and address lines, read from the header so they can be masked."""
    names: list[str] = []
    address: list[str] = []
    in_address = False
    for ln in lines:
        if ln.startswith("Name:"):
            names.append(ln.removeprefix("Name:").strip())
        elif ln.startswith("Address:"):
            address.append(ln.removeprefix("Address:").strip())
            in_address = True
        elif in_address and not ln.startswith(("Card number:", "Statement period:")):
            address.append(ln)
        else:
            in_address = False
        if ln.startswith("Statement period:"):
            break
    return names, address


def _date(text: str) -> date:
    return datetime.strptime(text, "%d %b %Y").date()
