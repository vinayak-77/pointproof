"""Exports a published rule set as an eval card file.

    uv run python -m app.evals.export_card <rule_set_id>

Reads GET /admin/review/drafts/{id} with ADMIN_API_TOKEN (the same view the reviewer used) and
writes evals/extraction/cards/<slug>.expected.json plus the document snapshots.
Free: no model call."""

import argparse
import os
import sys

import httpx2

from app.evals.cards import CARDS_DIR, write_card
from app.settings import get_settings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rule_set_id", type=int)
    args = parser.parse_args(argv)
    token = os.environ.get("ADMIN_API_TOKEN")
    if not token:
        print("ADMIN_API_TOKEN is not set", file=sys.stderr)
        return 2
    url = f"{get_settings().core_api_url.rstrip('/')}/admin/review/drafts/{args.rule_set_id}"
    response = httpx2.get(url, headers={"Authorization": f"Bearer {token}"}, timeout=10)
    response.raise_for_status()
    draft = response.json()
    if draft["status"] != "published":
        print(
            f"rule set {args.rule_set_id} is {draft['status']}; export a published one",
            file=sys.stderr,
        )
        return 1
    print(f"wrote {write_card(CARDS_DIR, draft)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
