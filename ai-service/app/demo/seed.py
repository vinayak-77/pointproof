"""Fills an empty PointProof with the interview demo: uv run python -m app.demo.seed

It uses the same HTTP endpoints as the web app, the admin and the worker, never the database, so
the data it leaves is what the product would really hold:

1. Three fictional Demo Bank cards are registered. The worker fetches each page, "extracts" its
   rules (a recorded answer, $0) and core-api checks every quote against the page.
2. The seed adds golden examples, approves each review item and publishes. In the real product a
   person does this; the review history says "demo-seed", so it never looks like a person did.
3. The demo user signs in and gets a wallet, a spending profile, purchases, points and a statement.
4. A second statement PDF is written to DEMO_OUT, to upload live.

Running it again on a filled database changes nothing.
"""

import logging
import os
import sys
import time
from collections.abc import Callable
from datetime import UTC, date, datetime, timedelta
from pathlib import Path
from typing import Any

import httpx2

from app.demo.statement_pdf import Row, make_pdf, statement_lines

log = logging.getLogger("demo.seed")

REVIEWER = "demo-seed"
SITE = "https://www.demo-bank.example/cards"
IST = timedelta(hours=5, minutes=30)


def example(
    name: str, category: str, amount: int, expected: int, channel: str = "offline"
) -> dict[str, Any]:
    return {
        "name": name,
        "purchase": {
            "category": category,
            "amount": amount,
            "date": "2026-12-15",
            "channel": channel,
            "international": False,
        },
        "expected_units": expected,
        "source_note": "worked out by hand from the Demo Bank page",
        "created_by": REVIEWER,
    }


# Expected units are points, or paise for a cashback card. They are written by hand, not computed.
# Gold's examples hold for both versions of its page, so the changed terms can be published live.
CARDS: list[dict[str, Any]] = [
    {
        "slug": "demo-bank-gold",
        "name": "Demo Bank Gold",
        "page": "gold",
        "examples": [
            example("shopping 1500", "online_shopping", 1500, 40, "online"),
            example("shopping below one step", "online_shopping", 149, 0, "online"),
            example("fuel earns nothing", "fuel", 1500, 0),
        ],
    },
    {
        "slug": "demo-cashback",
        "name": "Demo Cashback",
        "page": "cashback",
        "examples": [
            example("groceries 1500", "groceries", 1500, 1500),
            example("online 1000", "online_shopping", 1000, 5000, "online"),
            example("rent earns nothing", "rent", 20000, 0),
        ],
    },
    {
        "slug": "demo-everyday",
        "name": "Demo Everyday",
        "page": "everyday",
        "examples": [
            example("groceries 1000", "groceries", 1000, 10000),
            example("travel 1000", "travel", 1000, 1000, "online"),
            example("below the minimum", "travel", 99, 0, "online"),
        ],
    },
]

PROFILE = {
    "dining": 9000,
    "groceries": 8000,
    "online_shopping": 12000,
    "travel": 5000,
    "fuel": 3000,
    "other": 10000,
}

# (card, rupees, category, merchant, channel, days ago)
SPENDS = [
    ("demo-bank-gold", 1800, "dining", "Starbucks", "offline", 1),
    ("demo-bank-gold", 1500, "groceries", "BigBasket", "online", 2),
    ("demo-cashback", 4999, "online_shopping", "Amazon", "online", 3),
    ("demo-bank-gold", 2000, "fuel", "Indian Oil", "offline", 5),
    ("demo-cashback", 2499, "online_shopping", "Myntra", "online", 9),
    ("demo-bank-gold", 6200, "travel", "MakeMyTrip", "online", 12),
]


class Api:
    def __init__(self, base: str, token: str, transport: httpx2.BaseTransport | None = None):
        self._http = httpx2.Client(
            base_url=base.rstrip("/"),
            headers={"Authorization": f"Bearer {token}"},
            timeout=30,
            transport=transport,
        )

    def call(self, method: str, path: str, json: Any = None, **kw: Any) -> Any:
        r = self._http.request(method, path, json=json, **kw)
        if r.status_code >= 400:
            raise SystemExit(f"demo seed: {method} {path} answered {r.status_code}: {r.text[:500]}")
        return r.json() if r.content else None


def wait_for(what: str, check: Callable[[], Any], seconds: float = 120, pause: float = 1) -> Any:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        found = check()
        if found:
            return found
        time.sleep(pause)
    raise SystemExit(f"demo seed: gave up waiting for {what}; see `./demo.sh logs`")


def seed_cards(admin: Api) -> None:
    existing = {c["card"]["slug"]: c for c in admin.call("GET", "/admin/cards")}
    for card in CARDS:
        if card["slug"] not in existing:
            admin.call(
                "POST",
                "/admin/cards",
                {
                    "slug": card["slug"],
                    "issuer": "Demo Bank",
                    "name": card["name"],
                    "network": "Visa",
                    "urls": [{"url": f"{SITE}/{card['page']}", "kind_hint": "html"}],
                    "requested_by": REVIEWER,
                },
            )
    for card in CARDS:
        _publish(admin, card)


def _publish(admin: Api, card: dict[str, Any]) -> None:
    def summary() -> dict[str, Any]:
        cards = admin.call("GET", "/admin/cards")
        return next(c for c in cards if c["card"]["slug"] == card["slug"])

    now = summary()
    if now["published_version"]:
        return
    card_id = now["card"]["id"]
    draft_id = wait_for(f"a draft of {card['name']}", lambda: summary()["open_draft_id"])
    have = {e["name"] for e in admin.call("GET", f"/admin/cards/{card_id}/golden-examples")}
    for e in card["examples"]:
        if e["name"] not in have:
            admin.call("POST", f"/admin/cards/{card_id}/golden-examples", e)
    draft = admin.call("GET", f"/admin/review/drafts/{draft_id}")
    for item in draft["items"]:
        if item["status"] != "open":
            continue
        if item["issue"] != "new_rule":  # a real problem: the demo pages must not have one
            raise SystemExit(f"demo seed: {card['name']}: {item['issue']} on {item['rule_key']}")
        admin.call(
            "POST",
            f"/admin/review/items/{item['id']}/approve",
            {"reviewer": REVIEWER, "note": "demo data"},
        )
    admin.call("POST", f"/admin/review/drafts/{draft_id}/publish", {"reviewer": REVIEWER})
    log.info("published %s", card["name"])


def sign_in(base: str, web_token: str, email: str, code: str) -> Api:
    web = Api(base, web_token)
    web.call("POST", "/api/v1/auth/email/start", {"email": email})
    session = web.call("POST", "/api/v1/auth/email/verify", {"email": email, "code": code})
    return Api(base, session["access_token"])


def month(today: date, back: int) -> tuple[date, date]:
    """The first and last day of the calendar month `back` months ago."""
    first = today.replace(day=1)
    for _ in range(back):
        first = (first - timedelta(days=1)).replace(day=1)
    last = (first + timedelta(days=32)).replace(day=1) - timedelta(days=1)
    return first, last


def demo_statement(today: date, back: int) -> bytes:
    start, end = month(today, back)

    def on(day: int) -> date:
        return start.replace(day=day)

    rows: list[Row] = [
        (on(3), "SWIGGY BENGALURU", "1,450.00"),
        (on(5), "AMAZON PAY INDIA", "6,500.00"),
        (on(8), "BIGBASKET BENGALURU", "3,200.00"),
        (on(10), "PAYMENT RECEIVED THANK YOU", "15,000.00 Cr"),
        (on(14), "STARBUCKS KORAMANGALA", "900.00"),
        (on(18), "INDIAN OIL BENGALURU", "2,000.00"),
        (on(21), "UPI ashaverma@okbank TO ASHA VERMA 9876543210", "200.00"),
        (on(24), "MYNTRA DESIGNS", "2,799.00"),
    ]
    return make_pdf(statement_lines(start, end, rows))


def seed_user(user: Api, today: date) -> None:
    if user.call("GET", "/api/v1/me/wallet"):
        # The statement is the last step, so without one an earlier run stopped half way.
        if not user.call("GET", "/api/v1/me/statements"):
            raise SystemExit("demo seed: the demo data is incomplete; run `./demo.sh reset`")
        log.info("the demo user already has their data")
        return
    wallet = {
        slug: user.call("POST", "/api/v1/me/wallet", {"card_slug": slug})["id"]
        for slug in ("demo-bank-gold", "demo-cashback")
    }
    gold, cashback = wallet["demo-bank-gold"], wallet["demo-cashback"]
    # Gold renews next month, so its keep-or-cancel verdict is due.
    renewal = month(today, 0)[1] + timedelta(days=1)
    user.call(
        "PUT",
        f"/api/v1/me/wallet/{gold}",
        {
            "statement_day": 31,
            "anniversary_month": renewal.month,
            "anniversary_year": renewal.year - 1,
            "preferred_redemption": "statement_credit",
        },
    )
    user.call("PUT", f"/api/v1/me/wallet/{cashback}", {"statement_day": 31})
    user.call("PUT", "/api/v1/me/profile", PROFILE)
    for slug, amount, category, merchant, channel, days in SPENDS:
        user.call(
            "POST",
            "/api/v1/me/spends",
            {
                "wallet_card_id": wallet[slug],
                "amount": amount,
                "category": category,
                "merchant": merchant,
                "channel": channel,
                "international": False,
                "spent_on": (today - timedelta(days=days)).isoformat(),
            },
        )
    for points, days in ((4200, 25), (12000, 400)):
        expires = (today + timedelta(days=days)).isoformat()
        user.call(
            "POST",
            "/api/v1/me/points",
            {"wallet_card_id": gold, "points": points, "expires_on": expires},
        )
    uploaded = user.call(
        "POST",
        "/api/v1/me/statements",
        files={"file": ("statement.pdf", demo_statement(today, 2), "application/pdf")},
        data={"wallet_card_id": str(gold)},
    )

    def parsed() -> bool:
        status = user.call("GET", f"/api/v1/me/statements/{uploaded['id']}")["statement"]["status"]
        if status == "failed":
            raise SystemExit("demo seed: the statement could not be read")
        return bool(status != "parsing")

    wait_for("the statement", parsed)
    log.info("filled the demo user's wallet")


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    logging.getLogger("httpx2").setLevel(logging.WARNING)
    env = os.environ
    base = env.get("CORE_API_URL", "http://localhost:8080")
    today = (datetime.now(UTC) + IST).date()
    seed_cards(Api(base, env["ADMIN_API_TOKEN"]))
    user = sign_in(base, env["WEB_API_TOKEN"], env["DEMO_LOGIN_EMAIL"], env["DEMO_LOGIN_CODE"])
    seed_user(user, today)
    out = env.get("DEMO_OUT")
    if out:
        path = Path(out) / "demo-statement.pdf"
        path.write_bytes(demo_statement(today, 1))
    log.info("demo data is ready")


if __name__ == "__main__":
    sys.exit(main())
