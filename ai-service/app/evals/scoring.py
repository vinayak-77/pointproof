"""Scores an extracted rule set against a hand-checked one.

Rule keys are names the model chooses ("dining-10x" or "dining-accelerator"), so rules are paired by
content within each block before fields are compared. Every leaf value under a rule is one field.
Pure functions: no network, no model."""

import re
from dataclasses import asdict, dataclass
from decimal import Decimal
from typing import Any

LIST_BLOCKS = ("accelerators", "caps", "exclusions", "milestones", "redemption", "not_modelled")
SINGLE_BLOCKS = ("earn", "fees")
CARD_FIELDS = ("reward_unit", "points_validity_months")
# Free text, not a value the engine uses: never scored.
SKIPPED_LEAVES = {"key", "reason"}


def _norm(value: Any) -> Any:
    if isinstance(value, bool) or value is None:
        return value
    if isinstance(value, (int, float)):
        return Decimal(str(value)).normalize()
    if isinstance(value, str):
        return " ".join(value.split()).lower()
    return value


def leaves(node: Any, prefix: str = "") -> dict[str, Any]:
    """Flattens a rule into path -> normalised value. Lists of scalars become sorted tuples."""
    out: dict[str, Any] = {}
    if isinstance(node, dict):
        for k, v in node.items():
            if k in SKIPPED_LEAVES and not prefix:
                continue
            out.update(leaves(v, f"{prefix}/{k}" if prefix else k))
    elif isinstance(node, list):
        if all(not isinstance(x, (dict, list)) for x in node):
            out[prefix] = tuple(sorted(str(_norm(x)) for x in node))
        else:
            for i, x in enumerate(node):
                out.update(leaves(x, f"{prefix}[{i}]"))
    else:
        out[prefix] = _norm(node)
    return out


def _overlap(a: dict[str, Any], b: dict[str, Any]) -> int:
    return sum(1 for k, v in a.items() if k in b and b[k] == v)


def pair(expected: list[dict], predicted: list[dict]) -> list[tuple[int, int]]:
    """Greedy pairing by the number of equal fields; a pair needs at least one equal field."""
    e_leaves = [leaves(x) for x in expected]
    p_leaves = [leaves(x) for x in predicted]
    scored = sorted(
        ((_overlap(e, p), i, j) for i, e in enumerate(e_leaves) for j, p in enumerate(p_leaves)),
        key=lambda t: (-t[0], t[1], t[2]),
    )
    used_e: set[int] = set()
    used_p: set[int] = set()
    pairs = []
    for score, i, j in scored:
        if score == 0 or i in used_e or j in used_p:
            continue
        used_e.add(i)
        used_p.add(j)
        pairs.append((i, j))
    return pairs


@dataclass
class CardScore:
    expected_fields: int
    predicted_fields: int
    correct_fields: int
    expected_rules: int
    found_rules: int
    citations: int
    quotes_found: int

    @property
    def precision(self) -> float:
        return self.correct_fields / self.predicted_fields if self.predicted_fields else 0.0

    @property
    def recall(self) -> float:
        return self.correct_fields / self.expected_fields if self.expected_fields else 0.0

    @property
    def f1(self) -> float:
        p, r = self.precision, self.recall
        return 2 * p * r / (p + r) if p + r else 0.0

    @property
    def rule_recall(self) -> float:
        return self.found_rules / self.expected_rules if self.expected_rules else 0.0

    @property
    def quote_match_rate(self) -> float:
        return self.quotes_found / self.citations if self.citations else 0.0

    def as_dict(self) -> dict[str, Any]:
        return {
            **asdict(self),
            "precision": round(self.precision, 4),
            "recall": round(self.recall, 4),
            "f1": round(self.f1, 4),
            "rule_recall": round(self.rule_recall, 4),
            "quote_match_rate": round(self.quote_match_rate, 4),
        }


def _items(rule_set: dict, block: str) -> list[dict]:
    value = rule_set.get(block)
    if block in SINGLE_BLOCKS:
        return [value] if isinstance(value, dict) else []
    return [x for x in value or [] if isinstance(x, dict)]


def _rename_caps(predicted: dict, expected: dict) -> dict:
    """Accelerators name their cap by key; after pairing caps, use the expected cap's key."""
    e_caps, p_caps = _items(expected, "caps"), _items(predicted, "caps")
    names = {p_caps[j].get("key"): e_caps[i].get("key") for i, j in pair(e_caps, p_caps)}
    accelerators = [
        {**a, "cap": names.get(a.get("cap"), a.get("cap"))} if "cap" in a else a
        for a in _items(predicted, "accelerators")
    ]
    return {**predicted, "accelerators": accelerators}


def score(expected: dict, predicted: dict, citations: list[dict], texts: list[str]) -> CardScore:
    predicted = _rename_caps(predicted, expected)
    expected_fields = predicted_fields = correct = expected_rules = found_rules = 0
    for block in (*SINGLE_BLOCKS, *LIST_BLOCKS):
        e_items, p_items = _items(expected, block), _items(predicted, block)
        e_leaves = [leaves(x) for x in e_items]
        p_leaves = [leaves(x) for x in p_items]
        expected_fields += sum(len(x) for x in e_leaves)
        predicted_fields += sum(len(x) for x in p_leaves)
        expected_rules += len(e_items)
        pairs = pair(e_items, p_items)
        found_rules += len(pairs)
        correct += sum(_overlap(e_leaves[i], p_leaves[j]) for i, j in pairs)
    for field in CARD_FIELDS:
        if field in expected:
            expected_fields += 1
        if field in predicted:
            predicted_fields += 1
            if field in expected and _norm(expected[field]) == _norm(predicted[field]):
                correct += 1
    found = sum(1 for c in citations if quote_found(texts, c.get("quote", "")))
    return CardScore(
        expected_fields=expected_fields,
        predicted_fields=predicted_fields,
        correct_fields=correct,
        expected_rules=expected_rules,
        found_rules=found_rules,
        citations=len(citations),
        quotes_found=found,
    )


_SPACE = re.compile(r"\s+")


def quote_found(texts: list[str], quote: str) -> bool:
    """Same rule as core-api's QuoteMatcher: case-sensitive, whitespace runs count as one space."""
    q = _SPACE.sub(" ", quote).strip()
    return bool(q) and any(q in _SPACE.sub(" ", t) for t in texts)


def overall(scores: list[CardScore]) -> CardScore:
    keys = CardScore.__dataclass_fields__
    return CardScore(**{k: sum(getattr(s, k) for s in scores) for k in keys})
