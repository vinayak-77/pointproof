# PointProof roadmap: features, stories and acceptance criteria

The build order to the public launch in mid-March 2027. Features are built **one at a time, end to end** (engine, API, AI, screen) and all ship together at launch. Scope and the reasons behind it: [`docs/superpowers/specs/2026-12-11-launch-scope-design.md`](../superpowers/specs/2026-12-11-launch-scope-design.md). How it is built: [`docs/design/solution-design.md`](../design/solution-design.md).

## How to use this document

1. Take the next feature whose status is **Next**. Do not start two at once.
2. Before coding, write (or ask Claude to write) that feature's detailed task plan in `docs/superpowers/plans/`. F0 and F1 already have one.
3. Build it on its own branch (`feat/f<N>-<name>`), in one or more pull requests.
4. A feature is **done** when every acceptance criterion below passes, the feature's tests and evals run in CI, and the "Definition of done" checklist at the end of this file holds.
5. Mark it Done here in the same PR, and mark the next one Next.

Stories use the format *As a … I want … so that …*. Acceptance criteria (AC) use *Given / When / Then* and are written to become tests. Figures in examples use the fictional cards `demo-bank-gold` and `demo-cashback` from F1, never real card terms.

## Schedule

Week 1 starts Monday 14 December 2026. Estimates assume about 15 hours a week.

| Week | Dates | Feature | Status |
| --- | --- | --- | --- |
| 1 | 14 to 20 Dec | F0 Foundations, F1 Rewards engine | **Done** |
| 2 | 21 to 27 Dec | F1 Rewards engine (finish), F2 Card knowledge pipeline (start) | F2 code built 15 Dec (draft PR); waits on real cards, the first paid smoke test and eval |
| 3 to 4 | 28 Dec to 10 Jan | F2 Card knowledge pipeline; 5 cards published by end of week 3 | |
| 4 | 4 to 10 Jan | F3 Accounts, web app and wallet | |
| 5 | 11 to 17 Jan | F4 Card pages with citations, F5 Best card for a purchase | |
| 6 | 18 to 24 Jan | R1 Private beta release; 15 cards published | |
| 6 to 7 | 18 to 31 Jan | F6 Chat assistant | |
| 8 to 9 | 1 to 14 Feb | F7 Statements and missed rewards | |
| 9 | 8 to 14 Feb | F8 Notifications tab | |
| 10 | 15 to 21 Feb | F9 Devaluation radar and card change history; 25 cards | |
| 11 | 22 to 28 Feb | F10 Points expiry reminders, F11 Milestone and fee waiver tracker | |
| 12 | 1 to 7 Mar | F12 New card advisor and keep, downgrade or cancel verdict; 30 cards | |
| 13 | 8 to 14 Mar | R2 Public launch | |

**Running alongside every week:** card onboarding (C-track below), fixing beta feedback from week 6 on, and keeping evals green.

## Dependency map

```mermaid
flowchart LR
  F0[F0 Foundations] --> F1[F1 Engine]
  F0 --> F2[F2 Knowledge pipeline]
  F1 --> F2
  F2 --> F4[F4 Card pages]
  F0 --> F3[F3 Accounts and wallet]
  F3 --> F5[F5 Best card]
  F1 --> F5
  F2 --> F5
  F4 --> R1((R1 Private beta))
  F5 --> R1
  R1 --> F6[F6 Chat]
  F5 --> F7[F7 Statements]
  F3 --> F8[F8 Notifications]
  F2 --> F9[F9 Radar and change history]
  F7 --> F9
  F8 --> F9
  F8 --> F10[F10 Expiry reminders]
  F7 --> F11[F11 Milestones and fee waiver]
  F8 --> F11
  F7 --> F12[F12 Advisor and renewal verdict]
  F8 --> F12
  F6 --> R2((R2 Public launch))
  F9 --> R2
  F10 --> R2
  F11 --> R2
  F12 --> R2
```

---

## F0 Foundations

**Why:** every later feature needs both services running, a shared rule schema and CI. No user-facing value on its own.
**Status:** Done. **Depends on:** nothing. **Estimate:** 0.5 week. **Detailed plan:** [`docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md`](../superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md).

**Flow (developer):** clone → copy `.env.example` to `.env` → `docker compose -f infra/docker-compose.yml up -d` → run core-api and ai-service → both health endpoints answer → push → CI green.

**F0-S1 Local infrastructure.** As a developer I want Postgres with pgvector, Redis and RustFS started by one command so that every service has its dependencies locally.
- Given a fresh clone with `.env` copied from `.env.example`, when I run `docker compose -f infra/docker-compose.yml up -d`, then all three containers report `healthy` within 60 seconds.
- Given Postgres is running, when I run `CREATE EXTENSION IF NOT EXISTS vector;`, then it succeeds.
- `.env` is git-ignored and `.env.example` lists every variable with a placeholder value and no real secret.

**F0-S2 Core API skeleton.** As a developer I want a Spring Boot service (Java 21, Gradle) so that backend features have a home.
- Given Postgres is up, when core-api starts, then `GET /actuator/health` returns `200` with `"status":"UP"`.
- Given Postgres is down, then `GET /actuator/health` reports `DOWN`.
- The rewards engine lives in its own Gradle module (`core-api/engine`) with no Spring dependency, enforced by the build.

**F0-S3 AI service skeleton.** As a developer I want a FastAPI service (Python 3.12, uv) so that AI features have a home.
- When I run `uv run uvicorn app.main:app`, then `GET /health` returns `200` with `{"status":"ok"}`.
- `uv run ruff check .`, `uv run ruff format --check .` and `uv run pytest` pass.

**F0-S4 Reward rule schema.** As both services I want one generic JSON Schema for reward rules so that extraction output and the engine agree, and a new card is new data rather than a schema change.
- `schema/reward-rules.schema.json` (JSON Schema 2020-12) composes every card from four building blocks: **conditions** (category, merchant, channel, international, minimum amount, with one level of `any` and `not`), **earn** (base rate as points per amount or percent, with rounding and minimum transaction amount, plus accelerators as a multiplier or percent), **caps** (limit per statement cycle, month, quarter or card year, bonus only or total, linked to an accelerator, scoped by a condition, or global) and **milestones** (spend per period or card setup window, rewarding a bonus, voucher or benefit). It also holds exclusions (from earn, milestones or both), redemption values and limits, fees and waiver, points validity, and `not_modelled` quotes. Every rule object has a unique `key`.
- Given the three fictional examples in `schema/examples/` (points, points with cycle rounding, percent cashback), when validated, then they pass. Given a copy with an accelerator `factor` of 0, a missing `key`, an unknown field, an empty condition or nested `any`, then it fails.
- The real terms of HDFC Regalia Gold and HSBC Live+ have been checked against the schema: every reward rule they state either fits the blocks or is deliberately out of scope ([check](../superpowers/specs/2026-12-13-schema-real-card-check.md)).

**F0-S5 Continuous integration.** As a developer I want CI on every push and pull request so that broken code never reaches main.
- GitHub Actions runs `./gradlew test` for core-api, and `uv run ruff check .`, `uv run ruff format --check .` and `uv run pytest` for ai-service, on every push and pull request.
- A failing test turns the check red and blocks the merge. Vinayak sets branch protection on `main` in GitHub settings.

---

## F1 Rewards engine

**Why:** the one rule that matters most. Every rupee, point and percentage a user sees comes from here, so it must be exact and proven before anything depends on it.
**Status:** Done. **Depends on:** F0. **Estimate:** 1 week. **Detailed plan:** same as F0.

**Flow (system):** the caller loads a published rule set → builds a `Purchase` (category, amount, date, channel) and the current `PeriodState` → calls `RewardsEngine.evaluate` → gets a `RewardResult` with points or cashback, milestones reached, rupee value per redemption type, rules applied, caps hit, an explanation per step, and the new state.

**F1-S1 Base earn.** As a user I want base points calculated exactly as the card terms say so that I can trust the number.
- Given `demo-bank-gold` (4 points per ₹150, floor per transaction), when I spend ₹1,500 on `shopping`, then I earn 40 points, worth ₹8.00 as statement credit and ₹20.00 on flights.
- Given the same card, ₹149 earns 0 points, ₹299 earns 4, and ₹1,499.99 earns 36.
- Given `demo-cashback` (1 point per ₹100, rounded on the cycle total) with ₹150 already spent this cycle, when I spend ₹99, then I earn 1 point.

**F1-S2 Accelerators.** As a user I want accelerated categories and merchants applied so that I see the real benefit of the right card.
- Given `demo-bank-gold` (dining 5x), when I spend ₹1,500 on `dining`, then I earn 200 points (40 base + 160 bonus), and `appliedRuleKeys` contains `base` and `dining-5x`.
- Given the same card (10x at merchants `demo-style` and `demo-mart`), ₹1,500 at `demo-style` earns 400.
- Given a category or merchant no rule mentions, then only base earn applies.
- When two accelerators match, only the one with the largest bonus applies.
- Given `demo-percent-back` (1% base, 10% on dining, food delivery and groceries except at `demo-mart`), ₹2,000 on dining earns ₹200.00, and ₹2,000 on groceries at `demo-mart` earns ₹20.00.

**F1-S3 Exclusions and minimum spend.** As a user I want excluded spends to show zero with the reason so that I am never told I earned points I did not.
- Given `demo-bank-gold`, when I spend ₹2,000 on `fuel`, then I earn 0 points and the explanation names rule `no-fuel`.
- Given a category that is both excluded and accelerated, then the exclusion wins.
- Spend excluded from milestones does not count towards milestones (`emi` on `demo-bank-gold` still earns base points). Spend excluded from earn only (international on `demo-percent-back`) earns nothing but still counts.
- Given `demo-percent-back` (minimum ₹100), ₹99 earns nothing, even in an accelerated category.

**F1-S4 Caps.** As a user I want caps applied and shown so that I know when a card stops paying.
- Given `demo-bank-gold` with 2,340 bonus points already earned against `dining-cap` (2,500 per cycle, bonus only), when I spend ₹1,500 on dining, then I earn 200 points and `capsHit` is empty.
- With 2,400 already earned, the same purchase earns 140 (bonus clipped to 100) and `capsHit` is `["dining-cap"]`.
- With 2,500 or more already earned, it earns 40 and `capsHit` is `["dining-cap"]`. Points are never negative.
- Given `demo-cashback` with `online-cap` (1,500 per cycle, applies to total) and 1,450 used, when I spend ₹2,000 on `online_shopping` (5x), then I earn 50.
- A cap that no accelerator names and that has no condition is global: given `demo-cashback` with `monthly-cap` (5,000 per calendar month, total) and 4,990 used, when I spend ₹2,000 on `groceries`, then I earn 10.
- Given `demo-percent-back` with `everyday-cap` (₹1,000 a month, bonus only) and ₹950 used, ₹2,000 on dining earns ₹70.00; once the cap is full, it earns the 1% base, ₹20.00.
- A cap with its own condition applies only to matching spend: `insurance-cap` (₹200 a month, total) with ₹150 used gives ₹50.00 on ₹30,000 of insurance and does not touch shopping.

**F1-S5 Milestones.** As a user I want milestone rewards added at the right moment so that projections are correct.
- Given `demo-bank-gold` with ₹4,99,000 spent this card year, when I spend ₹1,500 on shopping, then I earn 40 + 10,000 points and the explanation names `annual-5l`.
- Given ₹5,00,500 already spent, a further purchase earns no milestone bonus.
- A voucher or benefit milestone (₹1,500 voucher at ₹1,50,000 in a quarter; a welcome benefit at ₹50,000 within 90 days of card setup) is reported in `milestonesReached` and adds no points. The 90-day window ends exclusively, and without a card open date it never pays.

**F1-S6 Explanations and state.** As every caller I want an explanation per step and the updated state so that answers can cite rules and replays carry caps forward.
- Every `ExplanationStep` has a rule key that exists in the rule set.
- `newState` adds this purchase's capped units (points, or paise of cashback) to each cap counter, and its eligible spend to each milestone counter and the cycle total. The input state is not modified.
- Given an amount of zero or less, `evaluate` throws `IllegalArgumentException`.
- Property tests: for any purchase on any of the three cards, earnings are never negative, earn-excluded spend earns only milestone bonuses, no cap counter in `newState` exceeds its limit, and explanation deltas sum to the result.

---

## F2 Card knowledge pipeline

**Why:** rules can only come from fetched bank documents reviewed by a person. This is the first real AI work and the biggest risk, so it comes early.
**Status:** Planned ([plan](../superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md), [prompts](../superpowers/prompts/f2-task-prompts.md)). **Depends on:** F0, F1. **Estimate:** 2.5 weeks.

**Flow (admin):** add a card and its source URLs → a job fetches each document → an unchanged hash stops here → text is normalised and chunked → the LLM extracts a rule set with a verbatim quote per rule → code validates it (schema, quotes, sanity) → the draft enters the review queue → the admin sees each rule beside its highlighted quote and approves, edits or rejects → golden examples run through the engine → the admin publishes → the previous version becomes superseded.

**F2-S1 Card and source registry.** As an admin I want to register a card and its official document URLs so that the pipeline knows what to read.
- Flyway migrations create `card`, `source_document`, `rule_set`, `rule_source`, `review_item`, `job`, `outbox` and `llm_call`, as in the design doc's data model.
- `POST /admin/cards` with issuer, name, network and one or more URLs creates the card in status `active` and queues one `terms.fetch` job per URL.
- Only `https` URLs on an allow-listed issuer domain are accepted. Anything else returns `400`.

**F2-S2 Polite fetch and change check.** As an admin I want documents fetched politely and processed only when they change so that we respect bank sites and spend nothing on unchanged pages.
- The fetcher sends a descriptive user agent, obeys robots rules and waits at least 5 seconds between requests to the same domain.
- The raw bytes are stored in RustFS under their SHA-256. `source_document` records the URL, kind, hash and fetch time.
- Given a document whose hash equals the last fetch, then the job ends with status `unchanged` and makes no LLM call.
- A fetch failure retries with backoff up to 5 attempts. After that the job is `failed` and appears in the admin dead-letter list.

**F2-S3 Extraction with quotes.** As an admin I want the LLM to turn terms into a rule set where every rule quotes its sentence so that nothing is invented.
- Extraction uses structured output against a Pydantic model generated from `schema/reward-rules.schema.json`.
- Document text goes only inside the user message, wrapped as document content, never in the system prompt.
- Every rule has a `quote`. A value the document does not state is `unknown`, never guessed.
- Results are cached by document hash, so re-running on the same hash makes no LLM call.
- Every LLM call writes a row to `llm_call` with purpose, model, input and output tokens, cost in micro-dollars, latency and cache hit.
- Tests use recorded responses. No test calls the real API.

**F2-S4 Validation.** As an admin I want code to catch bad extractions before I see them so that review time goes on judgement, not typos.
- Schema check: invalid JSON or a schema mismatch marks the draft `rejected_by_validation`, with the error.
- Quote check: each quote must appear verbatim in the normalised source text, ignoring whitespace. A miss creates a `review_item` with issue `quote_mismatch`.
- Sanity checks: accelerator multipliers between 1 and 20 and percents at most 25, caps and earn amounts positive, no category both excluded and accelerated, and every `not_modelled` entry quoted verbatim. A failure creates a `review_item` with issue `low_confidence`.

**F2-S5 Review queue.** As an admin I want to review each rule beside its source so that only correct rules are published.
- A minimal admin page, behind the admin role, lists drafts with open items. Each rule shows its quote highlighted in the source text.
- Approve, edit (JSON edit with schema validation) and reject are recorded with the reviewer and time.
- A draft can be published only when every review item is closed.

**F2-S6 Golden tests and publish.** As an admin I want worked examples checked before publishing so that a wrong rule cannot reach users.
- Each card has at least 3 golden examples (purchase in, expected points out), written from the terms by the reviewer and stored with the card.
- Publishing runs every golden example through the engine. Any mismatch blocks publishing and lists the failures.
- Publishing creates version n+1 with status `published` and marks the previous version `superseded`, in one transaction. A version is never edited after publishing.

**F2-S7 Extraction eval.** As the developer I want extraction quality measured so that model and prompt changes are decided on evidence.
- `evals/extraction/` holds hand-checked rule sets for the first 5 cards and a runner that reports field-level precision, recall and quote match rate.
- The runner writes results per run to `evals/extraction/results/`. It runs on the laptop, where the spend ledger is, and counts against the $5 extraction limit (F2 D40). No nightly run (D12).
- CI checks, on pull requests that change prompts, the schema or model config, that a result is committed for the current prompt and model and that field F1 did not drop more than 2 points.

**C-track milestone for F2:** 5 cards published by the end of week 3, starting with Vinayak's own cards.

---

## F3 Accounts, web app and wallet

**Why:** everything personal needs a signed-in user and their cards.
**Status:** Done (merged 2026-12-17). Decisions: [`docs/decisions/F3-accounts-wallet.md`](../decisions/F3-accounts-wallet.md). Explainer: [`docs/explainers/F3-accounts-wallet.md`](../explainers/F3-accounts-wallet.md). Needs Vinayak: Google client id, email provider.
**Depends on:** F0. **Estimate:** 1 week.

**Flow (user):** open the site on a phone → sign in with Google or an email code → an empty wallet prompts "Add the cards you hold" → search and add cards → optionally set the statement day and card anniversary for each → the wallet shows the cards.

**F3-S1 Sign-in.** As a user I want to sign in with Google or an email one-time code so that I do not need another password.
- Google sign-in and email code (6 digits, valid 10 minutes, 5 attempts) both create or find the same account by email.
- Sessions are short-lived JWTs in secure, httpOnly, SameSite cookies, with refresh rotation. No passwords are stored.
- Signing out invalidates the refresh token.

**F3-S2 Web app shell.** As a user I want a fast, mobile-first web app so that it works at the checkout counter.
- Next.js with TypeScript, with layouts checked at 360 px and 1280 px wide.
- It can be installed to the home screen (web app manifest and icons).
- Navigation: Wallet, Ask, Statements, Cards, Notifications. Later features fill these in.
- Lighthouse mobile performance score of at least 80 on the wallet page.

**F3-S3 Wallet.** As a user I want to add and remove the cards I hold so that answers are about my cards.
- I can search the catalogue by issuer or card name, add a card, and remove it.
- For each wallet card I can set the statement day (1 to 31), the card anniversary month and year, and my preferred redemption (from that card's redemption types).
- No field anywhere accepts a card number. A 12 to 19 digit number pasted into the nickname is rejected.
- `GET /api/v1/me/wallet` never returns another user's cards (integration test with two users).

**F3-S4 Delete my account.** As a user I want to delete my account and data so that I stay in control.
- `DELETE /api/v1/me` soft-deletes the account immediately and signs me out. A daily job hard-deletes all my rows and objects after 7 days and logs the deletion.

---

## F4 Card pages with citations

**Why:** the proof edge, visible to anyone, and a source of search traffic.
**Status:** Done (merged 2026-12-17). Decisions: [`docs/decisions/F4-card-pages.md`](../decisions/F4-card-pages.md). Explainer: [`docs/explainers/F4-card-pages.md`](../explainers/F4-card-pages.md).
**Depends on:** F2. **Estimate:** 0.5 week.

**Flow (visitor):** search or browse cards → open a card page → see the earn rate, accelerated categories, caps, exclusions, milestones, fees and redemption values → each line has a "source" link that opens the quoted sentence, the document link and the fetch date.

**F4-S1 Public card page.** As a visitor I want each card's rules in plain words with their sources so that I can check them myself.
- `/cards/{slug}` is public, server-rendered, and has a title and description for search engines.
- Every rule shown has its quote, source URL and "as read on {date}".
- The page shows the published version number and the "last checked" date.
- A card with no published rule set shows "Rules not yet verified" and no numbers.

**F4-S2 Report a problem.** As a visitor I want to report a wrong rule so that mistakes get fixed.
- Each rule has "Report a problem". A report creates a `review_item` with issue `user_report` and the user's note (at most 500 characters, rate limited).

---

## F5 Best card for a purchase

**Why:** the core everyday question, answered at no LLM cost.
**Depends on:** F1, F2, F3. **Estimate:** 1 week.
**Status:** Built 2026-12-17, merged 2026-12-26. Decisions: [`docs/decisions/F5-best-card.md`](../decisions/F5-best-card.md). Explainer: [`docs/explainers/F5-best-card.md`](../explainers/F5-best-card.md). Not built yet: the model call for unknown merchants (waits for the R1 budget guard).

**Flow (user):** Ask tab → type a merchant or pick a category, and enter an amount → see the best card, points and rupee value, caps that apply, the runner-up and why it lost → tap any figure to see its source quote.

**F5-S1 Merchant categorisation.** As a user I want to type a merchant name instead of a category so that asking is fast.
- Lookup order: the shared `merchant_category` cache, then a curated dictionary of at least 200 common Indian merchants, then one cheap-model call. The result is written back to the cache.
- A known merchant (for example "Swiggy") resolves with no LLM call.
- The user can override the category, and the override is used for that answer.

**F5-S2 Ranked recommendation.** As a user I want my wallet cards ranked for this purchase so that I pick the right one.
- `POST /api/v1/recommend` runs the engine once per wallet card with that user's current period state, and ranks by the rupee value of the preferred redemption.
- Ties are broken by remaining cap headroom, then by card name.
- For each card the response includes points, rupee value, caps hit and rule keys, plus a one-line reason the winner beat the runner-up. The reason is built from engine output by a template, with no LLM.
- Given a wallet of `demo-bank-gold` and `demo-cashback`, ₹1,500 on dining recommends `demo-bank-gold` (200 points, worth ₹40.00 as statement credit) over `demo-cashback`.

**F5-S3 Period state from my data.** As a user I want caps I have already used to be counted so that the advice is right late in my cycle.
- Period state is built from my recorded spends in the current statement cycle (from my statement day) and card year (from my anniversary).
- With no recorded spends, the state is empty and the answer says "assuming no spend yet this cycle".

**F5-S4 Categorisation eval.** As the developer I want categorisation accuracy measured.
- `evals/categorisation/` has at least 300 labelled merchant strings. The runner reports accuracy, and the first score sets the gate.

---

## R1 Private beta release (week 6)

**Why:** real feedback from 10 to 20 invited testers before the remaining features are built.
**Status:** S2 and S3 built 2026-12-20, merged 2026-12-26 ([decisions](../decisions/R1-beta-guard-rails.md), [explainer](../explainers/R1-beta-guard-rails.md)). Month total summed from `llm_call`, not a Redis counter (D3). S1 deploy and the uptime check wait for the full launch: Vinayak chose to run it for real on localhost for now, at no cost (2026-12-26, [guide](../run-it.md), [decisions](../decisions/REAL-local.md), [explainer](../explainers/REAL-local.md)).
**Depends on:** F4, F5 and 15 published cards.

**R1-S1 Deploy.** As the developer I want one VM running everything so that testers can use it.
- One VM (provider decided this week) runs Caddy, core-api, ai-service, web, Postgres, Redis and RustFS with Docker Compose. HTTPS works on the chosen domain.
- A merge to main builds images in GitHub Actions, pushes them to GHCR and deploys over SSH. Flyway migrations run on start.
- A nightly encrypted `pg_dump` goes to off-server storage and is kept 14 days.

**R1-S2 Guard rails.** As the owner I want cost and abuse limits in place before anyone else uses it.
- Per-user and per-IP rate limits in Redis on the sign-in, recommend and report endpoints.
- A Redis counter tracks month-to-date LLM spend from `llm_call`. At 100% of the cap, all LLM calls stop. The other degradation steps arrive with chat in F6.
- Beta access is invite-only (allow-listed emails).

**R1-S3 Feedback loop.** As the owner I want feedback captured so that I can prioritise fixes.
- A feedback button on every page stores the message, page and user, and an admin list shows them.
- An uptime check from a free external monitor.

---

## F6 Chat assistant

**Why:** table stakes, but ours cites every number and cannot invent one.
**Status:** Built 2026-12-20, merged 2026-12-26. Real answers from a free local model since 2026-12-26; recorded ones only in tests. Chat at `/ask/chat`, answers sent after the check with status events while tools run (D2); terms search is full-text only (D3); 12 eval questions until real cards exist (D9). Decisions: [`docs/decisions/F6-chat-assistant.md`](../decisions/F6-chat-assistant.md). Explainer: [`docs/explainers/F6-chat-assistant.md`](../explainers/F6-chat-assistant.md).
**Depends on:** R1 (F5's endpoints and categorisation). **Estimate:** 2 weeks.

**Flow (user):** Ask tab → type a question ("₹40,000 on Amazon in the sale, which card?") → the answer streams in → every figure has a citation chip → tap one to see the clause → follow-up questions keep context.

**F6-S1 Agent loop and tools.** As a user I want to ask in plain words so that I do not have to fill in a form.
- The AI service runs a manual tool loop on the Claude Messages API with the tools `get_wallet`, `classify_purchase`, `recommend_card`, `calculate_reward`, `get_card_rules`, `search_terms` and (from F12) `compare_new_card`. Each is backed by a core API internal endpoint.
- At most 4 tool rounds and a token cap per turn. History is trimmed to the last 6 turns plus a summary.
- The answer streams to the browser over Server-Sent Events. The target is a first token in under 2 seconds on a single-purchase question, measured during the beta.

**F6-S2 Grounding check.** As a user I want every number to come from the engine so that I can trust the answer.
- After the model answers, code extracts every number and rupee amount from the reply and checks that each one appears in this turn's tool results.
- A mismatch triggers one regeneration. A second mismatch returns a templated answer built from the tool output.
- Citations are rendered by the app from rule keys returned by tools, so the model cannot output a link.

**F6-S3 Terms search.** As a user I want questions about lounge access or fees answered from the terms so that I get the bank's own words.
- Terms chunks are embedded locally (fastembed) into pgvector. `search_terms` uses hybrid vector and Postgres full-text search and returns passages with their source and date.
- Out-of-scope questions (stock tips, loans) get a polite decline.

**F6-S4 Cost controls.** As the owner I want chat to stay inside the budget.
- The system prompt and tool definitions are prompt-cached.
- Budget guard: at 70% of the month's cap, chat is limited to beta users. At 90%, the Ask tab switches to the no-LLM form from F5. At 100%, all LLM calls stop.
- Each user has a daily chat quota (default 30 messages) and is told when they reach it.

**F6-S5 Chat eval.** As the developer I want chat quality measured.
- `evals/chat/` has at least 100 questions, each with the expected card, rupee figure and citation. The runner scores correct card, exact figure, citation present and grounding pass. The CI gate is "no drop against main".

---

## F7 Statements and missed rewards

**Status:** Built 2026-12-20, merged 2026-12-26. Only the fictional Demo Bank layout has a parser until real redacted samples exist; other layouts are read by the free local model. Decisions: [`docs/decisions/F7-statements.md`](../decisions/F7-statements.md). Explainer: [`docs/explainers/F7-statements.md`](../explainers/F7-statements.md).
**Why:** shows what the user actually lost, in rupees, from their own data, without inbox access.
**Depends on:** F5. **Estimate:** 2 weeks.

**Flow (user):** Statements tab → choose the wallet card and upload the PDF (entering the PDF password if asked) → progress shows parsing → review transactions and their categories, fixing any → see the missed-rewards report: earned, best possible and the gap per category. By then the raw PDF is already deleted.

**F7-S1 Upload and job.** As a user I want to upload a statement safely so that I can see my rewards.
- `POST /api/v1/statements` accepts a PDF up to 10 MB and 30 pages. It stores the file in RustFS with a 24-hour expiry and queues a `statement.parse` job with idempotency key `statement:{user}:{file_sha256}`. Uploading the same file again returns the existing job.
- The PDF password is passed only in the job payload and held in memory. It is never logged or stored; a test checks that it is absent from logs and the database.

**F7-S2 Parse.** As a user I want my transactions read correctly so that the report is right.
- Parsers exist for the layouts of the beta card issuers (Amex, ICICI, HSBC, HDFC, SBI Card and the remaining beta issuer). Each has fixture tests from synthetic statements built to the real layout.
- Each transaction has a date, description, amount in paise, and debit or credit. Credits and refunds are excluded from earning.
- An unknown layout falls back to the LLM on masked text with a strict transaction schema, and the result is flagged "please check these".

**F7-S3 Masking.** As a user I want my personal data removed before any AI sees it.
- Card numbers, my name, phone numbers, emails and address lines are replaced with tokens before text leaves the parser. Fixture tests for each layout prove no original value survives.
- `spend` rows store masked merchant text only.

**F7-S4 Categorise and correct.** As a user I want each transaction categorised, and to fix any mistakes.
- Merchants are normalised (for example "PAYU*SWIGGY BANGALORE 12345" becomes "swiggy") and categorised through F5-S1, with one batched call for unknown merchants.
- A correction applies to my transactions immediately and creates a review item for the shared cache.

**F7-S5 Missed-rewards report.** As a user I want to see what I earned against what I could have earned.
- The engine replays the statement's spends in date order, carrying state forward, for the card used and for every other wallet card.
- The report shows total earned, best possible, the gap in rupees, and the gap by category with the best card for each.
- The raw PDF is deleted when parsing ends, and a job confirms the deletion.

---

## F8 Notifications tab

**Why:** the single alert channel at launch for F9 to F12.
**Status:** Built 2026-12-17, merged 2026-12-26. Decisions: [`docs/decisions/F8-notifications.md`](../decisions/F8-notifications.md). Explainer: [`docs/explainers/F8-notifications.md`](../explainers/F8-notifications.md). F7 is not built, so `STATEMENT_READY` is not sent yet; milestone alerts come from recorded spends.
**Depends on:** F3. **Estimate:** 0.5 week.

**Flow (user):** a bell shows the unread count → open Notifications → newest first → tap one to open its detail page → it is marked read.

**F8-S1 Notification store.** As every feature I want one way to notify a user.
- Table `notification` (id, user_id, type, title, body, link, dedupe_key, created_at, read_at), with types `DEVALUATION`, `EXPIRY`, `MILESTONE`, `RENEWAL_VERDICT` and `STATEMENT_READY`.
- `NotificationService.notify(userId, type, title, body, link, dedupeKey)` ignores a second call with the same dedupe key.

**F8-S2 Inbox UI.** As a user I want to see and clear my alerts.
- The unread count shows in the navigation. The list is newest first, 20 per page. I can mark one or all as read.
- A user only ever sees their own notifications (two-user test).
- F7 sends `STATEMENT_READY` when a report is ready.

---

## F9 Devaluation radar and card change history

**Why:** the strongest differentiator. It tells each user what a change costs them, and shows the public a dated history.
**Status:** Built 2026-12-20, merged 2026-12-26. Labels come from the free local model. Decisions: [`docs/decisions/F9-devaluation-radar.md`](../decisions/F9-devaluation-radar.md). Explainer: [`docs/explainers/F9-devaluation-radar.md`](../explainers/F9-devaluation-radar.md). Impact uses the F12 profile instead of 90 days (D6); a `radar_run` row instead of ShedLock (D4).
**Depends on:** F2, F7, F8. **Estimate:** 1.5 weeks.

**Flow (system, then user):** a nightly job queues `terms.refresh` per source → an unchanged hash ends the job → changed text is diffed by section → only changed passages go to the model, which classifies the change and re-extracts the affected rules → a draft version tagged `changed` enters review → the admin publishes → the engine replays each affected user's last 90 days under the old and new versions → users over the threshold get a `DEVALUATION` notification → the public card page shows the change in its history.

**F9-S1 Scheduled refresh.** As the owner I want terms checked nightly without duplicate runs.
- A Spring `@Scheduled` job guarded by ShedLock queues one `terms.refresh` job per source URL each night, spread over the night.

**F9-S2 Change detection.** As an admin I want only real changes to reach me.
- A section-level diff (difflib on normalised text) finds changed passages, and only those are sent to the model.
- The model classifies each change as `earn_rate`, `cap`, `exclusion`, `fee`, `milestone`, `redemption` or `cosmetic`. Cosmetic changes are auto-closed after a reviewer glances at them.

**F9-S3 Personal impact.** As a user I want to know what a change costs me per year.
- On publish, for each user holding the card, the engine replays their last 90 days of spends (or their spend profile if they have none) under the old and new versions, and annualises the difference.
- Users whose yearly impact is at least ₹100 (configurable) get a `DEVALUATION` notification with what changed, the old and new quotes, the effective date and the impact in rupees.
- Given a change that only touches a category the user never spends on, then no notification is sent.

**F9-S4 Public change history.** As a visitor I want a dated log of a card's term changes so that I can see how the card has changed.
- The card page lists every published version with its date, change types, a one-line summary, and the old and new quote for each changed rule.
- The history is also served at `/cards/{id}/changes` for search engines.

**F9-S5 Change detection eval.** As the developer I want recall measured.
- `evals/change/` holds saved old and new document versions, taken from real public devaluations where the documents are available and constructed pairs otherwise. The runner reports changes caught and false alarms.

**C-track milestone for F9:** 25 cards published.

---

## F10 Points expiry reminders

**Why:** expiring points are money lost for nothing.
**Status:** Built 2026-12-17, merged 2026-12-26. Decisions: [`docs/decisions/F10-expiry-reminders.md`](../decisions/F10-expiry-reminders.md). Explainer: [`docs/explainers/F10-expiry-reminders.md`](../explainers/F10-expiry-reminders.md). A plain daily job with the notification dedupe key instead of ShedLock (D4).
**Depends on:** F8. **Estimate:** 0.5 week.

**Flow (user):** on a wallet card, enter the points balance and expiry date (one or more lots) → reminders appear in Notifications at 60, 30 and 7 days, each with the best redemption value.

**F10-S1 Balances.** As a user I want to record my points and when they expire.
- `GET/POST /api/v1/me/points` stores balance lots (points, expiry date) per wallet card.

**F10-S2 Reminders.** As a user I want to be told before points expire.
- A daily ShedLock job sends an `EXPIRY` notification 60, 30 and 7 days before each lot expires, at most once per lot and threshold (dedupe key `expiry:{lot}:{days}`).
- The reminder shows the points' rupee value for each redemption type from the published rule set, best first.

---

## F11 Milestone and fee waiver tracker

**Why:** a decision at the moment it matters: "Spend ₹38,000 more by 15 March to waive the fee. Here's whether that's worth it."
**Status:** Built 2026-12-20, merged 2026-12-26, from spends recorded by hand (F7 statements will add more). Decisions: [`docs/decisions/F11-targets.md`](../decisions/F11-targets.md). Explainer: [`docs/explainers/F11-targets.md`](../explainers/F11-targets.md).
**Depends on:** F7, F8. **Estimate:** 1 week.

**Flow (user):** each wallet card shows progress bars for its milestones and fee waiver (spent so far, target, and the deadline from the anniversary) → a "worth it?" line → Notifications nudge when a target is within reach.

**F11-S1 Progress.** As a user I want to see how close I am to each milestone and the fee waiver.
- Progress uses eligible spend recorded for the card in the period (the card year from the anniversary, or the period the rule states). Excluded categories do not count.
- Each bar shows spent, target, remaining and deadline. Without an anniversary set, the card shows "Set your card anniversary to track this".

**F11-S2 Worth it?** As a user I want to know if chasing a target pays.
- For the remaining amount, the engine compares putting that spend on this card (including the milestone bonus or fee saved) against the user's best other wallet card for their usual categories, and shows the net rupee difference.
- The wording is factual ("Moving ₹38,000 of dining here earns ₹2,150 more than your next best card"), never "you should spend more".

**F11-S3 Nudges.** As a user I want a heads-up when a target is reachable.
- A `MILESTONE` notification is sent once when the remaining spend is at most 20% of the target and the deadline is at least 14 days away. Another is sent 30 days before the deadline if the target is unmet and still worth it.

---

## F12 New card advisor and keep, downgrade or cancel verdict

**Status:** Built 2026-12-20, merged 2026-12-26, from recorded spends or the questionnaire (F7 statements will add more). Decisions: [`docs/decisions/F12-advisor.md`](../decisions/F12-advisor.md). Explainer: [`docs/explainers/F12-advisor.md`](../explainers/F12-advisor.md). The `compare_new_card` chat tool comes with F6.
**Why:** the two most expensive card decisions, answered from the user's own spending.
**Depends on:** F7, F8 (and F6 for the chat tool). **Estimate:** 1 week.

**Flow (user, advisor):** Cards tab → "Which card should I get?" → spending comes from statements, or from a 6-question spending questionnaire → cards ranked by net yearly value after fees, compared with the current best wallet card.

**Flow (user, verdict):** 45 days before a wallet card's anniversary → `RENEWAL_VERDICT` notification → the verdict page shows keep, downgrade and cancel, with the yearly value of each and the reason.

**F12-S1 Spend profile.** As a user I want my yearly spending pattern built from my data.
- Built from the last 12 months of recorded spends (scaled to a year if there are fewer months), or from the questionnaire (monthly amounts for dining, groceries, online shopping, travel, fuel and other).

**F12-S2 New card advisor.** As a user I want cards ranked for my spending.
- Replays the profile through every published card, subtracts the annual fee unless projected spend meets the waiver, and ranks by net yearly value.
- Shows the gain over the user's current best wallet card, and marks cards already held.
- The `compare_new_card` chat tool returns the same numbers.

**F12-S3 Renewal verdict.** As a user I want to know, before the fee hits, whether to keep the card.
- **Keep:** the net yearly value of this card for its share of the profile (rewards minus fee, with the fee waived if projected spend meets the waiver).
- **Downgrade:** the same calculation for each lower-fee card from the same issuer in the catalogue, shown only if one exists.
- **Cancel:** the value lost when this card's spends move to the user's next best wallet cards.
- The verdict is the option with the highest net value. All three figures are shown, the rules behind them are cited, and a footer says it is information, not financial advice.
- Sent once per card per year (dedupe key `verdict:{walletCard}:{year}`), 45 days before the anniversary.

**C-track milestone for F12:** all 30 cards published.

---

## R2 Public launch (week 13)

- **R2-S1 Quality gates.** Every eval meets its gate on main, all CI checks are green, and no published card has open review items.
- **R2-S2 Privacy and legal.** A privacy policy written to India's DPDP Act requirements and checked against the current rules. A "not financial advice" notice on every page with figures. Consent recorded at sign-up.
- **R2-S3 Operations.** One timed restore drill from backup. A runbook covering the budget cap being reached, a bank blocking fetches, a bad rule version, and server restore. An observability dashboard showing month-to-date LLM cost by purpose, latency, cache hit rate, job failures and review queue size.
- **R2-S4 Launch.** Invite-only access removed. Beta feedback triaged, either fixed or added to the after-launch list. README status updated with the live link.

---

## C-track: card onboarding

Each card goes through F2's pipeline and review. Order: Vinayak's own 6 cards, then the rest of the beta 15, then the launch 30 (list in `README.md`). For each card: check it is still issued, register its official URLs, extract, review, write at least 3 golden examples, and publish.

| By end of week | Cards published |
| --- | --- |
| 3 | 5 |
| 6 | 15 |
| 10 | 25 |
| 12 | 30 |

## After launch (not scheduled)

Hindi answers, email alerts, reward check (credited points against expected), native iOS and Android apps, and phone push notifications. User feedback sets the order.

## Definition of done (every feature)

- [ ] Every acceptance criterion above has a passing automated test, or a recorded manual check for UI-only criteria.
- [ ] Engine changes have unit tests at, below and above every cap boundary they touch.
- [ ] No test calls a real LLM; recorded fixtures only.
- [ ] Every new LLM call is logged in `llm_call` and goes through the budget guard.
- [ ] New endpoints are scoped by user id, with a two-user test.
- [ ] Ruff, tests and evals are green in CI.
- [ ] This file is updated: the feature marked Done and the next one marked Next.
