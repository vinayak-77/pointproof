"""The interview demo: the fictional bank's pages, their recorded extractions and the PDF."""

import json
from datetime import date

import pytest

from app.changes.diff import diff
from app.demo.bank import CHANGED_KEY, PAGES, DemoBankFetcher, page_file
from app.demo.seed import CARDS, SITE, demo_statement, month
from app.errors import PermanentError
from app.extraction.prompt import DocumentText, user_message
from app.extraction.result import ExtractionResult
from app.llm.mock import MockAnthropic
from app.normalise.normalise import normalise
from app.statements.layouts.demo_bank import parse
from app.statements.pdf import page_texts


class FakeRedis:
    def __init__(self) -> None:
        self.keys: set[str] = set()

    async def exists(self, key: str) -> int:
        return int(key in self.keys)


class RealFetcher:
    def __init__(self) -> None:
        self.urls: list[str] = []

    async def fetch(self, url: str, kind_hint: str | None = None) -> str:
        self.urls.append(url)
        return "real"


def recorded(slug: str, page: str) -> dict:
    text = normalise((PAGES / f"{page}.html").read_bytes(), "html")
    prompt = user_message(slug, [DocumentText(f"{SITE}/{page}", "a" * 64, "html", text)])
    answer = MockAnthropic("extract").answer({"messages": [{"role": "user", "content": prompt}]})
    result = ExtractionResult.model_validate_json(answer.content[0].text)
    return {"text": text, "result": result.model_dump(mode="json", by_alias=True)}


@pytest.mark.parametrize(
    ("slug", "page"),
    [(c["slug"], c["page"]) for c in CARDS] + [("demo-bank-gold", "gold-changed")],
)
def test_every_recorded_quote_is_on_its_page(slug: str, page: str) -> None:
    r = recorded(slug, page)
    assert r["result"]["rule_set"]["card"] == slug
    squashed = " ".join(r["text"].split())
    for c in r["result"]["citations"]:
        assert c["quote"] in squashed, c


def test_the_changed_page_gets_its_own_rules_and_recorded_labels() -> None:
    before, after = recorded("demo-bank-gold", "gold"), recorded("demo-bank-gold", "gold-changed")
    assert before["result"]["rule_set"]["caps"][0]["limit"] == 2500
    assert after["result"]["rule_set"]["caps"][0]["limit"] == 1500
    labels = json.loads(
        MockAnthropic("change")
        .answer({"messages": [{"role": "user", "content": after["text"]}]})
        .content[0]
        .text
    )["labels"]
    assert len(diff(before["text"], after["text"])) == len(labels)


@pytest.mark.anyio
async def test_only_the_demo_bank_host_is_served_from_files() -> None:
    redis, real = FakeRedis(), RealFetcher()
    fetcher = DemoBankFetcher(real, redis)
    first = await fetcher.fetch(f"{SITE}/gold")
    assert "10X Reward Points" in first.body.decode()
    redis.keys.add(CHANGED_KEY)
    assert "5X Reward Points" in (await fetcher.fetch(f"{SITE}/gold")).body.decode()
    assert "5% cashback" in (await fetcher.fetch(f"{SITE}/cashback")).body.decode()
    assert await fetcher.fetch("https://www.hdfcbank.com/x") == "real"
    assert real.urls == ["https://www.hdfcbank.com/x"]
    with pytest.raises(PermanentError):
        await fetcher.fetch(f"{SITE}/../../settings")


def test_page_names_are_never_paths() -> None:
    assert page_file("/cards/../bank", False) is None
    assert page_file("/cards/gold-changed", False) is None
    assert page_file("/gold", False) is None


def test_the_demo_statement_is_a_pdf_the_parser_reads_and_masks() -> None:
    pages = page_texts(demo_statement(date(2027, 1, 5), 1), None)
    statement = parse(pages)
    assert statement is not None
    assert (statement.period_start, statement.period_end) == (date(2026, 12, 1), date(2026, 12, 31))
    assert len(statement.transactions) == 8
    assert not any(
        "VERMA" in t.description or "98765" in t.description for t in statement.transactions
    )


def test_month_goes_back_over_a_year_end() -> None:
    assert month(date(2027, 1, 31), 2) == (date(2026, 11, 1), date(2026, 11, 30))
    assert month(date(2027, 3, 31), 1) == (date(2027, 2, 1), date(2027, 2, 28))
