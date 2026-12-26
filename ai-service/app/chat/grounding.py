"""The grounding check (F6-S2): the model may only state numbers that this turn's tools returned,
and may only cite sources that this turn's tools returned.

- Sources: the model writes a marker such as [ref:demo-bank-gold/dining-10x]. Code looks the key
  up in the sources of this turn's tool results and swaps the marker for a number, [1], [2]...
  The app draws each citation from the stored quote, link and date, so the model never writes a
  link. A marker with an unknown key fails the check.
- Numbers: every number in the reply (rupees, points, percentages, dates) must appear in this
  turn's tool results or in the user's own question. 80 and 80.00 are the same number; Indian
  grouping (1,50,000) is read as 150000.

The checker never edits a number: a reply either passes as written or fails.
"""

import json
import re
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation
from typing import Any

from app.chat.tools import ToolResult

MARKER = re.compile(r"\[ref:([A-Za-z0-9._/-]{1,120})\]")
_NUMBER = re.compile(r"(?<![\w.])\d[\d,]*(?:\.\d+)?")
MAX_QUOTE = 600


def numbers(text: str) -> set[Decimal]:
    out: set[Decimal] = set()
    for raw in _NUMBER.findall(text):
        try:
            out.add(Decimal(raw.replace(",", "").rstrip(".")))
        except InvalidOperation:
            continue
    return out


# Fields that identify or date a record. Their digits are not figures a user can be told (F6 C1):
# without this, "01" in a fetched_at date would let the model claim "1% back".
_METADATA = {"id", "rank", "version", "schema_version", "position", "n", "url"}


def _metadata(key: str) -> bool:
    return key in _METADATA or key.endswith("_id") or key.endswith("_at")


def claimable(data: Any, key: str = "") -> set[Decimal]:
    """The numbers a reply may state from one tool result: every numeric value and every number
    written inside a text value (a bank's quote, an explanation step), except metadata fields."""
    if _metadata(key):
        return set()
    if isinstance(data, dict):
        out: set[Decimal] = set()
        for k, v in data.items():
            out |= claimable(v, str(k))
        return out
    if isinstance(data, list):
        out = set()
        for v in data:
            out |= claimable(v, key)
        return out
    if isinstance(data, bool) or data is None:
        return set()
    if isinstance(data, int | float):
        return {Decimal(str(data))}
    return numbers(str(data))


@dataclass(frozen=True)
class Citation:
    key: str
    card: str | None
    quote: str
    url: str
    fetched_at: str | None

    def body(self, n: int) -> dict[str, Any]:
        return {
            "n": n,
            "key": self.key,
            "card": self.card,
            "quote": self.quote,
            "url": self.url,
            "fetched_at": self.fetched_at,
        }


@dataclass
class Evidence:
    """Everything this turn's tools returned: the numbers and the citable sources."""

    allowed: set[Decimal] = field(default_factory=set)
    sources: dict[str, Citation] = field(default_factory=dict)
    results: list[ToolResult] = field(default_factory=list)

    def add_question(self, text: str) -> None:
        self.allowed |= numbers(text)

    def markers(self) -> str:
        """The exact markers a reply may cite now, for the model to copy instead of building."""
        return " ".join(f"[ref:{key}]" for key in self.sources)

    def add(self, result: ToolResult) -> None:
        self.results.append(result)
        try:
            data = json.loads(result.text)
        except json.JSONDecodeError:
            self.allowed |= numbers(result.text)
            return
        self.allowed |= claimable(data)
        for key, citation in _sources(result.name, data):
            self.sources.setdefault(key, citation)


def _cite(card: str | None, key: str, s: dict[str, Any], quote_field: str) -> Citation | None:
    quote = s.get(quote_field)
    url = s.get("url")
    if not isinstance(quote, str) or not isinstance(url, str):
        return None
    return Citation(key, card, quote[:MAX_QUOTE], url, s.get("fetched_at"))


def _sources(tool: str, data: Any) -> list[tuple[str, Citation]]:
    out: list[tuple[str, Citation]] = []
    options: list[dict[str, Any]] = []
    if tool == "recommend_card" and isinstance(data, dict):
        options = [o for o in data.get("cards") or [] if isinstance(o, dict)]
    elif (
        tool == "calculate_reward" and isinstance(data, dict) and isinstance(data.get("card"), dict)
    ):
        options = [data["card"]]
    for o in options:
        card = o.get("card") or {}
        slug, name = card.get("slug"), card.get("name")
        for s in o.get("sources") or []:
            key = f"{slug}/{s.get('rule_key')}"
            c = _cite(name, key, s, "quote")
            if c:
                out.append((key, c))
    if tool == "get_card_rules" and isinstance(data, dict):
        for s in data.get("sources") or []:
            key = f"{data.get('card')}/{s.get('rule_key')}"
            c = _cite(data.get("name"), key, s, "quote")
            if c:
                out.append((key, c))
    if tool == "search_terms" and isinstance(data, list):
        for p in data:
            if isinstance(p, dict) and "id" in p:
                key = f"terms/{p['id']}"
                c = _cite(p.get("card_name"), key, p, "text")
                if c:
                    out.append((key, c))
    return out


@dataclass(frozen=True)
class Checked:
    text: str  # markers replaced by [1], [2]...
    citations: list[dict[str, Any]]
    unknown_numbers: list[str]
    unknown_sources: list[str]

    @property
    def ok(self) -> bool:
        return not self.unknown_numbers and not self.unknown_sources


def check(reply: str, evidence: Evidence) -> Checked:
    order: list[str] = []
    unknown_sources: list[str] = []

    def swap(m: re.Match[str]) -> str:
        key = m.group(1)
        if key not in evidence.sources:
            unknown_sources.append(key)
            return ""
        if key not in order:
            order.append(key)
        return f"[{order.index(key) + 1}]"

    text = MARKER.sub(swap, reply).strip()
    # Numbers are read with the markers taken out: rule keys and [1] are not claims.
    plain = re.sub(r"\[\d+\]", "", MARKER.sub("", reply))
    unknown = sorted(
        {str(n) for n in numbers(plain) if n not in evidence.allowed}, key=lambda s: (len(s), s)
    )
    citations = [evidence.sources[k].body(i + 1) for i, k in enumerate(order)]
    return Checked(text, citations, unknown, unknown_sources)


def rupees(value: Any) -> str:
    """₹ with Indian grouping and two decimals, as the app shows figures: ₹1,50,000.00."""
    d = Decimal(str(value)).quantize(Decimal("0.01"))
    sign = "-" if d < 0 else ""
    whole, _, paise = f"{abs(d):.2f}".partition(".")
    if len(whole) > 3:
        head, tail = whole[:-3], whole[-3:]
        groups = []
        while len(head) > 2:
            groups.insert(0, head[-2:])
            head = head[:-2]
        if head:
            groups.insert(0, head)
        whole = ",".join(groups) + "," + tail
    return f"{sign}₹{whole}.{paise}"


FALLBACK = (
    "I could not check a written answer against PointProof's figures, so here is what the "
    "rewards engine worked out."
)
NOTHING = (
    "I could not answer that from the bank terms I can check. The best-card form on the Ask page "
    "works out each card's reward from the banks' terms."
)


def template(evidence: Evidence) -> Checked:
    """An answer built only from the latest best-card or single-card result, never from model
    text. Every figure in it is copied from the tool output."""
    for result in reversed(evidence.results):
        if result.name not in ("recommend_card", "calculate_reward"):
            continue
        try:
            data = json.loads(result.text)
        except json.JSONDecodeError:
            continue
        options = (
            data.get("cards") if result.name == "recommend_card" else [data.get("card")]
        ) or []
        options = [o for o in options if isinstance(o, dict) and "value" in o]
        if not options:
            continue
        lines = [FALLBACK]
        for o in options[:3]:
            name = (o.get("card") or {}).get("name", "This card")
            slug = (o.get("card") or {}).get("slug")
            sources = o.get("sources") or []
            marker = ""
            if sources:
                key = f"{slug}/{sources[0].get('rule_key')}"
                if key in evidence.sources:
                    marker = f" [ref:{key}]"
            lines.append(f"{name}: {rupees(o['value'])}{marker}.")
        return check("\n".join(lines), evidence)
    return Checked(NOTHING, [], [], [])
