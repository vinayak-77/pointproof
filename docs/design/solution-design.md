# PointProof: Solution Design

Author: Vinayak Arora · December 2026

How PointProof is built: two services (Java core, Python AI), one Postgres, a Redis job queue, and an LLM that only reads and explains while deterministic code does every calculation. Scope is in the [README](https://github.com/vinayak-77/pointproof).

## Goals and quality targets

The design optimises for three things in this order: answers that are provably correct, a hard $10 a month running cost, and code a reviewer can read in an interview.

| Area | Target |
| --- | --- |
| Correctness | 100% of reward figures come from the engine; every figure links to a stored source quote |
| Extraction quality | At least 95% field accuracy on hand-checked cards before a card goes live; every rule human-reviewed |
| Chat latency | First streamed token under 2 s; full answer under 6 s for a single-purchase question |
| Cost | Under $10 a month total; AI features degrade before the cap is reached |
| Privacy | No card numbers stored; raw statements deleted within 24 h; personal data masked before any LLM call |
| Availability | Single-server deployment; daily backups; no uptime promise during beta |
| Scale | Up to about 1,000 users and 30 cards without redesign |

These targets are starting points to confirm during the beta, not measured results.

**Non-goals:** bank account linking, SMS or email reading, payments, card applications, affiliate revenue, native mobile apps, multi-region hosting.

## Architecture

Two services split by kind of work: the Java core is the system of record and does all maths; the Python AI service does everything that needs a model. Clients only ever talk to the core API.

```mermaid
flowchart LR
  subgraph Clients
    WEB[Web app<br/>Next.js]
  end
  subgraph Services
    CORE[Core API<br/>Java 21, Spring Boot<br/>rewards engine]
    AI[AI service<br/>Python, FastAPI<br/>agent, extraction, statements]
  end
  subgraph Stores
    PG[(Postgres + pgvector)]
    RD[(Redis<br/>Streams, limits)]
    S3[(RustFS<br/>raw documents)]
  end
  subgraph External
    LLM[Claude API]
    BANKS[Bank T&C pages]
    MAIL[Email provider]
  end
  WEB --> CORE
  CORE --> PG
  CORE --> RD
  CORE --> S3
  CORE -- agent turn, SSE --> AI
  RD -- jobs --> AI
  AI -- internal API --> CORE
  AI --> LLM
  AI --> BANKS
  AI --> S3
  CORE --> MAIL
```

The AI service never writes to the database directly. It reads and writes through the core API's internal endpoints and the job queue, so data rules live in one place.

| Component | Owns | Does not own |
| --- | --- | --- |
| Core API (Java 21, Spring Boot) | Users and auth, wallets, cards, versioned rule sets, rewards engine, spends, review queue, schedulers, notifications, sign-in code emails, DB migrations | Any LLM call |
| AI service (Python 3.12, FastAPI) | Chat agent loop, terms fetching and extraction, statement parsing and masking, merchant categorisation, change summaries, embeddings | Persistent state, reward maths |
| Web (Next.js, TypeScript) | UI: wallet, chat, card pages, statement upload, alerts, admin review screens | Business logic |
| Postgres + pgvector | All durable data, including job status and LLM call log |  |
| Redis | Job queue (Streams), rate limits, spend counters, short-lived caches | Anything that must survive a restart |
| RustFS (compose service `object-store`) | Raw documents and uploaded statements, behind an S3 API so a cloud bucket can replace it. Replaced MinIO, whose image is no longer published (F0 D1). Clients use path-style addressing |  |

## Data model

Rules are stored as versioned, schema-validated JSON documents, and everything a user sees points back to a rule version and a source quote. Relational tables hold identity and history; JSONB holds the rule detail that varies by card.

| Table | Key columns | Notes |
| --- | --- | --- |
| `app_user` | id, email, display\_name, locale (en; hi after launch), created\_at, deleted\_at | Soft delete, then hard purge after 7 days |
| `card` | id, issuer, name, network, variant, status (active, discontinued) | One row per product, not per user |
| `wallet_card` | user\_id, card\_id, nickname, added\_at | No card numbers, ever |
| `source_document` | id, card\_id, url, kind (html, pdf), sha256, fetched\_at, object\_key | Raw file in RustFS under its hash |
| `rule_set` | id, card\_id, version, status (draft, in\_review, published, superseded), rules JSONB, schema\_version, created\_from\_job | Unique (card\_id, version); one published per card |
| `rule_source` | rule\_set\_id, rule\_key, source\_document\_id, quote, char\_start, char\_end | Citation for every rule |
| `review_item` | id, rule\_set\_id, rule\_key, issue (low\_confidence, quote\_mismatch, changed), status, reviewer, decided\_at | Admin review queue |
| `spend` | id, user\_id, card\_id, txn\_date, amount\_paise, merchant\_raw, merchant\_norm, category, source (statement, manual) | Masked data only |
| `merchant_category` | merchant\_norm, category, method (dictionary, llm, manual), confidence | Shared cache across users |
| `points_balance` | user\_id, card\_id, points, expires\_on | Entered by the user |
| `job` | id, type, idempotency\_key, status, attempts, payload, result, error | Unique idempotency\_key |
| `llm_call` | id, job\_id, purpose, model, input\_tokens, output\_tokens, cost\_usd\_micros, latency\_ms, cache\_hit | Feeds the budget guard |
| `term_chunk` | id, source\_document\_id, section, text, embedding vector | For terms search in chat |

**Rule schema.** `schema/reward-rules.schema.json` is the contract between the services. Java validates it with a JSON Schema library before saving; Python generates Pydantic models from it for structured outputs. Every rule has a `key` that `rule_source` points at.

The schema is generic. A bank can only write reward rules about what a card transaction tells it (amount, merchant, category or MCC, date, channel, domestic or international) and about totals over time, and it can only pay out points, cashback, vouchers or benefits. So every card is composed from four building blocks, and a new card is new data, never a new field:

| Block | Answers | Fields |
| --- | --- | --- |
| **Condition** (`when`) | Which spends count? | `categories`, `merchants`, `channels`, `international`, `min_amount`; fields are ANDed; one level of `any` and `not` |
| **Earn** | How much do they earn? | base `earn` (points per amount or percent, rounding, minimum transaction); `accelerators` (a condition plus a multiplier or percent) |
| **Cap** | Up to what limit? | `limit` in the card's unit, reset `period`, `applies_to` bonus only or total; linked to an accelerator, scoped by its own condition, or global |
| **Milestone** | What extra for spending a lot? | `spend_threshold` per period or card setup window; reward is a bonus, a voucher or a benefit |

Exclusions reuse the condition block and say whether they remove spend from earn, milestones or both. A clause the blocks cannot express (a portal offer, a lounge rule) is stored in `not_modelled` with its quote, shown as "not calculated" and never computed. A genuinely new mechanic is a planned `schema_version` change. The real-card check behind this design is in [`docs/superpowers/specs/2026-12-13-schema-real-card-check.md`](../superpowers/specs/2026-12-13-schema-real-card-check.md), and the reasoning is in `docs/decisions/F1-rewards-engine.md`.

Example for a fictional card:

```json
{
  "schema_version": 2,
  "card": "demo-bank-gold",
  "version": 3,
  "currency": "INR",
  "reward_unit": "points",
  "earn": { "key": "base", "type": "points_per_amount", "points": 4, "per_amount": 150, "rounding": "floor_per_txn" },
  "accelerators": [
    { "key": "dining-5x", "when": { "categories": ["dining"] }, "earn": { "type": "multiplier", "factor": 5 }, "cap": "dining-cap" },
    { "key": "partner-10x", "when": { "merchants": ["demo-style", "demo-mart"] }, "earn": { "type": "multiplier", "factor": 10 }, "cap": "partner-cap" }
  ],
  "caps": [
    { "key": "dining-cap", "limit": 2500, "period": "statement_cycle", "applies_to": "bonus_only" },
    { "key": "partner-cap", "limit": 3000, "period": "calendar_month", "applies_to": "bonus_only" }
  ],
  "exclusions": [
    { "key": "no-fuel", "when": { "categories": ["fuel", "rent", "wallet_load"] } },
    { "key": "emi-no-milestones", "when": { "categories": ["emi"] }, "excludes_from": ["milestones"] }
  ],
  "milestones": [
    { "key": "annual-5l", "spend_threshold": 500000, "period": "card_year", "reward": { "type": "bonus", "amount": 10000 } },
    { "key": "quarter-1-5l", "spend_threshold": 150000, "period": "calendar_quarter", "reward": { "type": "voucher", "value": 1500, "description": "Demo Travel voucher" } },
    { "key": "welcome", "spend_threshold": 50000, "period": "card_setup_window", "window_days": 90, "reward": { "type": "benefit", "description": "Demo Lounge membership for one year" } }
  ],
  "redemption": [
    { "key": "cash", "type": "statement_credit", "value_per_point": 0.20 },
    { "key": "flights", "type": "partner_portal", "value_per_point": 0.50, "max_share_of_booking": 0.7 }
  ],
  "fees": { "key": "fees", "annual_fee": 2500, "waiver_spend": 300000 },
  "points_validity_months": 24
}
```

A cashback card sets `reward_unit` to `cashback`, uses `percent` earn and writes cap limits and bonuses in rupees (see `schema/examples/demo-percent-back.json`).

Money is stored as integer paise in tables and as BigDecimal rupees in the engine. Rule versions are immutable: a correction creates version n+1 and marks n superseded.

## Rewards engine

The engine is a pure Java library inside `core-api`: no Spring, no database, no clock. It takes a published rule set, a purchase and the spend state for the period, and returns a fully explained result. Everything else (chat, statements, radar, advisor) is a caller of this one function.

```java
RewardResult evaluate(RuleSet rules, Purchase purchase, PeriodState state);
// Purchase:     category, merchantNorm, amount (BigDecimal), date, channel (online, offline, upi), international
// PeriodState:  units used per cap key, spend per milestone key, cycle spend, card open date
// RewardResult: earned units (points, or paise of cashback), value per redemption, appliedRules[],
//               capsHit[], milestonesReached[], newState, explanation[]
```

Evaluation order for one purchase:

1. **Earn exclusions.** If an exclusion that removes spend from earn matches, earn is zero with the exclusion as the reason (milestones may still count it).
2. **Base earn.** Below the minimum transaction amount, nothing. Otherwise points = floor(amount / per\_amount) × points, or cashback = floor(amount × percent) paise, per transaction or on the cycle total as the card says.
3. **Accelerators.** Of the accelerators whose condition matches, pick the one with the largest bonus (cards rarely stack them): a multiplier gives base × (factor − 1); a percent gives its own rate minus base.
4. **Caps.** First the chosen accelerator's linked cap, then every other cap whose condition matches (none means global). Clip the bonus, or the total, to the headroom left in `PeriodState`; record which caps were hit.
5. **Milestones.** Unless the spend is excluded from milestones, add it to each milestone counter (card setup windows only inside the window). A crossed threshold pays its bonus once, or reports its voucher or benefit.
6. **Value.** Convert points to rupees for each redemption type; the default shown is the user's chosen redemption, else statement credit. Cashback is already rupees.
7. **Explain.** Return each step with its rule key, so the caller can attach the source quote.

**Best card for a purchase.** Run `evaluate` once per card in the wallet with that user's current period state, rank by rupee value, and break ties by remaining cap headroom. The response always includes the runner-up and the reason the winner won (for example "Card B hits its dining cap at ₹2,500").

**Replays.** Missed-rewards, devaluation impact and the new card advisor all replay a list of purchases in date order through `evaluate`, carrying `newState` forward, so caps and milestones behave exactly as they would in real life.

**Money and precision.** BigDecimal with explicit rounding at the points the card terms specify. Points are whole numbers unless a card says otherwise. Property-based tests (jqwik) check invariants such as "never earns on excluded categories" and "never exceeds a cap".

## Card knowledge pipeline

The pipeline turns a bank's public terms into a published, cited rule version. It runs as queued jobs in the AI service, and only a person can publish.

```mermaid
flowchart LR
  F[1. Fetch] --> H{2. Hash changed?}
  H -- no --> X[Stop, no cost]
  H -- yes --> N[3. Normalise and chunk]
  N --> E[4. Extract with LLM]
  E --> V[5. Validate<br/>schema, quotes, sanity]
  V --> R[6. Human review]
  R --> G[7. Golden tests and publish]
```

1. **Fetch.** One `terms.fetch` job per registered URL (`card_source`; only allow-listed issuer domains). `httpx` with a descriptive user agent, robots rules checked on every hop, one request at a time per bank domain, https only, redirects only within the bank's own domain, 15 MB limit. PDFs and HTML both supported.
2. **Change check.** SHA-256 of the raw bytes, compared by core API with the URL's latest `source_document`. Same hash means no new row and no LLM cost. New raw files go to RustFS under `raw/{sha256}`. When the last fetch of a `refresh` finishes, core queues one extract job for the card's latest documents (or reuses the job for the same documents).
3. **Normalise.** `pdfplumber` for PDFs (with `[page N]` markers), `trafilatura` for HTML (Markdown headings, bold markers removed). The text is stored in core before extraction, so the model, the quote check and the reviewer read the same characters. Chunking and local embeddings for chat search come with the chat feature, not F2 (F2 D9).
4. **Extract.** One structured-output call per card with the relevant sections, using the Pydantic model generated from the rule schema. The prompt requires a verbatim quote for every rule and "unknown" instead of a guess. Results are cached by document hashes, prompt version and model. Every call is logged in `llm_call` with its cost, and a call is refused if the all-time extraction spend plus its worst case would pass the $5 limit (F2 D11, D28).
5. **Validate.** Three checks in code: the JSON matches the schema; every quote appears verbatim in the source text (catches invented rules); sanity rules (a multiplier between 1 and 20, a percent at most 25, caps positive, no category both excluded and accelerated).
6. **Human review.** Every rule is a `review_item` and shows its quote highlighted in the source (admin pages in `web/`, Basic auth until accounts arrive). Failed checks arrive flagged and block approval of that rule. The reviewer approves, edits (which re-validates and reopens only the changed rules) or rejects; every action is a `review_event`.
7. **Golden tests and publish.** At least 3 `golden_example` rows per card, worked out from the terms (for the example card above, "₹1,500 at a restaurant earns 200 points"), run through the engine before the version is published. The previous version is marked superseded in the same transaction; a partial unique index keeps one published version per card.

## Chat agent

The chat agent is a tool-using loop we host ourselves in the AI service (Claude Messages API, manual loop), so we control tool budgets, logging and the final grounding check. The model decides which tools to call; the tools do all lookups and maths.

**Request path.** Web app → core API `POST /chat` (auth, rate limit, budget check) → AI service `POST /agent/turn` with user id and message → tool calls back to core API internal endpoints → answer streamed back over Server-Sent Events.

| Tool | Backed by | Returns |
| --- | --- | --- |
| `get_wallet` | core: wallet + preferred redemption | Cards the user holds |
| `classify_purchase` | merchant cache, dictionary, then cheap model | Category for a merchant or description |
| `recommend_card` | core: engine over every wallet card | Ranked cards, rupee values, caps hit, rule keys |
| `calculate_reward` | core: engine for one card | Points, value, explanation |
| `get_card_rules` | core: published rule set | Rules with source quotes and dates |
| `search_terms` | pgvector + Postgres full-text (hybrid) | Relevant terms passages with citations |
| `compare_new_card` | core: advisor replay | Net yearly value per card after fees |

**Grounding rules, enforced in code:**

- The system prompt tells the model to state numbers only from tool results and to cite rule keys.
- After the model answers, a checker extracts every number and rupee amount from the reply and confirms each one appears in that turn's tool results. Any mismatch triggers one regeneration; a second failure returns a templated answer built straight from the tool output.
- Citations are rendered by the app from rule keys, so the model cannot invent a link.
- Fetched and uploaded text is passed only inside tool results, marked as document content, never in the system prompt.

**Loop limits.** At most 4 tool rounds per turn and a token cap per turn. Conversation history is trimmed to the last 6 turns plus a short summary.

**Models.** The cheapest capable model (planned: Claude Haiku 5.5) for chat and categorisation; a stronger model for extraction. Model ids live in one config file so they can be swapped after evals. The stable system prompt and tool definitions are prompt-cached.

**Language.** English at launch. Hindi answers come after launch (the reply will use the user's language, detected per message; numbers and card names stay in English digits).

## Statements

Statement processing is parse-first, LLM-last: deterministic parsers handle known layouts, and the model only sees masked text when a parser cannot cope.

1. **Upload.** The web app sends the PDF to core API, which stores it in RustFS with a 24-hour expiry rule and queues a `statement.parse` job. Indian bank statements are usually password-protected; the password is passed in the job payload, held in memory only, and never logged or stored.
2. **Extract text.** `pikepdf` decrypts, `pdfplumber` reads tables and text.
3. **Parse.** One parser per issuer layout (6 issuers at beta) using table positions and regular expressions, producing date, description, amount, debit or credit. Unknown layouts fall back to the LLM on masked text with a strict transaction schema, flagged for the user to confirm.
4. **Mask.** Before anything leaves the parser: card numbers, the user's name, phone numbers, emails and address lines are replaced with tokens. Masking is unit-tested with fixtures from every supported layout.
5. **Normalise merchants.** Strip payment-gateway prefixes, city names and reference numbers ("PAYU\*SWIGGY BANGALORE 12345" becomes "swiggy").
6. **Categorise.** Shared cache first, then a curated dictionary of common Indian merchants, then one batched cheap-model call for the rest. Results are written back to the cache, so cost falls as users grow. Users can correct a category, which overrides the cache for them and is reviewed for everyone.
7. **Store and delete.** Masked spends go to the `spend` table; the raw PDF is deleted when parsing ends (the 24-hour rule is a backstop).
8. **Missed rewards.** Core API replays the statement's spends through the engine for the card actually used and for every other wallet card, then reports earned, best possible, and the gap per category.

## Devaluation radar, expiry reminders and new card advisor

All three are scheduled or on-demand replays through the same engine, so they need almost no new logic.

**Devaluation radar.**

1. A daily job in core API (Spring `@Scheduled`, guarded by ShedLock so only one instance runs it) queues a `terms.refresh` job per source URL, spread through the night.
2. The AI service fetches each document. An unchanged hash ends the job at no cost.
3. On a change, a section-level diff (`difflib` on normalised text) finds the changed passages. Only those passages go to the model, which classifies the change (earn rate, cap, exclusion, fee, cosmetic) and re-extracts the affected rules.
4. A draft rule version enters the review queue tagged "changed". Cosmetic changes are auto-closed after review.
5. On publish, core API replays each affected user's last 90 days of spends (or their spend profile if no statements) under the old and new versions and computes the yearly rupee impact.
6. Users whose impact passes a threshold (default ₹100 a year) get an in-app notification: what changed, the quote, the effective date, and the impact.

**Notifications.** At launch every alert (devaluation, expiry, milestone, renewal verdict, statement ready) is a row in a `notification` table shown in the web app's Notifications tab, with a dedupe key so a scheduled job can never alert twice. Email and phone push come after launch.

**Card change history.** Each published rule-set version keeps its change summary and the old and new quotes of changed rules; the public card page lists them by date.

**Points expiry reminders.** Users enter balances and expiry dates. A daily job sends reminders at 60, 30 and 7 days, each with the best redemption value from the rule set.

**New card advisor.** Builds a yearly spend profile from statements (or a short questionnaire), replays it through every published card, subtracts fees net of waivers, and ranks cards by net yearly value against the user's current best card. The chat agent uses the same endpoint through `compare_new_card`.

**Milestone and fee waiver tracker.** Uses the wallet card's anniversary to define the card year, sums eligible recorded spend per milestone and waiver, and asks the engine what the remaining spend is worth on this card against the user's next best card.

**Keep, downgrade or cancel verdict.** 45 days before a card's anniversary, replays the user's spend profile to price three options: keep (rewards minus fee, fee waived if projected spend meets the waiver), downgrade (each lower-fee card from the same issuer) and cancel (value lost when spends move to the next best wallet cards). All three figures are shown with citations.

## APIs and async jobs

Fast, user-facing work is synchronous HTTP; anything that can take more than a couple of seconds or call a model in bulk is a queued job with a status the UI polls.

**Public API (core, `/api/v1`, OpenAPI documented)**

| Endpoint | Purpose |
| --- | --- |
| `GET /cards`, `GET /cards/{id}` | Card catalogue and published rules with sources |
| `GET/POST/DELETE /me/wallet` | Manage wallet cards |
| `POST /recommend` | Best card for merchant + amount (no LLM; used by the quick form) |
| `POST /chat` (SSE) | Chat turn, streamed |
| `POST /statements` | Upload statement, returns job id |
| `GET /jobs/{id}` | Job status and result link |
| `GET /me/missed-rewards?period=` | Missed-rewards report |
| `GET/POST /me/points` | Points balances and expiry dates |
| `GET /advisor` | New card ranking |
| `DELETE /me` | Delete account and all data |
| `/admin/review/**` | Review queue (admin role only) |

**Internal API (core, `/internal`, service token, private network only):** engine evaluation, wallet lookup, rule fetch, job result callbacks, rule draft submission. **AI service API:** `POST /agent/turn` (SSE) and `/health`; everything else it does arrives through the queue.

**Queue design.**

- **Transactional outbox.** Core API writes the `job` row and an outbox row in the same database transaction; a relay publishes outbox rows to a Redis Stream. A job is never lost or sent for work that was rolled back.
- **Consumers.** The AI service reads with a consumer group, one stream per job type, so slow extraction never blocks statement parsing.
- **Idempotency.** Every job has an `idempotency_key` with a unique constraint, for example `extract:{card_id}:{sha256 of the sorted document hashes}` or `statement:{user}:{file_sha256}`. A duplicate request returns the existing job. Result callbacks are upserts keyed by job id, so a redelivered message cannot double-write.
- **Retries.** Core API owns them (F2 D6): the worker reports a retryable or permanent failure, core waits 30s × 2^(n−1) and re-queues through the outbox, up to 5 attempts; then the job is `failed` and listed on the admin's Failed jobs page with a Retry button. Redis reclaim only covers a worker that crashed mid-job.
- **Ordering.** Not required across jobs. Within one user's statement processing, the job carries everything it needs, so no ordering is assumed.

## Security and privacy

The safest data is data we never hold, so the design avoids card numbers, bank logins and raw statements beyond a few minutes.

- **Sign-in.** Google sign-in and email one-time codes through Spring Security. Sessions are short-lived JWTs in secure, httpOnly, SameSite cookies with refresh rotation. No passwords stored.
- **Authorisation.** Every query is scoped by user id in the repository layer; admin endpoints need an admin role. Integration tests check that one user can never read another's data.
- **Service-to-service.** The AI service calls core API with a shared service token over the private Docker network; internal endpoints are not exposed through the reverse proxy.
- **Data at rest.** Postgres on an encrypted volume; RustFS bucket private with server-side encryption; backups encrypted before upload.
- **Personal data.** Masking before any LLM call (see Statements); spends hold masked merchant text only; account deletion removes all user rows and objects within 7 days, logged.
- **Prompt injection.** Bank pages and statements are treated as untrusted content: passed only in tool results, never in system prompts; the agent has no tool that writes data or sends messages; extracted rules must still pass quote checks and human review.
- **Abuse and cost.** Per-user and per-IP rate limits in Redis on chat and uploads; upload size and page limits; daily chat quota per user.
- **Secrets.** Environment variables from a git-ignored `.env` on the server; GitHub Actions secrets for CI; Dependabot and secret scanning on the public repo.
- **Legal.** Public pages only, robots rules respected, a clear "not financial advice" notice, and a privacy policy written to India's DPDP Act requirements, to be checked before public launch.

## LLM cost control and observability

Cost is controlled by design (avoid calls), by routing (cheap model where it is enough) and by a hard guard (stop before the cap).

| Lever | How |
| --- | --- |
| Avoid calls | Hash checks skip unchanged documents; `/recommend` answers simple "which card" questions with no LLM; merchant cache and dictionary handle most categorisation |
| Cache | Prompt caching of system prompt and tools; extraction results cached by document hash; categorisation cached per merchant |
| Route | One config file maps each purpose (chat, categorise, extract, summarise) to a model; cheapest capable model by default, upgraded only where evals show it is needed |
| Limit | Max tool rounds and tokens per chat turn; daily chat quota per user; batch categorisation in one call |
| Guard | Every call writes `llm_call` with cost; a Redis counter tracks month-to-date spend. At 70%: free-text chat limited to signed-in beta users. At 90%: chat switches to the no-LLM recommend form. At 100%: all LLM calls stop until the next month or a manual raise |

**Observability.**

- Structured JSON logs from both services with a shared request id passed through headers and job payloads.
- OpenTelemetry tracing across web → core → AI service → tools, exported to a free-tier backend or a local collector.
- An admin dashboard page (served by core API) showing month-to-date LLM cost by purpose, tokens, latency percentiles, cache hit rate, job failures and review queue size.
- Spring Boot Actuator health and metrics; uptime check from a free external monitor.

## Testing and evals

Deterministic code gets conventional tests; anything a model does gets an eval with a stored dataset and a score that CI can gate on.

| Layer | Tests |
| --- | --- |
| Rewards engine | Unit tests for every rule type and cap boundary; property-based invariants (jqwik); golden worked examples per card |
| Core API | Spring Boot slice tests; Testcontainers for Postgres, Redis and RustFS; authorisation tests across users; OpenAPI contract tests |
| AI service | pytest with recorded model responses (no live calls); masking fixtures per statement layout; parser tests per issuer |
| Contract | JSON Schema shared by both services; a CI step validates Pydantic models and Java DTOs against it |
| Web | Playwright smoke tests for sign-in, wallet, chat and upload |

| Eval | Dataset | Metric | Gate |
| --- | --- | --- | --- |
| Rule extraction | Hand-checked rule sets for the beta cards | Field-level precision and recall; quote match rate | No drop versus main |
| Chat | 100+ questions with expected card, rupee figure and citation | Correct card, exact figure, citation present, grounding check pass | No drop versus main |
| Categorisation | Labelled merchant strings | Accuracy | Agreed threshold after first run |
| Change detection | Saved old and new document versions | Changes caught, false alarms | Recall agreed after first run |

Evals that call a model run on pull requests that change prompts, the rule schema or model config, and nightly on main; they do not run on every push, to stay inside the budget. Deterministic tests run on every push. Results are stored per run so trends are visible.

## Deployment and operations

One small Linux server runs everything with Docker Compose. It is the cheapest setup that still looks like production, and every part can move to a managed service later without code changes.

- **Server.** One VM with about 4 GB RAM (free-tier or low-cost provider, picked during week 6). Containers: Caddy (reverse proxy, automatic HTTPS), core-api, ai-service, web, Postgres with pgvector, Redis, RustFS.
- **Images.** Built in GitHub Actions, pushed to GitHub Container Registry, tagged by commit.
- **CI/CD.** Pull request: build, unit and integration tests, lint, schema contract check, plus evals when prompts change. Merge to main: build images, then deploy over SSH with `docker compose pull && up -d`; Flyway migrations run on core-api start.
- **Environments.** Local (Docker Compose on the Mac) and production. A staging stack on the same VM is optional if memory allows.
- **Backups.** Nightly `pg_dump`, encrypted, uploaded to off-server object storage, kept 14 days; a restore drill once before public launch.
- **Config.** Twelve-factor: all settings from environment variables; model ids and budget thresholds in config, not code.
- **Runbook.** Documented steps for: budget cap reached, a bank site blocks fetching, a bad rule version published (roll back by publishing a copy of the last good version as a new version), and server restore.

## Key design decisions

| Decision | Chosen | Rejected | Why |
| --- | --- | --- | --- |
| Who calculates rewards | Deterministic Java engine | LLM reasoning over terms | Numbers must be exact, testable and explainable; models make arithmetic and cap mistakes |
| Service split | Java core + Python AI service | Single Python app | Shows backend depth; keeps all money logic in a typed, tested system of record; Python has the best AI libraries |
| Rule storage | Versioned JSONB validated by JSON Schema | Fully normalised rule tables | Card rules vary a lot; one schema shared by both services; versions are immutable snapshots |
| Grounding | Verbatim quote check + numeric check in code | Trusting the prompt | Turns "please cite" into something enforced and measurable |
| Agent loop | Self-hosted manual loop on the Messages API | Hosted agent platform or agent framework | Full control of tool budget, logging and the final grounding check; fewer moving parts; cheaper |
| Queue | Redis Streams + transactional outbox | Kafka, RabbitMQ, SQS | Redis is already needed for caching and limits; Kafka is too heavy for one small server; outbox prevents lost or phantom jobs |
| Search | pgvector + Postgres full-text, local embeddings | Hosted vector DB, paid embeddings | No extra service or cost; terms text is small |
| Statements | Per-issuer parsers, LLM fallback on masked text | LLM reads every statement | Cheaper, more accurate, and keeps personal data away from the model |
| Hosting | One VM with Docker Compose | Kubernetes or serverless | Fits the $10 budget; simple to operate; portable later |
| Scheduling | Spring `@Scheduled` + ShedLock | Separate cron service | Safe if the core API ever runs two instances; no extra component |

## Risks and open questions

| Risk | Effect | Mitigation |
| --- | --- | --- |
| Bank sites block automated fetching | Radar and refresh stall for that bank | Slow polite fetching; manual upload of a document as fallback; alert in admin |
| Terms are ambiguous or spread across many documents | Wrong or missing rules | Multiple source documents per card; "unknown" allowed; human review; user reports a wrong answer from any reply |
| Statement layouts change | Parsing fails | Parser tests per layout; LLM fallback flagged for user confirmation |
| Budget too tight once users grow | Chat degrades early | No-LLM recommend form always works; measure in beta and raise the cap if needed |
| 4 GB server too small for all containers plus local embeddings | Slow or crashing services | Measure memory in week 6; move web to a free static or edge host if needed |
| Privacy law details | Launch delay | Privacy review is a week 13 task |

**Open questions**

- [ ] Which hosting provider for the VM (decide by week 6)
- [ ] Which transactional email provider for sign-in codes (decide by week 4; change alerts by email come after launch)
- [ ] Final model per purpose after the first eval runs (week 4)
- [ ] Whether the web app is served from the VM or a separate free host
