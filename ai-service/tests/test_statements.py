"""F7: statement PDFs (synthetic, fictional Demo Bank and SAMPLE FINANCE), masking, the model
fallback in mock mode, and the statement.parse job end to end against a fake core-api."""

from datetime import date
from decimal import Decimal
from typing import Any

import pytest
from fpdf import FPDF

from app.errors import PermanentError, RetryableError
from app.extraction.config import load_models
from app.llm.mock import MockAnthropic
from app.object_store import MemoryObjectStore
from app.statements import errors
from app.statements.errors import StatementProblem
from app.statements.handler import StatementHandler, password_key
from app.statements.layouts import demo_bank
from app.statements.llm_reader import LlmStatementReader, _Answer, _to_statement, parts, prepare
from app.statements.masking import mask
from app.statements.pdf import MAX_PAGES, page_texts

HOLDER = "ASHA VERMA"
STREET = "Flat 4B, Lakeview Towers"
CITY = "Indiranagar, Bengaluru 560038"
CARD = "4111 2222 3333 4321"

DEMO_LINES = [
    "DEMO BANK",
    "Credit Card Statement",
    f"Name: {HOLDER}",
    f"Address: {STREET}",
    CITY,
    "Card number: XXXX XXXX XXXX 4321",
    "Statement period: 01 Nov 2026 to 30 Nov 2026",
    "Date Description Amount (Rs)",
    "03 Nov 2026 SWIGGY BENGALURU 450.00",
    "05 Nov 2026 AMAZON PAY INDIA 1,500.00",
    "10 Nov 2026 PAYMENT RECEIVED THANK YOU 5,000.00 Cr",
    "12 Nov 2026 FOREX AIRBNB USD 2,300.50",
    "14 Nov 2026 UPI ashaverma@okbank TO ASHA VERMA 9876543210 200.00",
    "Total due: 4,450.50",
]

SAMPLE_LINES = [
    "SAMPLE FINANCE CARD STATEMENT",
    f"Card holder: {HOLDER}",
    f"Card {CARD}",
    "Mobile +91 98765 43210, email asha.verma@example.com",
    CITY,
    "04/11 ZOMATO ORDER 640.00",
    "09/11 BIGBASKET 2,150.75",
    "15/11 PAYMENT THANK YOU 3,000.00 CR",
]


def pdf(pages: list[list[str]], password: str | None = None) -> bytes:
    doc = FPDF()
    doc.set_font("Helvetica", size=10)
    for lines in pages:
        doc.add_page()
        for line in lines:
            doc.cell(0, 6, line, new_x="LMARGIN", new_y="NEXT")
    if password:
        doc.set_encryption(owner_password="owner-secret", user_password=password)
    return bytes(doc.output())


# ---- PDF text ----


def test_reads_page_texts() -> None:
    texts = page_texts(pdf([DEMO_LINES[:8], DEMO_LINES[8:]]), None)
    assert len(texts) == 2
    assert "DEMO BANK" in texts[0]
    assert "SWIGGY BENGALURU 450.00" in texts[1]


def test_password_protected_pdf() -> None:
    locked = pdf([DEMO_LINES], password="1234ASHA")
    assert "DEMO BANK" in page_texts(locked, "1234ASHA")[0]
    with pytest.raises(StatementProblem, match="locked"):
        page_texts(locked, None)
    with pytest.raises(StatementProblem, match="password is wrong"):
        page_texts(locked, "wrong")


def test_rejects_non_pdf_blank_and_long_files() -> None:
    with pytest.raises(StatementProblem) as e:
        page_texts(b"%PDF-1.7 not really", None)
    assert str(e.value) == errors.NOT_A_PDF
    with pytest.raises(StatementProblem) as e:
        page_texts(pdf([[""]]), None)
    assert str(e.value) == errors.NO_TEXT
    with pytest.raises(StatementProblem) as e:
        page_texts(pdf([["page"]] * (MAX_PAGES + 1)), None)
    assert str(e.value) == errors.TOO_MANY_PAGES


# ---- masking ----


def test_mask_removes_every_personal_value() -> None:
    text = (
        f"{HOLDER} paid with {CARD} and XXXX XXXX XXXX 4321, call +91 98765 43210 or 9876543210, "
        f"mail asha.verma@example.com, UPI ashaverma@okbank, lives at {STREET}"
    )
    masked = mask(text, [HOLDER], [STREET])
    for secret in (
        "ASHA",
        "VERMA",
        "4111",
        "4321",
        "98765",
        "9876543210",
        "example.com",
        "okbank",
        "Lakeview",
    ):
        assert secret.lower() not in masked.lower()
    assert "[NAME]" in masked and "[CARD]" in masked and "[PHONE]" in masked
    assert "[EMAIL]" in masked and "[UPI]" in masked and "[ADDRESS]" in masked


def test_mask_keeps_amounts_dates_and_merchants() -> None:
    line = "03 Nov 2026 SWIGGY BENGALURU 1,500.00 ref 20261103"
    assert mask(line, [HOLDER]) == line


# ---- Demo Bank layout ----


def test_demo_bank_parser_reads_rows_and_masks() -> None:
    parsed = demo_bank.parse(page_texts(pdf([DEMO_LINES[:9], DEMO_LINES[9:]]), None))
    assert parsed is not None
    assert parsed.layout == "demo-bank" and not parsed.needs_check
    assert (parsed.period_start, parsed.period_end) == (date(2026, 11, 1), date(2026, 11, 30))
    rows = [(t.line, t.date.day, t.amount, t.kind, t.international) for t in parsed.transactions]
    assert rows == [
        (1, 3, Decimal("450.00"), "debit", False),
        (2, 5, Decimal("1500.00"), "debit", False),
        (3, 10, Decimal("5000.00"), "credit", False),
        (4, 12, Decimal("2300.50"), "debit", True),
        (5, 14, Decimal("200.00"), "debit", False),
    ]
    upi = parsed.transactions[4].description
    assert upi == "UPI [UPI] TO [NAME] [PHONE]"
    for secret in ("ASHA", "VERMA", "okbank", "9876543210"):
        assert secret not in upi
    assert parsed.body()["transactions"][1]["amount"] == "1500.00"


def test_demo_bank_parser_ignores_other_layouts() -> None:
    assert demo_bank.parse(["SAMPLE FINANCE CARD STATEMENT\n04/11 X 1.00"]) is None


# ---- model fallback (mock mode) ----


class FakeCore:
    def __init__(self) -> None:
        self.calls: list[tuple[str, Any]] = []
        self.spent = Decimal("0")
        self.fail_parsed: Exception | None = None

    async def post_statement_parsed(
        self, statement_id: int, body: dict[str, Any]
    ) -> dict[str, Any]:
        self.calls.append(("parsed", (statement_id, body)))
        if self.fail_parsed:
            raise self.fail_parsed
        return {"statement_id": statement_id, "status": "ready", "spends": 3}

    async def statement_failed(self, statement_id: int, message: str) -> None:
        self.calls.append(("failed", (statement_id, message)))

    async def statement_file_deleted(self, statement_id: int) -> None:
        self.calls.append(("file-deleted", statement_id))

    async def post_llm_call(self, body: dict[str, Any]) -> None:
        self.calls.append(("llm-call", body))

    async def llm_total_usd(self, purpose: str) -> Decimal:
        return self.spent

    def kinds(self) -> list[str]:
        return [k for k, _ in self.calls]


def reader(
    core: FakeCore, client: Any = None, mocked: bool = True, budget: str = "1"
) -> LlmStatementReader:
    return LlmStatementReader(
        client or MockAnthropic("statement"),
        core,
        load_models(),
        Decimal(budget),
        free_model="mock" if mocked else None,
    )


def test_prepare_masks_before_the_model_sees_the_text() -> None:
    text = prepare(["\n".join(SAMPLE_LINES)])
    for secret in ("ASHA", "VERMA", "4111", "98765", "example.com", "560038"):
        assert secret not in text
    assert "ZOMATO ORDER 640.00" in text


@pytest.mark.anyio
async def test_mock_reader_reads_recorded_layout_and_flags_check() -> None:
    core = FakeCore()
    client = MockAnthropic("statement")
    parsed = await reader(core, client).read(["\n".join(SAMPLE_LINES)], job_id=7)
    assert parsed.layout == "llm" and parsed.needs_check
    # The row with a negative amount is left out, never guessed; the rest are renumbered.
    assert [(t.line, t.amount, t.kind) for t in parsed.transactions] == [
        (1, Decimal("640.00"), "debit"),
        (2, Decimal("2150.75"), "debit"),
        (3, Decimal("3000.00"), "credit"),
    ]
    sent = client.calls[0]["messages"][0]["content"]
    assert sent.startswith("<statement_document>") and "ASHA" not in sent
    log = core.calls[-1][1]
    assert log["purpose"] == "statement" and log["model"] == "mock" and log["cost_usd_micros"] == 0


@pytest.mark.anyio
async def test_mock_reader_without_recording_is_unsupported() -> None:
    with pytest.raises(StatementProblem) as e:
        await reader(FakeCore()).read(["OTHER BANK STATEMENT\n01/11 SHOP 10.00"], job_id=7)
    assert str(e.value) == errors.UNSUPPORTED


@pytest.mark.anyio
async def test_live_reader_stops_at_budget_without_calling() -> None:
    core = FakeCore()
    core.spent = Decimal("0.999")

    class NeverCalled:
        @property
        def messages(self) -> Any:
            raise AssertionError("the model must not be called over budget")

    with pytest.raises(StatementProblem):
        await reader(core, NeverCalled(), mocked=False).read(["\n".join(SAMPLE_LINES)], job_id=7)
    assert "llm-call" not in core.kinds()


# ---- the job ----


class FakeRedis:
    def __init__(self, values: dict[str, bytes] | None = None) -> None:
        self.values = values or {}

    async def get(self, key: str) -> bytes | None:
        return self.values.get(key)


KEY = "statements/41.pdf"


def job(has_password: bool = False) -> dict[str, Any]:
    payload = {
        "statement_id": 41,
        "wallet_card_id": 3,
        "object_key": KEY,
        "has_password": has_password,
    }
    return {"id": 900, "payload": payload}


async def setup(
    data: bytes, redis: FakeRedis | None = None
) -> tuple[StatementHandler, FakeCore, MemoryObjectStore]:
    core = FakeCore()
    store = MemoryObjectStore()
    await store.put(KEY, data, "application/pdf")
    return StatementHandler(core, store, redis or FakeRedis(), reader(core)), core, store


@pytest.mark.anyio
async def test_job_parses_posts_and_deletes_the_pdf() -> None:
    handler, core, store = await setup(pdf([DEMO_LINES]))
    result = await handler(job())
    assert result == {"statement_id": 41, "layout": "demo-bank", "transactions": 5, "spends": 3}
    assert core.kinds() == ["parsed", "file-deleted"]
    body = core.calls[0][1][1]
    assert len(body["transactions"]) == 5 and "ASHA" not in str(body)
    assert not await store.exists(KEY)


@pytest.mark.anyio
async def test_job_with_password_from_redis() -> None:
    redis = FakeRedis({password_key(41): b"1234ASHA"})
    handler, core, _ = await setup(pdf([DEMO_LINES], password="1234ASHA"), redis)
    assert (await handler(job(has_password=True)))["transactions"] == 5


@pytest.mark.parametrize(
    ("redis", "message"),
    [(FakeRedis(), errors.PASSWORD_EXPIRED), (FakeRedis({password_key(41): b"nope"}), None)],
)
@pytest.mark.anyio
async def test_job_password_problems_tell_the_user(redis: FakeRedis, message: str | None) -> None:
    handler, core, store = await setup(pdf([DEMO_LINES], password="1234ASHA"), redis)
    with pytest.raises(StatementProblem):
        await handler(job(has_password=True))
    kind, (sid, sent) = core.calls[0]
    assert kind == "failed" and sid == 41
    assert sent == (message or errors.WRONG_PASSWORD)
    assert "1234ASHA" not in sent and "nope" not in sent
    assert core.kinds()[-1] == "file-deleted" and not await store.exists(KEY)


@pytest.mark.anyio
async def test_job_unknown_layout_uses_the_mock_model_then_unsupported() -> None:
    handler, core, _ = await setup(pdf([SAMPLE_LINES]))
    assert (await handler(job()))["layout"] == "llm"
    handler, core, _ = await setup(pdf([["UNKNOWN BANK", "01/11 SHOP 10.00"]]))
    with pytest.raises(StatementProblem):
        await handler(job())
    assert ("failed", (41, errors.UNSUPPORTED)) in core.calls


@pytest.mark.anyio
async def test_job_missing_file_and_empty_statement() -> None:
    handler, core, store = await setup(pdf([DEMO_LINES]))
    await store.delete(KEY)
    with pytest.raises(StatementProblem):
        await handler(job())
    assert core.calls[0] == ("failed", (41, errors.FILE_EXPIRED))
    handler, core, _ = await setup(pdf([DEMO_LINES[:8]]))
    with pytest.raises(StatementProblem):
        await handler(job())
    assert core.calls[0] == ("failed", (41, errors.NO_TRANSACTIONS))


@pytest.mark.anyio
async def test_job_keeps_the_pdf_for_a_retry_and_drops_it_on_a_rejection() -> None:
    handler, core, store = await setup(pdf([DEMO_LINES]))
    core.fail_parsed = RetryableError("core-api down")
    with pytest.raises(RetryableError):
        await handler(job())
    assert await store.exists(KEY) and "file-deleted" not in core.kinds()
    core.fail_parsed = PermanentError("core-api 400")
    with pytest.raises(PermanentError):
        await handler(job())
    # Not a user-fixable problem: core-api shows its generic message, the PDF still goes.
    assert "failed" not in core.kinds() and not await store.exists(KEY)


def test_a_long_statement_is_split_between_lines_only() -> None:
    lines = [f"line {i} " + "x" * 50 for i in range(40)]
    split = parts("\n".join(lines), limit=500)
    assert len(split) > 1
    assert "\n".join(split).splitlines() == lines
    assert parts("short") == ["short"]


def test_a_row_whose_amount_is_not_printed_is_left_out() -> None:
    row = {"date": "2026-11-04", "kind": "debit", "international": False}
    answer = _Answer.model_validate(
        {
            "period_start": None,
            "period_end": None,
            "transactions": [
                {**row, "description": "SWIGGY", "amount": "1450"},
                {**row, "description": "INVENTED", "amount": "999.00"},
            ],
        }
    )
    kept = _to_statement(answer, "04/11 SWIGGY 1,450.00").transactions
    assert [t.description for t in kept] == ["SWIGGY"]


def test_bank_charges_are_not_purchases() -> None:
    rows = ["FCY MARKUP FEE", "IGST-VPS2631", "LATE PAYMENT FEE", "SCHOOL FEE PUNE", "BLUE COFFEE"]
    answer = _Answer.model_validate(
        {
            "period_start": None,
            "period_end": None,
            "transactions": [
                {
                    "date": "2026-11-04",
                    "description": d,
                    "amount": "35.40",
                    "kind": "debit",
                    "international": False,
                }
                for d in rows
            ],
        }
    )
    kept = _to_statement(answer, "35.40").transactions
    assert [t.description for t in kept] == ["SCHOOL FEE PUNE", "BLUE COFFEE"]


def test_a_name_label_in_the_middle_of_a_line_is_masked_everywhere() -> None:
    text = prepare(["Card 1234 Name : RAVI KUMAR", "UPI-RAVI KUMAR-ravi@okbank 350.00"])
    assert "RAVI" not in text.upper()
