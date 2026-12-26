# F7 Statements and missed rewards: decisions

Written while building F7 on 2026-12-20, stacked on the LLM mock switch (F2 D41 to D43). No real bank statement was used: the only layout is the fictional Demo Bank, and the model fallback answers from a hand-written recording in `LLM_MODE=mock`. Nothing here costs money. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **Only the fictional Demo Bank layout has a parser (D5).** Amex, ICICI, HSBC and HDFC parsers need real statements to copy the layout from; send redacted samples (or describe the columns) and each becomes one file in `ai-service/app/statements/layouts/`. Until then every real statement goes to the model fallback, which in mock mode answers "cannot read this bank's layout yet".
2. **The PDF password sits in Redis for one hour (D2), not in the job payload** as the roadmap said, because job payloads are stored in Postgres.
3. **Spends from a statement are not checked against spends typed in by hand (D8).** If the user recorded a purchase by hand and then uploads the statement, it counts twice in targets and the advisor.
4. **Statement spends are recorded as "offline" (D8)** because a statement does not say online or offline. Cards with online-only bonuses will show lower figures than the user may have earned.
5. **The model fallback has its own all-time cap of $1 (D7),** `LLM_STATEMENT_BUDGET_USD`, separate from the $5 extraction cap. It only matters with `LLM_MODE=live`.
6. **The bucket lifecycle rule replaces any other rule on the bucket (D3).** Nothing else sets one today.

## Conventions followed

- The model only copies rows; every rupee in the report is the engine's (`Simulator.afterRecorded`).
- Statement text is data: wrapped in `<statement_document>` tags, never in the system prompt.
- Personal data is masked in the parser, before core-api or the model sees any text.
- Tests use synthetic PDFs built with fpdf2 and the fictional Demo Bank only.

### D1. Upload goes to core-api, parsing to the AI service through the job queue

- **Area:** backend
- **Decision:** `POST /api/v1/me/statements` (multipart: `file`, `wallet_card_id`, `password`) checks the file, stores it at `statements/{id}.pdf` in the object store and queues `statement.parse`. The worker parses and posts back to `/internal/statements/{id}/parsed`, `/failed` and `/file-deleted`.
- **Why:** core-api owns the database and the user's session (CLAUDE.md); slow work goes through the Redis queue, with retries decided by core-api (F2 D6).
- **Alternatives considered:**
  1. Upload straight to the AI service. Not chosen: it would need its own auth and database writes.
  2. Parse inside the upload request. Not chosen: a 30-page PDF or a model call can take longer than a request should, and a retry would need a new upload.
- **Revisit if:** parsing becomes fast and local-only, then a synchronous path could skip the queue.

### D2. The password is kept in Redis for one hour, never in Postgres

- **Area:** backend, security
- **Decision:** the password goes to Redis key `statement:password:{id}` with a 1-hour TTL. The job payload only says `has_password: true`. The key is deleted when the job finishes, whatever the outcome. The worker reads it with GET and never logs it.
- **Why:** job payloads are stored in the `job` table and shown on the admin jobs page, so "only in the job payload" (roadmap F7-S1) would have stored it. Redis is already there, is memory-first and expires keys on its own.
- **Alternatives considered:**
  1. Put it in the job payload. Not chosen: it would sit in Postgres and its backups.
  2. Encrypt it in the payload. Not chosen: needs a key to manage, and the ciphertext would still outlive the job.
  3. Ask the user to remove the password before uploading. Not chosen: most Indian card statements are locked and users cannot easily unlock them.
- **Revisit if:** Redis is ever persisted to disk with long retention.

### D3. The PDF is deleted after parsing, with a one-day lifecycle rule as a backstop

- **Area:** backend, infra
- **Decision:** the worker deletes the PDF when parsing ends, successfully or with a permanent failure, then calls `/file-deleted`, which sets `file_deleted_at`. The bucket also has a lifecycle rule expiring `statements/` after 1 day. A retryable failure keeps the file for the retry.
- **Why:** the roadmap asks for deletion when parsing ends and a record that it happened; the rule covers a worker that crashes before deleting.
- **Alternatives considered:**
  1. Lifecycle rule only. Not chosen: the file would stay up to a day after it was read.
  2. Delete in core-api when the job finishes. Not chosen: core-api would need the S3 client for one more call and could race the worker.
- **Revisit if:** another feature needs its own lifecycle rule (the call replaces the bucket's rules; merge them then).

### D4. The same file uploaded again returns the existing statement

- **Area:** backend, database
- **Decision:** `UNIQUE (user_id, file_sha256)`. A second upload of a parsing or ready statement returns it with 200; a failed one is deleted and uploaded again (so a wrong password can be corrected).
- **Why:** idempotent uploads, as the roadmap asks, without blocking a retry after a fixable failure.
- **Alternatives considered:**
  1. Always create a new statement. Not chosen: duplicate spends.
  2. Refuse the second upload with 409. Not chosen: the user only wants to see the statement.

### D5. One parser per bank layout, tried before the model

- **Area:** AI service
- **Decision:** `app/statements/layouts/<bank>.py` exposes `parse(pages) -> ParsedStatement | None`; `None` means "not my layout". The handler tries each in `PARSERS`, then the model fallback. Only the fictional Demo Bank exists: header lines, then rows `DD Mon YYYY DESCRIPTION 1,234.56`, `Cr` for credits, `FOREX` or a currency code for international.
- **Why:** a regex parser is free, exact and testable; the model is only for layouts nobody has written a parser for.
- **Alternatives considered:**
  1. Model for every statement. Not chosen: costs money per upload and needs a person to check each.
  2. A table-extraction library guessing columns. Not chosen: bank PDFs are inconsistent and the result still needs per-bank rules.
- **Revisit if:** real redacted samples arrive (assumption 1).

### D6. Masking happens in the parser, by label and by pattern

- **Area:** AI service, security
- **Decision:** `masking.mask(text, names, address_lines)` replaces the header's name (whole and by word), address lines, card numbers (12 to 19 characters, digits or X/*), Indian mobile numbers, emails and UPI ids with `[NAME]`, `[ADDRESS]`, `[CARD]`, `[PHONE]`, `[EMAIL]`, `[UPI]`. For the model fallback, names are found by label ("Name:", "Card holder:", "Dear") and any line with a PIN code is dropped whole.
- **Why:** F7-S3: no original value may leave the parser. Transaction descriptions often carry UPI ids and names.
- **Alternatives considered:**
  1. Mask in core-api. Not chosen: the text would already have left the parser, and the model call happens before core-api sees anything.
  2. A named-entity model. Not chosen: extra dependency, misses Indian names, and still needs the patterns.
- **Revisit if:** a real layout shows personal data the patterns miss; add a fixture test for it first.

### D7. Model fallback: cheapest model, strict schema, rows checked again, flagged "please check"

- **Area:** AI service, LLM
- **Decision:** `LlmStatementReader` sends the masked text to the `statement` task in `models.yaml` (Claude Haiku 5.5, effort low) with a JSON schema of rows. Each row is re-checked in code (ISO date, amount above 0 with at most 2 decimals) and its description masked again; a bad row is left out. The statement is marked `needs_check`. In live mode an all-time cap (`LLM_STATEMENT_BUDGET_USD`, default $1) is checked against the logged total plus the worst case before the call. Every call is logged under purpose `statement`.
- **Why:** CLAUDE.md: cheapest capable model for routine work, structured output validated before storing, budgets that cannot be exceeded.
- **Alternatives considered:**
  1. Sonnet, like extraction. Not chosen: copying rows is simple, and statements are per user, not one-off.
  2. No fallback until parsers exist. Not chosen: the roadmap asks for it; mock mode keeps it free.
- **Revisit if:** live use shows Haiku misreading rows.

### D8. Debits within the spend window become spends, as "offline"

- **Area:** backend, database
- **Decision:** each debit dated within `SpendService.KEEP_DAYS` and not in the future is inserted into `spend` with `source = 'statement'`, `channel = 'offline'` and the masked merchant. Credits are stored on the statement only and never earn.
- **Why:** targets, the advisor and verdicts then use real statement spending with no new code.
- **Alternatives considered:**
  1. Keep statement transactions separate from spends. Not chosen: every planning feature would need a second source.
  2. Guess the channel from the description. Not chosen: unreliable, and it changes the rupees shown.
- **Revisit if:** users record spends by hand and upload statements for the same month (assumption 3).

### D9. Only messages written for the user reach the user

- **Area:** backend, AI service
- **Decision:** the worker sends a fixed message (`app/statements/errors.py`, for example "The PDF password is wrong. Upload the statement again with the right password.") to `/failed` before failing the job. Any other failure shows core-api's generic message.
- **Why:** a stack trace or a core-api error must never be shown to a user, but a wrong password must be.
- **Alternatives considered:**
  1. Show the job's error text. Not chosen: it holds internal detail.
  2. Always the generic message. Not chosen: the user cannot fix what they are not told.

### D10. The report replays the statement through every wallet card

- **Area:** backend, engine
- **Decision:** `StatementReport` replays the statement's debits in date order with `Simulator.afterRecorded`, starting the day before the first debit, for the card used and for every other verified wallet card. Per purchase the best card is the one that earns most; the report gives earned, best possible, the gap, the gap by category (sorted by gap) and each card's total.
- **Why:** F7-S5, and replaying from recorded state counts caps and milestones the way the bank would.
- **Alternatives considered:**
  1. Evaluate each purchase on its own. Not chosen: caps would never bite.
  2. Ask the model to compare. Not chosen: the LLM never produces a reward number.

### D11. Corrections change the transaction and its spend, and suggest the merchant

- **Area:** backend, database
- **Decision:** `PATCH /api/v1/me/statements/{id}/transactions/{txnId}` sets the category with source `user`, moves the linked spend to it, and adds a `merchant_suggestion` row for the shared dictionary to be reviewed.
- **Why:** F7-S4: the fix applies to the user at once; the shared cache changes only after review.

### D12. The web sends the upload through a server action, with an 11 MB limit

- **Area:** frontend
- **Decision:** `uploadStatement(form)` forwards the multipart body with the user's token (`userCore` now sends `FormData` as multipart). `next.config.ts` raises `serverActions.bodySizeLimit` and `proxyClientMaxBodySize` to 11 MB.
- **Why:** the token stays server-side, as on every other page; Next's 1 MB default would refuse most statements.
- **Alternatives considered:**
  1. Post from the browser to core-api. Not chosen: the browser would need the access token.
  2. A route handler. Not chosen: same limits to raise, and the rest of the app uses server actions.

### D13. The statement page's hero is the gap

- **Area:** frontend
- **Decision:** the hero figure is the rupee gap ("more with the best card for each purchase"), with "This card earned" (proof-linked to the card's terms), "Best possible" and "Spent" below; then the category ledger, card totals and transactions with a category select. A model-read statement shows a caution notice.
- **Why:** the gap is the one number the user came for; the pointproof-ui skill puts one hero per screen.
- **Alternatives considered:**
  1. Earned as the hero. Not chosen: it hides what was missed.
  2. A chart by category. Not chosen: three to ten ledger rows read faster and need no colours.
