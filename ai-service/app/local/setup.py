"""Registers the first real cards: uv run python -m app.local.setup (pointproof.sh start runs it).

It only does what a person would do at /admin/cards/new, through the same endpoints: the card, the
bank's own pages, and examples worked out by hand to test the rules with. The worker then reads
those pages. It never approves or publishes anything: that is the reviewer's job, and until they
have done it no user sees these cards.

Running it again changes nothing.
"""

import logging
import os
import sys
import time
from typing import Any

import httpx2

log = logging.getLogger("setup")

BY = "setup"
HDFC = "https://www.hdfc.bank.in"
HSBC = "https://www.hsbc.bank.in"
HDFC_TERMS = (
    f"{HDFC}/content/dam/hdfcbankpws/in/en/personal-banking/discover-products/cards/credit-cards"
    "/regalia-gold-credit-card/pdfs/regalia-gold-credit-card-reward-points-t-and-cs.pdf"
)
# 88 pages in all; the cashback terms are on page 2 and the category tables on 22 to 24.
HSBC_GUIDE = (
    f"{HSBC}/content/dam/hsbc/in/documents/credit-cards/live-plus-credit-card-services-guide.pdf"
    "#page=2,22-24"
)


def example(
    name: str, category: str, amount: int, expected: int, note: str, merchant: str | None = None
) -> dict[str, Any]:
    return {
        "name": name,
        "purchase": {
            "category": category,
            "merchant": merchant,
            "amount": amount,
            "date": "2026-12-15",
            "channel": "online" if merchant else "offline",
            "international": False,
        },
        "expected_units": expected,  # points, or paise on a cashback card
        "source_note": note,
        "created_by": BY,
    }


TABLE = "the example table on HSBC's Live+ page"
BY_HAND = "worked out by hand from the reward points terms PDF"

CARDS: list[dict[str, Any]] = [
    {
        "slug": "hdfc-regalia-gold",
        "issuer": "HDFC Bank",
        "name": "Regalia Gold",
        "network": "Visa",
        "urls": [
            {"url": f"{HDFC}/credit-cards/regalia-gold-credit-card", "kind_hint": "html"},
            {"url": HDFC_TERMS, "kind_hint": "pdf"},
        ],
        "examples": [
            example("dining 1500", "dining", 1500, 35, f"{BY_HAND}: 7 full steps of ₹200"),
            example(
                "myntra 4000",
                "online_shopping",
                4000,
                500,
                f"{BY_HAND}: 20 steps, 5X at Myntra",
                "myntra",
            ),
            example("fuel", "fuel", 4000, 0, f"{BY_HAND}: no points on fuel"),
            example("below the minimum", "dining", 199, 0, f"{BY_HAND}: minimum ₹200"),
        ],
    },
    {
        "slug": "hsbc-live-plus",
        "issuer": "HSBC India",
        "name": "Live+",
        "network": "Visa",
        "urls": [
            {"url": f"{HSBC}/credit-cards/products/live-plus/", "kind_hint": "html"},
            {"url": HSBC_GUIDE, "kind_hint": "pdf"},
        ],
        "examples": [
            example("dining 11500", "dining", 11500, 115000, TABLE),
            example("hotel 15000", "hotels", 15000, 22500, TABLE),
            example("entertainment 5000", "entertainment", 5000, 7500, TABLE),
            example("fuel 500", "fuel", 500, 0, TABLE),
            example(
                "amazon 1000",
                "online_shopping",
                1000,
                1500,
                "worked out by hand from the services guide: Amazon earns 1.5%, not 10%",
                "amazon",
            ),
        ],
    },
]


class Admin:
    def __init__(self, base: str, token: str, transport: httpx2.BaseTransport | None = None):
        self._http = httpx2.Client(
            base_url=base.rstrip("/"),
            headers={"Authorization": f"Bearer {token}"},
            timeout=30,
            transport=transport,
            trust_env=False,
        )

    def call(self, method: str, path: str, json: Any = None) -> Any:
        r = self._http.request(method, path, json=json)
        if r.status_code >= 400:
            raise SystemExit(f"setup: {method} {path} answered {r.status_code}: {r.text[:500]}")
        return r.json() if r.content else None

    def cards(self) -> dict[str, Any]:
        return {c["card"]["slug"]: c for c in self.call("GET", "/admin/cards")}


def register(admin: Admin) -> list[str]:
    """Registers the cards that are missing. Returns the slugs it added."""
    existing = admin.cards()
    added = []
    for card in CARDS:
        if card["slug"] in existing:
            continue
        body = {k: v for k, v in card.items() if k != "examples"}
        admin.call("POST", "/admin/cards", {**body, "requested_by": BY})
        card_id = admin.cards()[card["slug"]]["card"]["id"]
        for e in card["examples"]:
            admin.call("POST", f"/admin/cards/{card_id}/golden-examples", e)
        added.append(card["slug"])
    return added


def wait_for_drafts(admin: Admin, slugs: list[str], seconds: float, pause: float = 3) -> None:
    deadline = time.monotonic() + seconds
    waiting = set(slugs)
    while waiting and time.monotonic() < deadline:
        now = admin.cards()
        waiting = {s for s in waiting if not now[s]["open_draft_id"]}
        if waiting:
            time.sleep(pause)
    for slug in sorted(waiting):
        # Not an error: a new wording at the bank is read by the local model, which takes minutes.
        log.info("still reading the bank's pages for %s; see /admin/jobs", slug)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    logging.getLogger("httpx2").setLevel(logging.WARNING)
    env = os.environ
    admin = Admin(env.get("CORE_API_URL", "http://localhost:8080"), env["ADMIN_API_TOKEN"])
    added = register(admin)
    if added:
        log.info("reading the terms of %s from the banks' websites", " and ".join(added))
        wait_for_drafts(admin, added, seconds=120)
    review = [c["card"]["name"] for c in admin.cards().values() if c["open_draft_id"]]
    if review:
        log.info("waiting for your review at /admin: %s", ", ".join(review))


if __name__ == "__main__":
    sys.exit(main())
