# F2: one prompt per task

Copy-paste prompts for the 12 tasks in [the F2 plan](../plans/2026-12-13-f2-card-knowledge-pipeline.md). Each prompt stands on its own, so it works in Claude Code, Cursor or any other coding agent, in a fresh chat.

**How to use them**

- Order: 1 → 2 → 3, then 4 (needs 3), 5 (needs 4), 6, 7, 8, 9, 10, 11 (needs 9 and 10), 12 (needs real cards published).
- One chat per task. The plan section holds the full detail (interfaces, tests, values); the prompt says what matters most and how to finish.
- Work on `feature/f2-card-knowledge-pipeline`. Push after each task and open a PR into that branch if you want a review in the project thread.
- If an expected value or rule in the plan looks wrong, do not let the agent change it. Bring it to the project thread.
- Every task appends decisions to `docs/decisions/F2-card-knowledge-pipeline.md` (from D14; D1 to D13 are the planning decisions) and challenges to `docs/challenges/F2-card-knowledge-pipeline.md` (format in `docs/challenges/README.md`).

**The footer every prompt ends with** (already included below):

> Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list.

---

## Task 1: Pipeline data model

```text
You are working in the PointProof repo (credit card rewards assistant for India). F0 and F1 are merged: core-api has an engine module (pure Java rewards engine, RuleSetParser) and an app module (Spring Boot 4.2, Flyway, JPA, Testcontainers, no migrations yet).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, docs/decisions/F2-card-knowledge-pipeline.md (D1 to D13), and in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md: "Global Constraints", "Data model (Task 1)" and "Task 1". Work on Task 1 only.

Goal: one Flyway migration, V1__card_pipeline.sql, creating every table in the plan's data model table (card, card_source, source_document, refresh, rule_set, rule_source, review_item, review_event, golden_example, job, outbox, llm_call), with JPA entities and Spring Data repositories.

Must hold:
- card.slug unique; rule_set unique (card_id, version) plus a partial unique index on card_id WHERE status = 'published'; job.idempotency_key unique; outbox partial index WHERE published_at IS NULL.
- Status columns restricted to the values in the plan (check constraints or enums; log which).
- Money as integer paise, LLM cost as bigint micro-dollars, never floats. JSONB for rules, payloads and results.

Tests first: PipelineSchemaIT with the five tests in the plan (Testcontainers pgvector/pgvector:pg19, same setup as HealthEndpointIT).
Run: cd core-api && ./gradlew :app:test --tests '*PipelineSchemaIT*' (show FAIL), implement, show PASS, then ./gradlew test.
Docker Desktop must be running for Testcontainers.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): pipeline data model (F2-S1)
```

---

## Task 2: Admin and service auth, card registry API

```text
You are working in the PointProof repo. Task 1 is done: the pipeline tables and repositories exist in core-api.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D5 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 2" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 2 only.

Put only these official domains in core-api/app/src/main/resources/issuers.yml (the issuers of my cards): americanexpress.com, icicibank.com, hsbc.co.in, hdfcbank.com. Tests use demo-bank.example from a test profile only.

Goal:
1. Spring Security: /admin/** needs "Authorization: Bearer ${ADMIN_API_TOKEN}" (role ADMIN), /internal/** needs "Bearer ${SERVICE_TOKEN}" (role SERVICE), /actuator/health open, everything else denied. Constant-time comparison. Add both variables to .env.example with placeholders.
2. IssuerAllowList.isAllowed(URI): https only, no user info, port 443 only, host equal to an allowed domain or a subdomain of it ("evil-hdfcbank.com" must fail).
3. POST /admin/cards, POST /admin/cards/{id}/refresh, GET /admin/cards, GET /admin/cards/{id}, exactly as the plan describes. Creating a card writes card, card_source, refresh, and one job (terms.fetch, key fetch:{refresh_id}:{card_source_id}) plus one outbox row (stream jobs:terms.fetch) per URL, all in ONE transaction. A disallowed URL means 400 listing it and nothing saved.

Tests first: IssuerAllowListTest and CardAdminControllerIT with every case in the plan. Show FAIL, implement, show PASS, then ./gradlew test.

Hard rules: no secrets committed; no real card rules anywhere.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): card registry and admin/service auth (F2-S1)
```

---

## Task 3: Outbox relay, Redis Streams and job lifecycle

```text
You are working in the PointProof repo. Tasks 1 and 2 are done: creating a card writes job and outbox rows in core-api.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D6 in docs/decisions/F2-card-knowledge-pipeline.md, the "APIs and async jobs" section of docs/design/solution-design.md, and "Task 3" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 3 only.

Goal:
1. OutboxRelay (@Scheduled every 1 s): in one transaction, select up to 50 unpublished outbox rows FOR UPDATE SKIP LOCKED, XADD each to its stream with fields job_id and type, mark them published. Two relays at once must never publish a row twice.
2. Retry scheduler (every 5 s): retry_wait jobs that are due get a new outbox row and go back to queued.
3. Internal API (service token): POST /internal/jobs/{id}/start, /succeed (idempotent), /fail-attempt {error, retryable}. Backoff 30 s x 2^(attempts-1); after 5 attempts, or a non-retryable error, the job is failed and its refresh is failed.
4. GET /admin/jobs?status=failed (dead-letter list) and POST /admin/jobs/{id}/retry.

Retries are owned by core-api, not by Redis redelivery: the worker will always XACK after reporting (D6).

Tests first: OutboxRelayIT and JobLifecycleServiceIT (Testcontainers Postgres and redis:7-alpine), every case in the plan, including 100 rows with two concurrent relays giving exactly 100 stream entries. Show FAIL, implement, PASS, then ./gradlew test.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): outbox relay, job lifecycle and dead-letter list (F2-S2)
```

---

## Task 4: ai-service worker foundation

```text
You are working in the PointProof repo. core-api now publishes jobs to Redis Streams (jobs:terms.fetch, jobs:terms.extract) and exposes /internal/jobs/{id}/start, /succeed and /fail-attempt with a service token. ai-service is a uv FastAPI project (Python 3.12, httpx2, pytest, Ruff).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D6 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 4" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 4 only.

Goal:
1. app/settings.py (pydantic-settings, reads .env): the settings listed in the plan. Add new variables to .env.example.
2. app/core_client.py: async CoreClient on httpx2.AsyncClient with the bearer service token.
3. app/object_store.py: ObjectStore protocol, S3ObjectStore (boto3, path-style, wrapped in asyncio.to_thread), MemoryObjectStore for tests.
4. app/worker/consumer.py: consumer group "ai-service" on both streams; per message: start_job (409 = ack and skip), run the handler for the type, succeed_job; on exception fail_attempt(retryable = not PermanentError); ALWAYS XACK after reporting. Every 60 s XAUTOCLAIM messages idle more than 10 minutes.
5. app/worker/run.py: uv run python -m app.worker.run starts it.

Tests first, with fakeredis and httpx2.MockTransport (no real Redis, no real core-api): the five cases in the plan. Run cd ai-service && uv run pytest (FAIL, implement, PASS), then uv run ruff check . && uv run ruff format --check .

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(ai): queue worker foundation (F2-S2)
```

---

## Task 5: Polite fetch, change check and fan-in

```text
You are working in the PointProof repo. The ai-service worker consumes jobs and reports to core-api (Task 4).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D3, D4 and D8 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 5" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 5 only. This task touches both services.

Goal (ai-service):
1. Fetcher: user agent "PointProofBot/0.1 (+https://github.com/vinayak-77/pointproof)"; robots.txt fetched with the same client, parsed with urllib.robotparser, cached 24 h in Redis; disallowed = PermanentError. Per-domain politeness with Redis SET fetch:next:{domain} NX PX 5000 so ALL workers together wait 5 s between requests to one domain. Redirects only to https on the same registrable domain. 15 MB max, 30 s timeouts.
2. terms.fetch handler: fetch, sha256, put raw/{sha256} in RustFS if missing, POST /internal/source-documents. 5xx, timeouts and connection errors are retryable; 4xx and robots blocks are permanent.

Goal (core-api):
3. POST /internal/source-documents returns {changed, source_document_id}; same hash as the latest document for that card_source = no new row, changed false.
4. Fan-in: when a fetch job reaches a final state, in the same transaction lock the refresh row (SELECT ... FOR UPDATE). If no fetch job of the refresh is still pending: something changed = create ONE terms.extract job (key extract:{card_id}:{sha256 of the sorted latest document hashes}) plus its outbox row and set the refresh to extracting; nothing changed = refresh unchanged. If that extract key already exists, link to it and create nothing.

Tests first: every case in the plan for both services, including two fetch callbacks finishing concurrently giving exactly one extract job. Use httpx2.MockTransport and a patched sleep or fake clock in Python; never call a real website.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat: polite fetch, change check and extract fan-in (F2-S2)
```

---

## Task 6: Normalise documents

```text
You are working in the PointProof repo. Fetched documents are stored in RustFS under raw/{sha256} (Task 5).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 6" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 6 only.

Goal:
1. ai-service app/normalise/normalise.py: normalise(raw: bytes, kind: str) -> str. PDF with pdfplumber, each page starting with a line "[page N]". HTML with trafilatura (include tables, favour recall), headings as lines starting "## ". Then NFC, non-breaking spaces to spaces, collapse runs of spaces, at most one blank line in a row. Same bytes always give the same text.
2. core-api PUT /internal/source-documents/{id}/text stores normalised_text and normalised_at.

Fixtures are fictional: write an invented "Demo Bank Gold" HTML page (heading "Rewards", a fee table, the sentence "Earn 4 Reward Points per ₹150 spent", plus navigation and footer that must disappear). Generate the 2-page PDF inside the test with fpdf2. No real bank text in the repo.

Tests first: the four cases in the plan. uv run pytest (FAIL, implement, PASS), Ruff clean; core-api test for the PUT endpoint.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(ai): normalise HTML and PDF terms (F2-S3)
```

---

## Task 7: Extraction with Claude

```text
You are working in the PointProof repo. Documents are fetched, stored and normalised (Tasks 5 and 6). The schema is schema/reward-rules.schema.json (schema v2).

Read first, and follow them: CLAUDE.md (especially "The one rule that matters most" and "LLM usage and budget"), .claude/skills/decision-log/SKILL.md, D2, D10, D11 and D13 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 7" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Read the current anthropic Python SDK README for structured outputs (messages.parse with output_format) before writing the client code; do not guess SDK calls. Work on Task 7 only.

Goal:
1. scripts/generate_rule_model.sh: datamodel-code-generator turns the JSON Schema into app/extraction/rule_set_model.py (Pydantic v2), committed. Add a CI step that fails if regenerating changes it.
2. app/extraction/result.py: ExtractionResult {rule_set, citations [{rule_key, quote}], not_stated [{topic, note}]} exactly as in the plan.
3. models.yaml (extract: claude-sonnet-5-5, effort high, max_tokens 32000, plus the price table), prompts/extract_rules.v1.md (system prompt), app/extraction/prompt.py. Document text ONLY in the user message inside <document url sha256 kind> tags, never in the system prompt.
4. app/extraction/llm.py: messages.parse with output_format=ExtractionResult and output_config effort. stop_reason refusal or max_tokens = PermanentError. Turn on the server-side refusal fallback as the SDK documents it for Sonnet 5.5 and record which model answered.
5. Cost in integer micro-dollars with Decimal (never float). Every call, including failures and cache hits, posts to core-api /internal/llm-calls (add that endpoint and GET /internal/llm-calls/total?purpose=extract in core-api).
6. Budget hard stop (I will never spend more than $5 on extraction): if total logged extraction cost + this call's worst case (input tokens + max_tokens output at the model's prices) would exceed LLM_EXTRACT_BUDGET_USD (5), raise PermanentError with no API call.
7. Cache in RustFS: extractions/{sha256(sorted doc hashes + prompt file name + model)}.json, written before calling core-api.
8. terms.extract handler: normalise and PUT text, cache or Claude, POST /internal/rule-drafts (core-api stores the payload and returns 202 for now; validation is Task 8).

Tests first (never call the real API; use a fake client returning tests/fixtures/llm/extract_demo_bank_gold.json, which you write by hand from the fictional Demo Bank fixture text): every case in the plan, including the injection.html fixture and the cost check (35,000 in and 8,000 out on Sonnet 5.5 = 150,000 micro-dollars).

Then a manual smoke test with my ANTHROPIC_API_KEY on one of my real cards (about $0.15). Ask me before running it, and put tokens and cost in the report.

Hard rules: the LLM never produces a reward number; no real card rules in fixtures; no key in the repo.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(ai): rule extraction with quotes, cost log and cache (F2-S3)
```

---

## Task 8: Validation and draft intake

```text
You are working in the PointProof repo. ai-service posts extraction results to core-api POST /internal/rule-drafts (Task 7), which only stores them so far.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D2 and D7 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 8" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 8 only.

Goal: DraftIntake.accept in ONE transaction, in this order:
1. version = max version for the card (drafts included) + 1; set card (slug) and version in the rules JSON.
2. RuleSetParser.parse (the F1 parser). Invalid = rule_set rejected_by_validation with every error stored, refresh failed, stop.
3. Quote check with QuoteMatcher over the card's latest normalised texts: collapse whitespace runs to one space on both sides, case-sensitive, map the match back to offsets in the ORIGINAL text. Found = rule_source with offsets. Not found = rule_source without document + quote_mismatch item.
4. A new_rule item for EVERY rule key; missing_quote for a key without citation; low_confidence for a citation naming an unknown key.
5. SanityChecker: multipliers 1 to 20, percents above 0 and at most 25, limits/amounts/thresholds above 0, no category both earn-excluded and accelerated, every not_modelled quote found. Each issue = low_confidence item.
6. Status in_review, refresh done, not_stated kept in the job result.

Tests first: QuoteMatcherTest, SanityCheckerTest, DraftIntakeIT with every case in the plan. Pay attention to the offsets test: the stored span must cut exactly the original characters, line breaks included.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): validate extracted drafts (F2-S4)
```

---

## Task 9: Review API and golden examples

```text
You are working in the PointProof repo. Validated drafts arrive in_review with review items and rule sources (Task 8).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D7 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 9" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 9 only.

Goal (admin token on all of these):
1. GET /admin/review/drafts and GET /admin/review/drafts/{id} with exactly the response shape in the plan (rules, items, sources with offsets, documents with normalised text, validation errors, not_stated).
2. POST /admin/review/items/{id}/approve and /reject {reviewer, note?}. Approving new_rule while the same key has an open quote_mismatch or missing_quote = 409.
3. PUT /admin/review/drafts/{id}/rules {reviewer, rules, citations?, note}: re-run the Task 8 checks on the edited draft, reopen items only for changed keys, record a review_event with before and after. A schema-breaking edit = 400 and nothing changes.
4. POST /admin/review/drafts/{id}/reject.
5. Golden examples: GET/POST /admin/cards/{id}/golden-examples, DELETE /admin/golden-examples/{id}; source_note required.
Every action writes a review_event (append-only).

Tests first: ReviewServiceIT and ReviewControllerIT, every case in the plan. FAIL, implement, PASS, ./gradlew test.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): review queue API and golden examples (F2-S5)
```

---

## Task 10: Golden tests and publish

```text
You are working in the PointProof repo. Drafts can be reviewed and cards have golden examples (Task 9). The F1 RewardsEngine is in core-api/engine.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 10" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 10 only.

Goal: POST /admin/review/drafts/{id}/publish {reviewer}:
- 409 if any review item is open (list them); 409 if the card has fewer than 3 golden examples.
- Run every golden example through RewardsEngine.evaluate(rules, purchase, state). Any earned != expected_units = 422 with {name, expected, actual, explanation steps} and NOTHING changes.
- All pass = ONE transaction: current published version superseded, this draft published (published_at, published_by), review_event publish. The partial unique index keeps one published version per card even under concurrent publishes.
Also GET /api/v1/cards/{slug}/rules (open, read-only): the published rule set with sources.

Tests first: PublishServiceIT with the demo-bank-gold rules as a draft and these golden examples from F1: Rs 1,500 shopping = 40; Rs 1,500 dining, empty state = 200; Rs 1,500 dining with dining-cap used 2,400 = 140. Every case in the plan, including a concurrent double publish. Do not change any expected number; if one looks wrong, stop and explain.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(core): golden tests and versioned publish (F2-S6)
```

---

## Task 11: Admin review screens (Next.js)

```text
You are working in the PointProof repo. core-api has the full admin API: cards, refresh, failed jobs, review drafts, golden examples, publish (Tasks 2, 3, 9, 10). There is no web/ folder yet.

Read first, and follow them: CLAUDE.md (especially "UI (mandatory for anything a user sees)"), .claude/skills/pointproof-ui/SKILL.md (use only its tokens, type scale and components), .claude/skills/decision-log/SKILL.md, D1 and D5 in docs/decisions/F2-card-knowledge-pipeline.md, and "Task 11" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 11 only.

Goal:
1. Create web/ with Next.js (App Router), TypeScript and Tailwind, theme from the pointproof-ui tokens only (no default Tailwind palette colours, gradients, large radii, decorative badges or emoji).
2. middleware.ts: HTTP Basic auth (ADMIN_UI_USER, ADMIN_UI_PASSWORD) on every /admin route. lib/core.ts calls core-api from the SERVER only with ADMIN_API_TOKEN; the token must never reach the browser (no NEXT_PUBLIC_ variable).
3. Pages: /admin, /admin/cards/new, /admin/cards/[id], /admin/drafts/[id], /admin/jobs, as the plan describes. The draft page is the important one: rules on the left with Approve/Reject, source text on the right with the selected rule's quote highlighted and scrolled into view, "Quote not found in the document" for mismatches, a JSON edit tab, not_stated and not_modelled lists, Publish disabled while items are open, golden failures shown from a 422.
4. highlight(text, spans) returns segments; overlapping spans merge; never dangerouslySetInnerHTML.
5. A "web" job in .github/workflows/ci.yml: lint, typecheck, unit tests, build.

Tests first: Vitest for highlight (5 cases in the plan); Playwright smoke test against a mocked core API (401 without Basic auth, highlight on click, Publish disabled).
Then run the pointproof-ui review gate and attach screenshots of /admin and /admin/drafts/[id] at 360px and 1280px, light and dark.

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat(web): admin review screens (F2-S5)
```

---

## Task 12: Extraction eval, docs and explainer

```text
You are working in the PointProof repo. The whole F2 pipeline works, and I have published my first real cards through the admin page.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, D11 and D12 in docs/decisions/F2-card-knowledge-pipeline.md, docs/explainers/README.md, and "Task 12" in docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md. Work on Task 12 only.

Goal:
1. Export each published card's rule set and citations to evals/extraction/cards/<slug>.expected.json (from the database, never written from memory).
2. evals/extraction/run.py: runs the real extraction code (no cache) on the stored documents, scores field-level precision and recall, rule-key recall and quote match rate per card and overall, writes evals/results/<date>-<model>-<prompt>.json, prints a table and the cost. Unit-test the scoring with two tiny hand-made rule sets (the three cases in the plan).
3. .github/workflows/eval-extraction.yml: on pull requests touching ai-service/prompts/**, ai-service/models.yaml, ai-service/app/extraction/** or schema/**, and workflow_dispatch; needs the ANTHROPIC_API_KEY secret; fails if overall field F1 drops more than 2 points below the latest main result. Not nightly (D12, budget).
4. Ask me before the first real run (about $1.50 for 10 cards). The runner must log its calls as purpose extract and obey the LLM_EXTRACT_BUDGET_USD stop. Put the scores and the cost in the report.
5. Write docs/explainers/F2-card-knowledge-pipeline.md from the MERGED code, following docs/explainers/README.md, with the five bundles listed in the plan, a Mermaid flow per bundle, real code excerpts, the worked example (one Demo Bank Gold refresh from POST /admin/cards to a published version) and the interview questions listed in the plan.
6. Update docs/plan/roadmap.md (F2 done, eval schedule), docs/design/solution-design.md (card_source, refresh, review_event, golden_example, retry ownership) and the CLAUDE.md commands section (worker and web commands).

Decisions: append to docs/decisions/F2-card-knowledge-pipeline.md, decision-log format, continuing the numbering. Challenges: append real problems you hit to docs/challenges/F2-card-knowledge-pipeline.md in the format from docs/challenges/README.md, continuing the numbering; if there were none, say "No challenges". Never invent one. When done: stop. Report "Open assumptions" first, then challenges, then the decision list. Suggested commit: feat: extraction eval and F2 explainer (F2-S7)
```
