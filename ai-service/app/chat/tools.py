"""The chat agent's tools (F6-S1). Each one is a core-api /internal/agent endpoint; none of them
calls a model, and every figure in their answers comes from the rewards engine.

The user id is fixed by core-api when the turn starts, never taken from the model's input, so the
model can only ever read the wallet of the person asking.
"""

from dataclasses import dataclass
from typing import Any
from urllib.parse import quote

CATEGORIES = [
    "dining", "food_delivery", "groceries", "online_shopping", "shopping", "travel", "flights",
    "hotels", "fuel", "rent", "property_management", "wallet_load", "money_transfer", "utilities",
    "government", "tolls", "insurance", "education", "healthcare", "charity", "jewellery",
    "gambling", "business_services", "emi", "entertainment", "other",
]  # fmt: skip
CHANNELS = ["online", "offline", "upi"]
MAX_RESULT_CHARS = 12_000

_PURCHASE = {
    "merchant": {
        "type": "string",
        "description": "Shop or brand as the user wrote it, e.g. 'Amazon' or 'Swiggy'.",
    },
    "category": {
        "type": "string",
        "enum": CATEGORIES,
        "description": "Only when the user named the kind of spend, or the merchant is unknown.",
    },
    "amount": {"type": "number", "description": "Purchase amount in rupees."},
    "channel": {"type": "string", "enum": CHANNELS},
    "international": {"type": "boolean", "description": "Paid in a foreign currency."},
}

TOOLS: list[dict[str, Any]] = [
    {
        "name": "get_wallet",
        "description": "The cards the user holds, and whether PointProof has verified rules "
        "for each.",
        "input_schema": {"type": "object", "properties": {}, "additionalProperties": False},
    },
    {
        "name": "classify_purchase",
        "description": "The spend category PointProof uses for a merchant. category is null when "
        "the merchant is unknown: then ask the user which kind of spend it is.",
        "input_schema": {
            "type": "object",
            "properties": {"merchant": _PURCHASE["merchant"]},
            "required": ["merchant"],
            "additionalProperties": False,
        },
    },
    {
        "name": "recommend_card",
        "description": "Which of the user's cards earns most on one purchase: every verified "
        "card ranked by rupee value, with points, caps hit and the bank's sentences (sources). "
        "Give merchant or category, amount and channel.",
        "input_schema": {
            "type": "object",
            "properties": _PURCHASE,
            "required": ["amount", "channel"],
            "additionalProperties": False,
        },
    },
    {
        "name": "calculate_reward",
        "description": "What one of the user's cards earns on one purchase, with the worked steps "
        "and sources.",
        "input_schema": {
            "type": "object",
            "properties": {"card_slug": {"type": "string"}, **_PURCHASE},
            "required": ["card_slug", "amount", "channel"],
            "additionalProperties": False,
        },
    },
    {
        "name": "get_card_rules",
        "description": "A card's published reward rules with the bank's sentence for each rule.",
        "input_schema": {
            "type": "object",
            "properties": {"card_slug": {"type": "string"}},
            "required": ["card_slug"],
            "additionalProperties": False,
        },
    },
    {
        "name": "search_terms",
        "description": "Passages of the banks' own terms (fees, lounge access, eligibility...) "
        "matching the words of a question. Optional card_slug limits it to one card.",
        "input_schema": {
            "type": "object",
            "properties": {"query": {"type": "string"}, "card_slug": {"type": "string"}},
            "required": ["query"],
            "additionalProperties": False,
        },
    },
    {
        "name": "compare_new_card",
        "description": "Every card PointProof knows, ranked by net yearly value for the user's "
        "own spending (rewards minus fees after waivers), marking the ones they hold.",
        "input_schema": {"type": "object", "properties": {}, "additionalProperties": False},
    },
]

STATUS = {
    "get_wallet": "Checking your wallet",
    "classify_purchase": "Looking up the shop",
    "recommend_card": "Working out what each card earns",
    "calculate_reward": "Working out the reward",
    "get_card_rules": "Reading the card's rules",
    "search_terms": "Searching the bank's terms",
    "compare_new_card": "Comparing cards for your spending",
}


@dataclass(frozen=True)
class ToolResult:
    name: str
    input: dict[str, Any]
    text: str  # exactly what the model reads


def _purchase(args: dict[str, Any]) -> dict[str, Any]:
    return {k: args[k] for k in _PURCHASE if k in args}


class ToolRunner:
    def __init__(self, core: Any, user_id: int) -> None:
        self._core = core
        self._user = f"/internal/agent/users/{int(user_id)}"

    async def run(self, name: str, args: dict[str, Any]) -> ToolResult:
        text = await self._call(name, args if isinstance(args, dict) else {})
        if len(text) > MAX_RESULT_CHARS:
            text = text[:MAX_RESULT_CHARS] + "\n[cut: result too long]"
        return ToolResult(name, args, text)

    async def _call(self, name: str, args: dict[str, Any]) -> str:
        core = self._core
        if name == "get_wallet":
            return str(await core.agent_raw("GET", f"{self._user}/wallet"))
        if name == "classify_purchase":
            body = {"merchant": str(args.get("merchant", ""))}
            return str(await core.agent_raw("POST", f"{self._user}/classify", json=body))
        if name == "recommend_card":
            return str(
                await core.agent_raw("POST", f"{self._user}/recommend", json=_purchase(args))
            )
        if name == "calculate_reward":
            body = {"card_slug": str(args.get("card_slug", "")), **_purchase(args)}
            return str(await core.agent_raw("POST", f"{self._user}/calculate", json=body))
        if name == "get_card_rules":
            slug = quote(str(args.get("card_slug", "")), safe="")
            return str(await core.agent_raw("GET", f"/internal/agent/cards/{slug}/rules"))
        if name == "search_terms":
            params = {"q": str(args.get("query", ""))}
            if args.get("card_slug"):
                params["card"] = str(args["card_slug"])
            found = str(await core.agent_raw("GET", "/internal/agent/terms", params=params))
            if found.strip() == "[]" and "card" in params:
                # Models misspell slugs. Every passage names its card, so all cards is safe.
                params = {"q": params["q"]}
                found = str(await core.agent_raw("GET", "/internal/agent/terms", params=params))
            return found
        if name == "compare_new_card":
            return str(await core.agent_raw("GET", f"{self._user}/compare"))
        return '{"error": "no such tool"}'
