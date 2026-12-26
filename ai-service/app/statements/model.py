"""What a statement parser returns: transactions in the shape core-api's /parsed endpoint takes."""

from dataclasses import dataclass, field
from datetime import date
from decimal import Decimal
from typing import Any


@dataclass(frozen=True)
class Txn:
    line: int  # 1-based position in the statement, unique per statement
    date: date
    description: str  # masked before it leaves the parser
    amount: Decimal  # rupees, above 0, two decimals at most
    kind: str  # "debit" (a purchase) or "credit" (a payment or refund)
    international: bool = False


@dataclass(frozen=True)
class ParsedStatement:
    layout: str  # which parser read it, e.g. "demo-bank" or "llm"
    needs_check: bool  # True when a person should look over the rows (LLM-read statements)
    period_start: date | None
    period_end: date | None
    transactions: list[Txn] = field(default_factory=list)

    def body(self) -> dict[str, Any]:
        return {
            "layout": self.layout,
            "needs_check": self.needs_check,
            "period_start": _iso(self.period_start),
            "period_end": _iso(self.period_end),
            "transactions": [
                {
                    "line": t.line,
                    "date": t.date.isoformat(),
                    "description": t.description,
                    "amount": str(t.amount),
                    "kind": t.kind,
                    "international": t.international,
                }
                for t in self.transactions
            ],
        }


def _iso(d: date | None) -> str | None:
    return d.isoformat() if d else None
