# F7 Statements and missed rewards: how it works

F7 lets a user upload a credit card statement PDF and see, purchase by purchase, what the card earned against what the best card in their wallet would have earned. The PDF is parsed in the AI service, personal data is masked there, the transactions go back to core-api as spends, and the engine replays them on every wallet card. The PDF is deleted as soon as it is read. Decisions: [`docs/decisions/F7-statements.md`](../decisions/F7-statements.md). Challenges: [`docs/challenges/F7-statements.md`](../challenges/F7-statements.md). Screenshots: [`docs/screenshots/f7`](../screenshots/f7).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Upload and job | F7-S1 | `V8__statements.sql`, `core/statement/StatementController`, `StatementService.upload`, `S3StatementStore` |
| B. Parse | F7-S2 | `ai-service/app/statements/handler.py`, `pdf.py`, `layouts/demo_bank.py`, `llm_reader.py` |
| C. Masking | F7-S3 | `ai-service/app/statements/masking.py` |
| D. Store, categorise, correct | F7-S2, S4 | `InternalStatementController`, `StatementService.parsed` and `correct`, `MerchantCategoriser` (F5) |
| E. Report | F7-S5 | `core/statement/StatementReport`, `plan/Simulator.afterRecorded` (F11) |
| F. Web | all | `web/src/app/(app)/statements/*`, `lib/statements.ts`, `lib/session.ts` (multipart) |

## Big picture

```mermaid
sequenceDiagram
  participant U as Browser
  participant W as Next.js (server action)
  participant C as core-api
  participant R as Redis
  participant S as Object store
  participant A as ai-service worker
  U->>W: card, PDF, password
  W->>C: POST /api/v1/me/statements (multipart, user token)
  C->>S: put statements/{id}.pdf
  C->>R: SET statement:password:{id} (1 hour)
  C->>R: job statement.parse (via outbox)
  A->>R: read job, GET password
  A->>S: get PDF
  A->>A: page texts, layout parser or model, mask
  A->>C: POST /internal/statements/{id}/parsed
  C->>C: categorise, insert spends, notify STATEMENT_READY
  A->>S: delete PDF
  A->>C: POST /internal/statements/{id}/file-deleted
  C->>R: job finished: DEL password
  U->>W: open /statements/{id}
  W->>C: GET statement and report
  C->>C: replay debits on every wallet card (engine)
```

## A. Upload and job

- Tables (V8):
  - `statement(id, user_id, wallet_card_id, status parsing|ready|failed, file_sha256, object_key, job_id, layout, needs_check, period_start, period_end, error, file_deleted_at, parsed_at, created_at)`, `UNIQUE (user_id, file_sha256)`.
  - `statement_txn(statement_id, line, txn_date, description (masked), merchant_norm, amount, kind debit|credit, category, category_source dictionary|admin|llm|unknown|user, international, spend_id)`, `UNIQUE (statement_id, line)`.
  - `merchant_suggestion` for corrections waiting for review; `spend.source` (`manual` or `statement`).
  - `job_type_check` now allows `statement.parse` (challenge C1).
- Checks: the file starts with `%PDF-`, at most 10 MB (multipart limit 10 MB file, 11 MB request), the card is in the user's wallet, password at most 100 characters.
- Same file again: returns the existing statement with 200; a failed one is replaced (D4).
- Job payload: `{statement_id, wallet_card_id, object_key, has_password}`, idempotency key `statement:{user}:{sha}:{id}`. The password itself is only in Redis (D2).
- `S3StatementStore` creates the bucket if missing and sets a 1-day lifecycle rule on `statements/` (D3). Tests use `MemoryStatementStore`.

## B. Parse (ai-service)

`StatementHandler.__call__` is the whole job:

```python
try:
    locked = bool(payload.get("has_password"))
    parsed = await self._parse(job["id"], statement_id, key, locked)
    result = await self._core.post_statement_parsed(statement_id, parsed.body())
except StatementProblem as e:
    await self._core.statement_failed(statement_id, str(e))
    await self._delete(statement_id, key)
    raise
except PermanentError:
    await self._delete(statement_id, key)
    raise
await self._delete(statement_id, key)
```

- `_parse`: password from Redis (missing means it expired: "kept for an hour only"), file must still exist ("kept for a day only"), `page_texts` (pdfplumber; wrong or missing password, not a PDF, more than 30 pages, no text all become messages for the user), then each layout parser, then the model fallback, then "no transactions" if empty.
- A `RetryableError` (core-api or the store down) is not caught: the file stays and core-api schedules a retry.
- `layouts/demo_bank.py` (fictional): recognises "DEMO BANK" + "Credit Card Statement", reads the name and address lines from the header for masking, the period line, and rows with `^(\d{2} [A-Z][a-z]{2} \d{4}) (.+?) (amount)( Cr)?$`.
- `llm_reader.py` (unknown layouts): masks first (`prepare`), wraps the text in `<statement_document>`, calls the `statement` task (Haiku 5.5, effort low) with a JSON schema, re-checks every row, flags `needs_check`, logs the call. In mock mode it answers only from `fixtures/llm/statement/` and there is deliberately no `default.json`, so unknown layouts fail as "not supported yet". In live mode a $1 all-time cap is checked first (D7).

## C. Masking

```python
out = _EMAIL.sub(EMAIL, out)
out = _UPI.sub(UPI, out)
out = _CARD.sub(lambda m: CARD if _looks_like_card(m.group(0)) else m.group(0), out)
out = _PHONE.sub(PHONE, out)
```

Address lines from the header go first (exact text), then emails, UPI ids, card numbers (12 to 19 characters, full or with X/*), Indian mobiles, then the holder's name whole and word by word. Amounts, dates and merchant names stay. For the model, any line holding a 6-digit PIN code is replaced whole by `[ADDRESS]`.

## D. Store, categorise, correct

- `parsed` validates (line unique, date, description, amount above 0 with two decimals at most and up to ₹1 crore, kind), then for each row runs F5's `MerchantCategoriser` on the masked text, inserts a spend for debits within the spend window (`source 'statement'`, channel `offline`), stores the row, marks the statement ready and sends a `STATEMENT_READY` notification linking `/statements/{id}`. Repeating it changes nothing.
- `failed(message)` stores the message for the user; when the job ends with no message, core-api uses "This statement could not be read. Try uploading it again later." (D9).
- `PATCH .../transactions/{txnId}` sets the category (`user`), moves the spend, adds a `merchant_suggestion` (D11).

## E. Report

For the card used and each verified wallet card, the debits are replayed with `Simulator.afterRecorded` from the day before the first debit, so caps and milestones count. For each purchase the best card is the one earning most; the report sums earned, best possible and the gap, groups by category (sorted by gap) and gives each card's total. Before parsing, or if the card's rules are not verified, it returns a `message` instead.

## F. Web

- `/statements`: intro, upload form (card, PDF, password with "kept for one hour" note), and a ledger of statements with period and status ("Reading...", "12 transactions, please check them", or the failure message in `loss`).
- `/statements/{id}`: hero = the gap; earned (proof link to the card's terms), best possible and spent below; caution notice for model-read statements; category ledger; card totals; transactions with a category select that saves on change.
- `userCore` sends `FormData` as multipart; upload limits raised to 11 MB in `next.config.ts` (D12).

## Worked example (from `StatementsIT`)

Wallet: Demo Bank Gold (used) and Demo Cashback. Statement: Starbucks ₹1,500 (dining), a hardware store ₹10,000 (unknown, so other), a ₹200 refund.

- Gold: Starbucks is 10 full ₹150 blocks x 4 = 40 base + 160 dining bonus = 200 points x ₹0.20 = ₹40.00. Hardware: 66 blocks x 4 = 264 points = ₹52.80. Earned ₹92.80.
- Cashback counts 1 point per ₹100 of the cycle total: ₹1,500 gives 15 points (₹15), then ₹11,500 gives 115 (so ₹100 for the second purchase). Total ₹115.
- Best per purchase: ₹40 (Gold) + ₹100 (Cashback) = ₹140.00, so the gap is ₹47.20, all in "other", best card Demo Cashback. The refund earns nothing.
- Summary: "Demo Bank Gold earned ₹92.80. Using your best card for each purchase would have earned ₹140.00, ₹47.20 more."

## How it is tested

- core-api `StatementsIT` (6): upload stores and queues with the password only in Redis; checks and privacy; parsed rows become spends and a notification; failures show the message and allow a re-upload; corrections; the report figures above.
- ai-service `tests/test_statements.py` (18): synthetic PDFs from fpdf2 (plain, encrypted, blank, 31 pages, not a PDF); masking leaves no original value; Demo Bank rows, credits and international; the mock model fallback and its missing recording; the budget stop; the whole job with a fake core-api, including a retry keeping the file.
- web: `lib/statements.test.ts` (3), `e2e/statements.spec.ts` (2) against the mock core, screenshots at 360 and 1280 in light and dark.

## Interview questions

1. Why is the PDF password in Redis and not in the job? (Job payloads are stored in Postgres; Redis expires the key on its own.)
2. How do you make sure no personal data reaches the model? (Mask in the parser, by header label and by pattern, then mask each row again; fixture tests assert no original value survives.)
3. What stops a model fallback from making up transactions in development? (Mock mode answers only from match-specific recordings, with no default.)
4. Why replay statement spends through the engine instead of multiplying amounts by a rate? (Caps, milestones and cycle-total rules like Demo Cashback's only show up in a replay.)
5. What happens if core-api is down when the worker finishes parsing? (A retryable error: the file is kept, core-api retries the job, and posting parsed rows again is idempotent.)

## Local revision

Statement masking also covers grouped phone numbers and address case differences. Local model responses are validated before use.

See the [decisions](../decisions/F3-local-quality.md) and [verification notes](../challenges/F3-local-quality.md).
