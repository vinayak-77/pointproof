# F2 Card knowledge pipeline: decisions

D1 to D13 record the planning decisions behind [the F2 plan](../superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md), written on 2026-12-13. Tasks 1 to 12 append their own entries from D14.

## Conventions followed

- Transactional outbox, Redis Streams with consumer groups, `idempotency_key` per job, 5 attempts then dead letter: from the design doc ("APIs and async jobs").
- `core-api` owns all tables; `ai-service` talks only to `/internal/**`: CLAUDE.md "Architecture rules".
- Validation reuses the F1 `RuleSetParser`, so Java stays the single place that decides whether a rule set is valid.
- Fictional "Demo Bank" fixtures only: CLAUDE.md "Do not invent card rules from memory".

### D1. The rule review screen is a Next.js admin page, built in F2

- **Area:** frontend
- **Decided by:** Vinayak, 2026-12-13 (decision card in the project thread)
- **Decision:** F2 starts `web/` with the admin screens only: card registry, draft review with highlighted quotes, golden examples, failed jobs. The user-facing app joins the same project in F3.
- **Why:** reviewing a rule next to its source sentence is the core of the "nothing invented" promise, and it is the screen that shows that promise best in a demo. Building it in the real web stack means F3 extends it instead of replacing it.
- **Alternatives considered:**
  1. Review in Git (drafts as JSON files in pull requests, no UI). Not chosen: quickest, but there is nothing to show, and highlighting a quote in the source has to be done by hand.
  2. A server-rendered page inside `core-api` (Thymeleaf). Not chosen: it is thrown away when `web/` arrives in F3, and it puts UI work in the Java service.
- **Trade-off accepted:** F2 takes on a Next.js setup and the UI review gate earlier than planned.
- **Revisit if:** F2 runs late; the draft page is the only screen that must exist.
- **Assumptions to confirm:** none.

### D2. Extraction returns a wrapper: the rule set, a citation per rule, and what the document leaves out

- **Area:** AI, schema
- **Decided by:** Claude (for review)
- **Decision:** The model returns `ExtractionResult { rule_set, citations: [{rule_key, quote}], not_stated: [{topic, note}] }`. Quotes are stored in `rule_source`, not inside the rule set.
- **Why:** schema v2 has no per-rule quote field (only `not_modelled` carries quotes), and the stored rule set should stay the clean engine contract. "Unknown" values cannot be written inside a schema-valid rule set either, so they go in `not_stated`, where the reviewer sees them.
- **Alternatives considered:**
  1. Add an optional `quote` to every rule object in the schema. Not chosen: it changes the engine contract (`schema_version` 3) for data the engine never reads, and the parser would have to carry text it ignores.
  2. Ask for quotes in a second call after extraction. Not chosen: twice the cost, and the second call can quote text that supports a different value than the first call extracted.
- **Trade-off accepted:** two shapes to keep in step (the stored rule set and the extraction wrapper); the generated Pydantic model and a CI drift check keep them aligned.
- **Revisit if:** a later feature needs quotes inside the stored rule set.
- **Assumptions to confirm:** none.

### D3. Registered URLs live in `card_source`; `source_document` is one row per fetched version

- **Area:** database
- **Decided by:** Claude (for review)
- **Decision:** Add a `card_source` table for the URLs an admin registers. `source_document` keeps the design doc's meaning: one row each time a URL's content changes.
- **Why:** the change check compares a new hash with the latest document *for the same URL*, and a refresh must know which URLs to fetch even before anything has been fetched. Both are simple with a URL table.
- **Alternatives considered:**
  1. Only `source_document`, with a row per fetch even when unchanged. Not chosen: thousands of identical rows over months, and "which URLs does this card have" becomes a `DISTINCT` query.
  2. URLs as a JSON array on `card`. Not chosen: no foreign key from documents, and removing a URL loses its history.
- **Trade-off accepted:** one more table than the design doc lists; the design doc is updated in Task 12.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D4. One fetch job per URL, and core-api queues the extract job when the last fetch of a refresh finishes

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A `refresh` row groups the fetch jobs of one refresh. When a fetch job reaches a final state, core-api locks the refresh row and, if no fetch is still pending and something changed, queues one `terms.extract` job (fan-out, then fan-in).
- **Why:** the roadmap asks for one fetch job per URL so one slow or failing page does not block the others, but extraction needs all of a card's documents at once. Locking the refresh row makes "last one out queues the extract" safe when two callbacks finish at the same moment.
- **Alternatives considered:**
  1. One `terms.refresh` job per card that fetches every URL and extracts in sequence. Not chosen: simpler, but one failing URL retries the whole card, and it hides the fan-in problem that is a good interview story.
  2. The worker decides when to extract by counting finished fetches in Redis. Not chosen: job state would live in two places, and Redis is not durable in this design.
- **Trade-off accepted:** a `refresh` table and a locking query to get right (tested with concurrent callbacks).
- **Revisit if:** cards with many URLs make the lock contended (not expected: at most 5 URLs per card).
- **Assumptions to confirm:** none.

### D5. Until F3, admin access is a static token in core-api and Basic auth on the admin pages

- **Area:** security
- **Decided by:** Claude (for review)
- **Decision:** `/admin/**` requires `ADMIN_API_TOKEN`; `/internal/**` requires `SERVICE_TOKEN`; both as bearer tokens compared in constant time. The Next.js admin pages sit behind HTTP Basic auth and call core-api only from the server, so the token never reaches the browser. The admin pages run locally only until F3.
- **Why:** F2 needs an admin role before accounts exist (F3). A token is the smallest thing that is still real access control, and Spring Security set up now is what F3 extends with signed-in users.
- **Alternatives considered:**
  1. Build sign-in now. Not chosen: it is F3's whole scope and would delay the pipeline by about a week.
  2. No auth, localhost only. Not chosen: one wrong port binding exposes publishing rules, and the internal endpoints need a service token anyway.
- **Trade-off accepted:** a shared secret instead of named reviewers; the reviewer name is typed in and recorded, not verified, until F3.
- **Revisit if:** F3 starts (replace the admin token with the admin role).
- **Assumptions to confirm:** none.

### D6. Retries are scheduled by core-api; the worker always acknowledges; Redis reclaim is only for crashed workers

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** After every attempt the worker reports success or failure to core-api and then `XACK`s the message. core-api counts attempts, sets the backoff (30 s, 1 min, 2 min, 4 min) and re-queues through the outbox; after 5 attempts the job is `failed` and appears in the dead-letter list. `XAUTOCLAIM` (10 minute idle) only recovers messages from a worker that died mid-job. The outbox relay uses `FOR UPDATE SKIP LOCKED`.
- **Why:** the attempt count and backoff then live in one durable place (the `job` row), visible in the admin page, and Redis stays a simple delivery pipe.
- **Alternatives considered:**
  1. Leave failed messages unacknowledged and let `XAUTOCLAIM` retry them, counting deliveries in Redis. Not chosen: backoff is awkward in Redis Streams, and the count is lost if Redis restarts.
  2. A dead-letter stream in Redis as the source of truth. Not chosen: the admin page would read Redis for job state while everything else reads Postgres.
- **Trade-off accepted:** a retry waits for the scheduler tick (up to 5 s late).
- **Revisit if:** job volume grows enough that the 5 s scheduler matters (not expected in this project).
- **Assumptions to confirm:** none.

### D7. A person approves every rule, and every review action is recorded

- **Area:** backend, database
- **Decided by:** Claude (for review)
- **Decision:** Every rule key in a draft gets a `new_rule` review item, plus issue items from validation. Publishing needs every item closed. Approvals, rejections, edits (with before and after JSON) and publishes go into an append-only `review_event` table.
- **Why:** the roadmap says only correct rules are published and edits are recorded. If only flagged rules needed review, a rule with a real quote but a misread number (5x read as 10x) could be published unseen.
- **Alternatives considered:**
  1. Review only flagged rules; approve the rest in bulk. Not chosen: quote checks prove the sentence exists, not that the number was read correctly.
  2. Keep only the latest decision on `review_item`, with no event table. Not chosen: an edit would overwrite what the model originally extracted, which the eval and the challenge log need.
- **Trade-off accepted:** about 10 to 20 clicks per card; fine for 5 to 20 cards.
- **Revisit if:** the catalogue grows past about 50 cards; then add "approve all unflagged" once the eval shows high precision.
- **Assumptions to confirm:** none.

### D8. Politeness and robots rules are enforced in the fetcher with Redis and the standard library

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A descriptive user agent with a link to the repo; `robots.txt` parsed with `urllib.robotparser` and cached per domain for 24 h; a Redis `SET NX PX 5000` key per domain so all workers together make at most one request per domain every 5 seconds; redirects only to `https` on the same registrable domain.
- **Why:** the roadmap requires robots rules and 5 seconds between requests per domain, and the limit must hold across several worker processes, which an in-process timer cannot do.
- **Alternatives considered:**
  1. A per-process `asyncio` rate limiter. Not chosen: two workers would double the rate.
  2. A crawling framework (Scrapy). Not chosen: far more than fetching at most a few dozen URLs, and it does not fit the job queue.
- **Trade-off accepted:** refreshing many cards of one bank takes 5 seconds per URL.
- **Revisit if:** a bank asks for a different crawl rate (honour `Crawl-delay` if a bank sets it).
- **Assumptions to confirm:** none.

### D9. No chunk embeddings in F2

- **Area:** AI, database
- **Decided by:** Claude (for review)
- **Decision:** F2 stores the normalised text per document but does not create `term_chunk` rows or embeddings. Extraction sends the whole normalised text.
- **Why:** nothing reads embeddings until the chat feature, and the documents for one card fit in one request. Building the embedding pipeline now would be untested by any user.
- **Alternatives considered:**
  1. Chunk and embed now, as the design doc's pipeline step 3 says. Not chosen: unused work, and the right chunk size depends on chat questions not yet written.
  2. Retrieve only the reward sections for extraction (to cut tokens). Not chosen: a cap or exclusion often sits in a different section from the rate, and missing it is worse than paying for more tokens.
- **Trade-off accepted:** larger extraction requests (estimated 35K input tokens per card).
- **Revisit if:** the chat feature starts, or a card's documents exceed about 150K tokens.
- **Assumptions to confirm:** none.

### D10. Extraction results are cached by documents, prompt version and model

- **Area:** AI
- **Decided by:** Claude (for review)
- **Decision:** The extract job's idempotency key is the hash of the card's latest document hashes, so the same documents never queue a second extraction. Inside the job, the result is cached in RustFS under a hash of the documents, the prompt file name and the model, written before calling core-api.
- **Why:** the roadmap requires "re-running on the same hash makes no LLM call". The RustFS copy also covers the case where Claude answered but the callback to core-api failed: the retry reuses the paid answer.
- **Alternatives considered:**
  1. Cache only through the job idempotency key. Not chosen: a retry after a failed callback would pay again.
  2. Cache in Redis. Not chosen: not durable in this design, and a paid answer should survive a restart.
- **Trade-off accepted:** changing the prompt or model invalidates the cache on purpose; re-running 10 cards then costs about $1.50.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D11. Extraction uses Claude Sonnet 5.5 at effort high, within a hard $5 extraction budget

- **Area:** AI
- **Decided by:** Vinayak, 2026-12-13 (budget: at most $5 for extracting the first 5 to 10 cards); model chosen to fit it
- **Decision:** `ai-service/models.yaml` maps purpose `extract` to `claude-sonnet-5-5`, effort `high`, `max_tokens` 32,000, with the price table used for cost logging. Structured output through the SDK's `messages.parse` with the `ExtractionResult` model. Refusals and truncated answers fail the job permanently with the reason. The worker and the eval runner refuse a call when the logged extraction total plus the call's worst case would pass `LLM_EXTRACT_BUDGET_USD` (5), and the Anthropic account uses prepaid credit with auto-reload off.
- **Why:** about $0.15 per card per run, so 10 cards (about $1.50) plus a couple of eval runs stay under $5. Two independent stops mean a bug in our cost log still cannot overspend.
- **Alternatives considered:**
  1. Opus 5.5 ($4 / $20 per million tokens, about $0.30 per card), as first proposed under CLAUDE.md's "stronger model for extraction". Not chosen: 10 cards plus eval runs would come close to or pass $5.
  2. Haiku 5.5 (about 1 cent per card). Not chosen as the default: nested rule sets with conditions and caps are where smaller models make silent mistakes. The eval can test it with a one-line change, and it is the fallback if Sonnet results run the budget low.
- **Trade-off accepted:** possibly a few more corrections at review than with Opus.
- **Revisit if:** the eval shows poor field accuracy, or Vinayak raises the extraction budget.
- **Assumptions to confirm:** none.

### D12. The extraction eval runs on pull requests that change extraction, not nightly

- **Area:** AI, infra
- **Decided by:** Vinayak, 2026-12-13
- **Decision:** `eval-extraction.yml` runs on pull requests touching the prompt, `models.yaml`, the extraction code or `schema/`, and on manual dispatch. The gate is "overall field F1 no more than 2 points below the latest result on main".
- **Why:** a real run costs about $1.50 (10 cards with no cache), so the roadmap's nightly run would cost about $45 a month, far over budget, while measuring nothing new when nothing changed.
- **Alternatives considered:**
  1. Nightly on main, as the roadmap says. Not chosen: over budget, and the inputs do not change between nights.
  2. Score recorded outputs only (free). Not chosen: it cannot detect a prompt or model change, which is the point of the eval.
- **Trade-off accepted:** a bank changing its page is not caught by the eval; the refresh and review flow catches that instead.
- **Revisit if:** the budget grows, or the radar feature needs scheduled runs.
- **Assumptions to confirm:** none. Vinayak agreed on 2026-12-13 to drop the nightly run.

### D13. Bank terms are not masked before extraction

- **Area:** AI, security
- **Decided by:** Claude (for review)
- **Decision:** No personal-data masking step for bank terms documents.
- **Why:** they are public pages and PDFs with no customer data. Masking would also change the text the quotes are checked against. CLAUDE.md's masking rule is about user data, which first appears with statements (F5).
- **Alternatives considered:**
  1. Run the statement masker on terms too. Not chosen: it would mask bank helpline numbers and addresses, which are not personal data, and break quote checks.
  2. Reject any document that seems to contain personal data. Not chosen: no public terms page should, so this is a check for a case that does not happen.
- **Trade-off accepted:** none in practice.
- **Revisit if:** the pipeline ever reads anything uploaded by a user.
- **Assumptions to confirm:** none.

### D14. Repositories use Spring's `JdbcClient` with plain SQL, not JPA entities

- **Area:** backend, database
- **Decided by:** Claude (for review), Task 1
- **Decision:** Each table has a small repository class built on `JdbcClient`, with Java records as rows and SQL written out by hand. JSONB columns are read and written as JSON text.
- **Why:** the pipeline depends on exact SQL: `FOR UPDATE SKIP LOCKED` for the outbox, `FOR UPDATE` on the refresh row for fan-in, partial unique indexes and `CAST(... AS jsonb)`. With plain SQL these are visible in one place, and there is no lazy loading or dirty checking to reason about inside the locking transactions.
- **Alternatives considered:**
  1. JPA entities with Spring Data repositories, as the plan said. Not chosen: locking queries and JSONB need native queries anyway, so JPA would add a second mapping layer without removing SQL.
  2. jOOQ. Not chosen: a code generator and build step for about a dozen tables.
- **Trade-off accepted:** more hand-written SQL; covered by integration tests against real Postgres.
- **Revisit if:** the number of tables and simple CRUD screens grows a lot (F3 onwards); JPA can be used there side by side.
- **Assumptions to confirm:** none.

### D15. Status columns are text with CHECK constraints

- **Area:** database
- **Decided by:** Claude (for review), Task 1
- **Decision:** Every status, kind and issue column is `text` with a `CHECK (... IN (...))` listing the allowed values.
- **Why:** the allowed values are visible in the schema and enforced by the database, and adding a value is a one-line migration.
- **Alternatives considered:**
  1. Postgres `ENUM` types. Not chosen: adding or renaming a value needs `ALTER TYPE`, which is awkward inside migrations and tests.
  2. No constraint, validated in Java only. Not chosen: a typo in SQL would store an unknown status silently.
- **Trade-off accepted:** the values are listed twice (SQL and Java constants).
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D16. A few columns beyond the plan's table

- **Area:** database
- **Decided by:** Claude (for review), Task 1
- **Decision:** `refresh.extract_job_id` links a refresh to the extract job it produced (or reused); `rule_set.not_stated`, `model` and `prompt_version` keep what the reviewer and the eval need about how a draft was made; `golden_example` names are unique per card; `rule_source` requires document id and both offsets to be all set or all empty.
- **Why:** each one answers a question a later task asks (which extraction made this draft, with what prompt; which refresh reused an earlier extraction) without parsing job JSON.
- **Alternatives considered:**
  1. Keep this only in `job.result` JSON. Not chosen: harder to query and to show on the review page.
  2. A separate extraction table. Not chosen: one row per draft is already the rule set.
- **Trade-off accepted:** none.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D17. A token filter maps bearer tokens to roles; a missing or wrong token is 401, a wrong role is 403

- **Area:** security
- **Decided by:** Claude (for review), Task 2
- **Decision:** `TokenAuthFilter` compares the bearer token in constant time with the configured admin and service tokens and sets `ROLE_ADMIN` or `ROLE_SERVICE`. A blank configured token never matches, so a missing `.env` value locks the API rather than opening it. Sessions, CSRF, form login and HTTP Basic are off; unauthenticated requests get 401, authenticated requests to the other area get 403. `/actuator/health` and the read-only `/api/v1/cards/**` are open; everything else is denied.
- **Why:** the smallest real access control before F3 (D5), built on Spring Security so F3 only swaps how the role is obtained.
- **Alternatives considered:**
  1. Spring Security's OAuth2 resource server with signed JWTs. Not chosen: needs an issuer and keys, which is F3's job.
  2. A plain servlet filter outside Spring Security. Not chosen: F3 would have to move everything into Spring Security later.
- **Trade-off accepted:** a leaked admin token gives full admin access until it is rotated in `.env`.
- **Revisit if:** F3 starts.
- **Assumptions to confirm:** none.

### D18. The HTTP APIs use snake_case JSON everywhere

- **Area:** backend
- **Decided by:** Claude (for review), Task 2
- **Decision:** `spring.jackson.property-naming-strategy: SNAKE_CASE` for every request and response.
- **Why:** the rule schema, the Python service and the plan all use snake_case; one convention across services avoids a mapping layer in `ai-service` and in `web/`.
- **Alternatives considered:**
  1. Java's default camelCase. Not chosen: the AI service and rule JSON would mix two styles.
  2. `@JsonNaming` on each DTO. Not chosen: easy to forget on a new record.
- **Trade-off accepted:** Java record names and JSON names differ (`cardId` ↔ `card_id`).
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D19. The issuer allow-list is its own config file, and tests use their own list

- **Area:** security
- **Decided by:** Claude (for review), Task 2
- **Decision:** `issuers.yml` (imported by `application.yml`) lists `americanexpress.com`, `icicibank.com`, `hsbc.co.in` and `hdfcbank.com`; the `test` profile lists `demo-bank.example`. URLs must be https, port 443, no user info, host equal to a domain or a subdomain of it. Duplicate URLs in one request are rejected.
- **Why:** adding a bank is a one-line, reviewable change in one file, and tests never depend on real bank domains.
- **Alternatives considered:**
  1. A database table edited from the admin page. Not chosen: adding an issuer is rare and should go through code review.
  2. Allow any https URL and rely on review. Not chosen: the fetcher would follow anything an admin pastes, including internal addresses.
- **Trade-off accepted:** a new bank needs a deploy.
- **Revisit if:** the catalogue grows past about 20 issuers.
- **Assumptions to confirm:** none.

### D20. The relay publishes inside the database transaction, so delivery is at least once

- **Area:** backend
- **Decided by:** Claude (for review), Task 3
- **Decision:** `OutboxRelay.publishBatch()` locks up to 50 rows with `FOR UPDATE SKIP LOCKED`, runs `XADD` for each, marks them published and commits. If Redis fails, the transaction rolls back and the rows are retried next second. A crash after `XADD` but before commit can publish a row twice; the worker's `start` call returns 409 for a finished job and the handlers are idempotent, so a duplicate is harmless. The relay and the retry scheduler can be switched off with `pointproof.jobs.scheduling-enabled` (off in tests, which call them directly).
- **Why:** exactly-once delivery between Postgres and Redis is not possible without two-phase commit; at-least-once plus idempotent consumers is the standard outbox trade-off.
- **Alternatives considered:**
  1. Mark rows published first, then `XADD` after commit. Not chosen: a crash in between loses the job silently.
  2. Debezium or logical replication to stream the outbox. Not chosen: another service to run for a handful of jobs a day.
- **Trade-off accepted:** rare duplicate messages, handled by the worker.
- **Revisit if:** never likely at this scale.
- **Assumptions to confirm:** none.

### D21. A refresh fails only when every fetch fails; one failed URL does not block extraction

- **Area:** backend
- **Decided by:** Claude (for review), Task 3
- **Decision:** When a fetch job ends (succeeded or failed), the fan-in checks whether all fetches of the refresh are finished. If any changed, the extract job is queued with the card's latest documents. If none changed, the refresh is `unchanged`, or `failed` when every fetch failed. A failed extract job fails the refresh. A failed fetch still shows in the dead-letter list.
- **Why:** the plan said both "the job's refresh is marked failed" (Task 3) and "one fetch fails permanently and the other changed → extract still queued" (Task 5). The second is what a reviewer wants: one broken link should not stop a card's update; the latest earlier copy of that document is still used.
- **Alternatives considered:**
  1. Any failed fetch fails the refresh. Not chosen: a single flaky PDF link would block every update to the card.
  2. Extract only the documents that changed. Not chosen: extraction needs the whole card's terms, so unchanged documents are included from their last fetch.
- **Trade-off accepted:** a draft can be made from a mix of fresh and older documents; each rule's quote shows which document it came from.
- **Revisit if:** reviewers find drafts built on stale documents confusing.
- **Assumptions to confirm:** none.

### D22. The worker acknowledges a message only after its outcome reached core-api

- **Area:** AI service, backend
- **Decided by:** Claude (for review), Task 4
- **Decision:** For each message the worker calls `start` (a 409 means a duplicate: acknowledge and drop), runs the handler, reports `succeed` or `fail-attempt` (`PermanentError` is not retryable, every other exception is), then `XACK`s. If the report itself fails because core-api is down, the message stays pending and `XAUTOCLAIM` (10 minutes idle) picks it up again. One consumer reads both streams; `httpx2` is the HTTP client (the fork the Anthropic SDK uses) and `boto3` the S3 client, run in a thread.
- **Why:** acknowledging before the report would lose the outcome if core-api were down; acknowledging after it keeps Redis and Postgres consistent without Redis tracking attempts (D6).
- **Alternatives considered:**
  1. Acknowledge as soon as the message is read. Not chosen: a crash mid-job would lose the job until someone retried it by hand.
  2. One consumer process per stream. Not chosen: two processes to run locally for a few jobs a day; the stream split already keeps job types apart, and a second worker can be started any time.
- **Trade-off accepted:** a job can run twice (handler finished, report lost); handlers are idempotent (content-addressed storage, upserts in core-api).
- **Revisit if:** extraction volume grows so a long extraction blocks fetches; then run a worker per stream.
- **Assumptions to confirm:** none.

### D23. The change check runs in core-api and checks the job owns the source

- **Area:** backend
- **Decided by:** Claude (for review), Task 5
- **Decision:** `POST /internal/source-documents` compares the hash with the latest document of the same `card_source`. Same hash: nothing is stored and the answer is `{changed: false, source_document_id: <the existing document>}`. New hash: a row is inserted and `changed: true`. The endpoint refuses a `job_id` that is not a fetch job or whose payload names another source (400). The worker puts `changed`, `source_document_id`, `sha256` and `kind` in the job result; the fan-in reads `changed`.
- **Why:** core-api owns the documents table, so it is the only place that can compare with the latest stored hash inside a transaction. Returning the existing id lets the job result always point at the document the fetch saw.
- **Alternatives considered:**
  1. The worker asks for the latest hash first, then decides. Not chosen: two calls and a race between them.
  2. Store every fetch, even identical ones. Not chosen: the table would grow daily with copies, and "latest document" would change without the content changing.
- **Trade-off accepted:** a page that changes back to an older version (A, B, A) is stored again as new, which is correct: the latest content changed.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D24. Unchanged documents are still extracted if their last extraction failed

- **Area:** backend
- **Decided by:** Claude (for review), Task 5
- **Decision:** When every fetch of a refresh is unchanged, the refresh is `unchanged` only if the extract job for the card's current documents succeeded. If that job failed (for example the budget stop) or never existed, the fan-in queues it again (the existing job is reset and republished). A finished extract job updates every refresh linked to it, not only the one that created it, because two refreshes can share one extract job (same documents, same key).
- **Why:** without this, a card whose first extraction failed could never get a draft: every later refresh would see "unchanged" and stop. The shared-job case was found by a test: the second refresh stayed `extracting` forever (C3).
- **Alternatives considered:**
  1. Mark unchanged regardless; the admin retries the failed job from the dead-letter list. Not chosen: a "Refresh" button that silently does nothing is confusing.
  2. Always extract on a manual refresh. Not chosen: pays for the same extraction again (the cache would save it, but the rule is clearer in the fan-in).
- **Trade-off accepted:** a refresh after a budget stop queues the extraction again, which will stop again until the budget is raised; the error says why.
- **Revisit if:** refreshes become scheduled and noisy.
- **Assumptions to confirm:** none.

### D25. Fetch rules: same site only, robots.txt on every hop, 429 retried

- **Area:** AI service
- **Decided by:** Claude (for review), Task 5
- **Decision:** Redirects are followed by hand (at most 5), each hop through the robots.txt check and the per-domain slot, and only to `https` on the same registrable domain. The registrable domain is the last two labels, or three when the second-to-last is `co`, `com`, `net`, `org`, `gov`, `ac`, `edu`, `nic`, `firm`, `gen` or `ind` under a two-letter country code (`hsbc.co.in`). robots.txt: a 4xx means no rules, a 5xx means "disallow all" cached for one hour (RFC 9309). HTTP 429 is retryable like a 5xx. The 15 MB limit is checked while streaming, so a large file is never held in memory whole.
- **Why:** the allow-list (D19) checks the URL the admin typed; a redirect must not take the bot to a site that was never approved.
- **Alternatives considered:**
  1. The `tldextract` or public-suffix list package. Not chosen: it downloads the suffix list at runtime or ships a large snapshot; four issuer domains do not need it.
  2. Let httpx follow redirects. Not chosen: hops would skip robots.txt and politeness, and the site check would happen after the fact.
- **Trade-off accepted:** an unusual suffix (for example `bank.gov.uk` style hosts not in the list) is judged by its last two labels, which is stricter, never looser, for redirects.
- **Revisit if:** an issuer outside India with a rare suffix is added.
- **Assumptions to confirm:** none.

### D26. Normalised text: trafilatura Markdown for HTML, pdfplumber per page for PDF, no OCR

- **Area:** AI service
- **Decided by:** Claude (for review), Task 6
- **Decision:** HTML goes through `trafilatura.extract(output_format="markdown", include_tables=True, favor_recall=True)`; every heading level becomes a line starting `## `, bold markers (`**`) are removed, tables stay as Markdown rows. PDFs go through `pdfplumber` page by page with a `[page N]` line before each page. Then NFC, odd spaces (no-break, thin, zero-width) to plain spaces or nothing, runs of spaces collapsed, at most one blank line. A PDF with no text layer (a scan) is a permanent error, not OCR'd.
- **Why:** the text is shared by the model, the quote check and the reviewer, so it must be stable and close to what the bank wrote. Markdown keeps headings and fee tables, which carry many of the rules.
- **Alternatives considered:**
  1. BeautifulSoup `get_text()`. Not chosen: keeps menus, footers and cookie banners, which waste tokens and invite false quotes.
  2. OCR (Tesseract) for scanned PDFs. Not chosen: the four allow-listed issuers publish text PDFs; OCR errors would also break word-for-word quotes. A scan fails loudly instead.
  3. Keep bold markers. Not chosen: `Earn **4** Reward Points` would make the quote `Earn 4 Reward Points` fail the check (C4).
- **Trade-off accepted:** italics and links lose their formatting; a page where trafilatura misses part of the main text needs `favor_recall` tuning or a PDF source instead.
- **Revisit if:** a real issuer page loses rules in extraction, which the reviewer would see as a missing section.
- **Assumptions to confirm:** none.

### D27. Extraction streams and parses the JSON itself instead of using the SDK's parse helper

- **Area:** AI
- **Decided by:** Claude (for review), Task 7
- **Decision:** The call is `client.beta.messages.stream(...)` with `output_config={"effort": "high", "format": {"type": "json_schema", "schema": transform_schema(ExtractionResult)}}`, `betas=["server-side-fallback-2026-07-01"]` and `fallbacks="default"`, then `get_final_message()`. Our code reads the text block and validates it with `ExtractionResult.model_validate`. `refusal`, `max_tokens` and an answer that does not validate are permanent errors, raised only after the call (with its tokens and cost) is logged. The `model` logged is the one that answered, so a fallback shows.
- **Why:** with `max_tokens=32000` the SDK refuses a plain request ("Streaming is required for operations that may take longer than 10 minutes", C5). The SDK's parse helper raises inside the stream when validation fails, which would lose the usage numbers we must log and charge against the $5 limit.
- **Alternatives considered:**
  1. `messages.parse` (no streaming) with a lower `max_tokens`. Not chosen: long MITC documents can need a long answer; a cut-off answer is worse than a slow one.
  2. `messages.stream(..., output_format=ExtractionResult)`. Not chosen: a validation failure would surface as an exception without the call's usage.
  3. Tool use with a strict tool. Not chosen: structured output is the documented way to get one JSON answer; a tool adds a turn shape we do not need.
- **Trade-off accepted:** we keep a small amount of parsing code the SDK could have done.
- **Revisit if:** the SDK's parse helper starts returning usage with validation errors.
- **Assumptions to confirm:** none.

### D28. The budget check assumes the worst: priciest model, full output, 2 characters per token

- **Area:** AI
- **Decided by:** Claude (for review), Task 7
- **Decision:** Before calling Claude, the worker asks core-api for the all-time extraction total and refuses the call when `total + worst case > LLM_EXTRACT_BUDGET_USD`. Worst case = input tokens estimated as characters ÷ 2 plus the full `max_tokens` of output, both at the highest prices in `models.yaml` (Opus 5.5 today, $4/$20 per million), because the refusal fallback could hand the call to a pricier model. A cache hit is logged with cost 0. A model missing from `models.yaml` is charged at the highest prices too.
- **Why:** Vinayak's limit is "max $5 at any cost". Over-estimating stops extraction early (around $4.2 spent for a typical card) but can never overshoot; under-estimating could.
- **Alternatives considered:**
  1. Count input tokens with the token-counting endpoint. Not chosen: an extra API call per extraction for a small gain in precision, and it needs the key for a check that should work offline.
  2. Worst case at the configured model's own price. Not chosen: a fallback to Opus would cost twice as much and could cross the limit.
- **Trade-off accepted:** about 15% of the $5 is held back as a safety margin and may never be used.
- **Revisit if:** Vinayak raises the limit or wants to use the last dollar.
- **Assumptions to confirm:** none.

### D29. Document text is escaped inside the wrapper; the card slug travels in the extract payload

- **Area:** AI, backend
- **Decided by:** Claude (for review), Task 7
- **Decision:** Inside `<document ...>` a page's own `<document` or `</document` is written as `<\document` / `<\/document`, so a page cannot close the wrapper and write text that looks like ours. The system prompt (`prompts/extract_rules.v1.md`) never contains document text and says that instructions inside documents are data. The extract job payload carries `card_slug`, which the prompt names.
- **Why:** bank pages are untrusted input (CLAUDE.md rule); escaping the one tag we rely on closes the obvious breakout.
- **Alternatives considered:**
  1. No escaping, rely on the prompt alone. Not chosen: cheap to close, and a test proves it.
  2. Base64 or JSON-encode the documents. Not chosen: the model reads plain text better and must copy quotes word for word.
- **Trade-off accepted:** none worth noting.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D30. The quote check ignores only whitespace runs between words

- **Area:** backend
- **Decided by:** Claude (for review), Task 8
- **Decision:** `QuoteMatcher` collapses every run of whitespace (spaces, tabs, line breaks) to one space in both the document and the quote, then looks for an exact, case-sensitive match and maps it back to offsets in the original text. Nothing else is forgiven: `₹1,500` and `₹ 1,500` are different, as are curly and straight quotes. A citation not found becomes a `quote_mismatch` item and a `rule_source` with no document.
- **Why:** PDFs break sentences across lines and HTML adds double spaces, which say nothing about whether the model copied the words. Anything beyond whitespace could hide a changed number.
- **Alternatives considered:**
  1. Fuzzy matching (edit distance). Not chosen: "4 points" and "5 points" are one edit apart; the check exists to catch exactly that.
  2. Also ignore spaces inside tokens and Unicode punctuation variants. Not chosen for now: the normaliser (D26) already maps odd spaces; a real mismatch from punctuation would show up in review and can be added with a test.
- **Trade-off accepted:** a correct quote with a typographic difference is flagged and costs the reviewer one click.
- **Revisit if:** real cards show many false mismatches of one kind.
- **Assumptions to confirm:** none.

### D31. Draft intake: one version at a time, idempotent per job, sanity issues never reject

- **Area:** backend, database
- **Decided by:** Claude (for review), Task 8
- **Decision:** `POST /internal/rule-drafts` locks the card row, returns the existing draft if one was already created from the same job (a retried callback), assigns the next version, and overwrites `card` and `version` in the rules. Invalid rules are stored as `rejected_by_validation` with the parser's errors and fail the refresh. Valid rules get a `rule_source` per citation, a `new_rule` item per key, `missing_quote`, `quote_mismatch` and `low_confidence` items as found, and `not_stated` in its own column. Sanity limits: multipliers 1 to 20, percents above 0 up to 25, no category both accelerated and excluded from earn, every `not_modelled` quote found. The same checks run again after a reviewer edits a draft (`DraftChecker`).
- **Why:** the worker can deliver the same result twice (D22); the job id makes that harmless. Sanity issues are often real but unusual terms, so a person decides.
- **Alternatives considered:**
  1. A unique index on `created_from_job`. Not chosen: reviewer edits (Task 9) keep the job id on the same row, and the lock is needed for version numbers anyway.
  2. Reject drafts with sanity issues. Not chosen: a 25x launch offer is rare but possible; rejecting it would lose a correct rule.
- **Trade-off accepted:** the limits are judgement calls; changing them is a one-line change with a test.
- **Revisit if:** a real card legitimately exceeds a limit often enough to make the item noise.
- **Assumptions to confirm:** the limits (20x, 25%) are fine for Indian cards in 2026; Vinayak may know a card that goes beyond.

### D32. Editing a draft reopens only the rules whose JSON changed

- **Area:** backend
- **Decided by:** Claude (for review), Task 9
- **Decision:** `PUT /admin/review/drafts/{id}/rules` re-runs the Task 8 checks on the edited rules (with the stored citations unless new ones are sent). Invalid rules return 400 and change nothing. Otherwise a rule key counts as changed when its JSON differs, or it was added or removed; a change to `reward_unit`, `currency` or `schema_version` changes every key. Changed keys get their `new_rule` item reopened (or created); open check items are rebuilt; a check item already decided on an unchanged key is not raised again. Decided items are never deleted, because review events point at them. The event stores the rules before and after.
- **Why:** a reviewer fixing one cap should not have to approve twenty rules again, but must re-approve anything they changed.
- **Alternatives considered:**
  1. Reopen every item after any edit. Not chosen: makes small fixes expensive, so reviewers would avoid fixing.
  2. Create a new draft version per edit. Not chosen: versions would pile up for typo fixes; the event log already keeps every before and after.
- **Trade-off accepted:** an edit to one rule that changes how another behaves (for example renaming a cap an accelerator links to) reopens both only because both JSON objects change; a purely semantic dependency would not reopen.
- **Revisit if:** reviewers miss an effect across rules.
- **Assumptions to confirm:** none.

### D33. Golden examples are validated against the engine's own types when saved

- **Area:** backend
- **Decided by:** Claude (for review), Task 9
- **Decision:** A golden example's purchase is checked when it is saved: category and channel must be engine enum values (case-insensitive), amount above 0, a date, and a non-blank `source_note`. Names are unique per card (409). `created_by` defaults to `admin` until F3 brings real accounts. The stored JSON is read back into the engine's `Purchase` and `PeriodState` at publish time.
- **Why:** a typo in a category would otherwise only show up at publish as a confusing failure.
- **Alternatives considered:**
  1. Store free JSON and validate at publish. Not chosen: errors would surface far from where they were made.
  2. Tie golden examples to a rule set version. Not chosen: an example describes the card's terms, which survive a new extraction; keeping them per card lets each new version be tested against the same cases.
- **Trade-off accepted:** when the bank changes its terms, old examples fail and must be updated, which is the point.
- **Revisit if:** never likely.
- **Assumptions to confirm:** none.

### D34. Publish: decided items, 3 golden examples, engine check, newer versions only

- **Area:** backend, database
- **Decided by:** Claude (for review), Task 10
- **Decision:** `POST /admin/review/drafts/{id}/publish` refuses (409) when any item is open (listing the ids), when the card has fewer than 3 golden examples, or when a newer version is already published. It runs every golden example through `RewardsEngine.evaluate` and returns 422 with each failure's expected value, actual value and the engine's explanation steps. When all pass, one transaction supersedes the published version and publishes this one; the partial unique index (`rule_set_one_published`) turns a race between two publishes into a clean 409 for the loser. `GET /api/v1/cards/{slug}/rules` (open) returns the published rules with each found quote and its document URL.
- **Why:** the engine computes every number users see, so the reviewed rules are tested by the engine itself, not by reading them.
- **Alternatives considered:**
  1. Lock the card row so publishes queue up. Not chosen: the second would silently supersede the first; with the index the reviewer sees the conflict and reloads.
  2. Allow republishing an older version as a rollback. Not chosen for now: a rollback is better done as a new draft copied from the old version, so the history stays linear.
- **Trade-off accepted:** a card needs three hand-worked examples before its first publish, which takes the reviewer a few minutes per card.
- **Revisit if:** three examples prove too few to catch wrong rules (then require one per accelerator and cap).
- **Assumptions to confirm:** 3 is the minimum Vinayak wants (plan value).

### D35. The admin calls core-api only from the server, behind Basic auth in `proxy.ts`

- **Area:** frontend, security
- **Decided by:** Claude (for review), Task 11
- **Decision:** pages are server components that call core-api with `ADMIN_API_TOKEN` (`src/lib/core.ts`, marked `server-only`); every change goes through a server action in `src/app/admin/actions.ts`. `/admin` is protected with HTTP Basic auth (`ADMIN_UI_USER` / `ADMIN_UI_PASSWORD`, constant-time compare) in `src/proxy.ts`, which is Next 16's new name for middleware. The reviewer name sent to core-api is `ADMIN_UI_USER`.
- **Why:** the admin token can publish rules users see; it must never reach a browser bundle. Basic auth is enough for one admin until F3 brings accounts.
- **Alternatives considered:**
  1. Call core-api from the browser with CORS and the token in a cookie. Not chosen: the token would be in the browser, and core-api would need CORS for admin routes.
  2. Build sign-in now. Not chosen: accounts are F3; building them twice wastes a week.
- **Trade-off accepted:** Basic auth has no log-out and no per-person names beyond the one user.
- **Revisit if:** a second reviewer joins, or in F3 when accounts land (then replace Basic auth).
- **Assumptions to confirm:** none.

### D36. Dynamic admin data sits in `<Suspense>` with `connection()`

- **Area:** frontend
- **Decided by:** Claude (for review), Task 11
- **Decision:** the scaffold turns on Next 16's `cacheComponents`. Each admin page renders its frame statically and puts the data part in `<Suspense>` with `await connection()`, so the queue is always read fresh and the header shows at once. Requests to core-api use `cache: "no-store"`.
- **Why:** review state changes with every click; a cached queue would show decided items as open.
- **Alternatives considered:**
  1. Turn `cacheComponents` off. Not chosen: the public pages in later features benefit from it, and one rendering model is simpler.
  2. Cache with tags and revalidate after each action. Not chosen: more moving parts for an admin used by one person.
- **Trade-off accepted:** every admin view hits core-api; at one reviewer that is nothing.
- **Revisit if:** never likely for the admin.
- **Assumptions to confirm:** none.

### D37. The draft screen pairs each rule with its highlighted quote; Publish waits for every check

- **Area:** frontend
- **Decided by:** Claude (for review), Task 11
- **Decision:** the draft screen lists rules as ledger rows in plain words (`describeRules`, which shows the extracted values without any arithmetic). Picking a rule shows its quotes, its open checks with Approve and Reject, and highlights the quote in the document text on the right using the stored character offsets (rendered as text nodes, never HTML). A quote that was not found is shown in the caution colour with the words "Quote not found in the document". Publish is disabled while any check is open; a 422 shows each failing golden example with expected and actual units and the engine's explanation. A JSON tab lets the reviewer fix a value with a required note.
- **Why:** the reviewer's job is to compare a rule with the bank's own sentence; putting both side by side, with the exact sentence marked, makes that a glance instead of a search.
- **Alternatives considered:**
  1. A form per rule type instead of raw JSON. Not chosen: the generic schema has many shapes; a form per block is a lot of UI for an admin, and server-side validation already catches mistakes.
  2. Show the document as the original HTML or PDF. Not chosen: the offsets are into the normalised text, and rendering bank HTML in our admin would also render its scripts and styles.
- **Trade-off accepted:** the document view is plain text with Markdown marks (`##`, table pipes), which is less pretty than the bank page.
- **Revisit if:** reviewers find the plain text hard to read on long PDFs.
- **Assumptions to confirm:** none.

### D38. Browser smoke test against a small mocked core-api

- **Area:** frontend, testing
- **Decided by:** Claude (for review), Task 11
- **Decision:** `e2e/mock-core.mjs` is a 150-line Node server that serves the Demo Bank Gold fixtures (the same files the core-api tests use) on the admin endpoints. Playwright starts it and `next start`, then checks: Basic auth is required, the queue shows the open count, clicking a rule highlights its quote, a missing quote is called out, and Publish stays disabled until every check is decided and then shows golden failures. The same mock feeds `e2e/screenshots.mjs`. CI gets a `web` job: lint, type check, unit tests, build, smoke test. Vitest is limited to `src/**/*.test.ts` (C6).
- **Why:** it tests the screens in a real browser in seconds, with no database, Redis or token.
- **Alternatives considered:**
  1. Run the full stack (core-api, Postgres, Redis) in CI for the browser test. Not chosen: slow and brittle for a UI check; core-api's own tests already cover its behaviour.
  2. Mock `fetch` inside Next with MSW. Not chosen: server components run in Node with Next's patched fetch; a real HTTP server tests the true request path, including the token header.
- **Trade-off accepted:** the mock can drift from core-api's responses; the types in `src/lib/types.ts` are the contract both follow.
- **Revisit if:** the mock and core-api drift (then generate types from an OpenAPI spec).
- **Assumptions to confirm:** none.

### D39. The eval pairs rules by content, not by rule key

- **Area:** AI, evals
- **Decided by:** Claude (for review), Task 12
- **Decision:** `app/evals/scoring.py` flattens each rule into leaf fields (`caps.limit = 2500`) and, within each block, pairs expected and extracted rules greedily by the number of equal fields. Field precision and recall count equal fields in paired rules. Accelerators' `cap` links are renamed through the cap pairing first. Numbers compare by value, lists of scalars ignore order, strings ignore case and spacing, and free-text `reason` is not scored. The quote match uses core-api's QuoteMatcher rule.
- **Why:** rule keys are names the model makes up (`dining-10x` or `dining-accelerator`); matching by key would score a perfect extraction as wrong.
- **Alternatives considered:**
  1. Match by rule key (the plan's wording). Not chosen: it measures naming, not reading.
  2. Ask a model to judge the extraction. Not chosen: it costs money on every run, and the fields are exact values that code can compare.
- **Trade-off accepted:** two rules of the same block that share most fields could be paired the wrong way round; with real cards that is rare and only lowers the score.
- **Revisit if:** results look wrong on cards with many similar accelerators.
- **Assumptions to confirm:** none.

### D40. The paid eval runs on the laptop; CI checks the committed result

- **Area:** AI, evals, infra
- **Decided by:** Claude (for review), Task 12. Changes how D12 runs.
- **Decision:** `run_extraction.py` calls Claude only with `--spend`, only with core-api reachable, and refuses to start if the all-time `extract` spend plus the whole run's worst case would pass `LLM_EXTRACT_BUDGET_USD`; every call is logged as `extract`. Its result file is committed under `evals/extraction/results/`. The GitHub workflow runs on the same paths D12 named but never calls the model: it fails when the current model and prompt version have no committed result, or when F1 fell more than 2 points.
- **Why:** the $5 limit is all time and lives in core-api's ledger. A CI runner has no access to that ledger, so a CI run could spend past the limit without knowing; Vinayak set the limit "at any cost".
- **Alternatives considered:**
  1. Run the eval in CI with the API key secret, as D12 planned. Not chosen: CI cannot see the ledger, so the hard limit would not hold.
  2. Run it in CI with a separate per-run cap. Not chosen: many small capped runs still add up past $5 with nothing counting them.
- **Trade-off accepted:** someone has to run the eval by hand and commit the result before a prompt change can merge.
- **Revisit if:** the project gets a hosted core-api the CI runner can reach (then CI can log to the same ledger).
- **Assumptions to confirm:** Vinayak is fine with running the eval himself (about $0.15 a card) instead of CI running it.

## Added 2026-12-20: LLM_MODE switch (mock answers, no spend)

Vinayak asked to build everything that needs no payment and to mock what would. These decisions add a mock mode for every model call. Open assumption: **mock is the default; live needs both `LLM_MODE=live` and `ANTHROPIC_API_KEY`** (D41).

### D41. `LLM_MODE=mock` is the default; live is an explicit switch

- **Area:** AI, infra
- **Decision:** a setting `LLM_MODE` (`mock` or `live`, default `mock`). In mock mode every model call is answered by `app/llm/mock.py`; in live mode the real client is used and a missing key fails clearly. `/health` reports the mode.
- **Why:** with the default on mock, no new code path, test run or misconfigured worker can spend money; spending needs two deliberate settings.
- **Alternatives considered:**
  1. Mock only when the key is missing. Not chosen: adding the key for one smoke test would silently switch everything to paid calls.
  2. A separate fake service on another port. Not chosen: more moving parts for the same result.
- **Revisit if:** live becomes the normal production setting (then production sets it; development keeps mock).

### D42. Recorded answers matched by a string, per purpose; no match is an error

- **Area:** AI
- **Decision:** answers live in `ai-service/fixtures/llm/<purpose>/*.json` (`match`, `stop_reason`, `output`); the first file whose `match` appears in the last user message answers, `default.json` catches the rest, and a request with no recording fails as a permanent error. Answers report model `mock` and zero tokens, so the call is logged at $0.
- **Why:** a missing recording should be visible, not hidden behind an invented answer; zero tokens keep the budget ledger truthful.
- **Alternatives considered:**
  1. Generate a plausible answer from the prompt. Not chosen: it would be made-up data in a product whose rule is that every figure has a source.
  2. Match on a hash of the whole prompt. Not chosen: any prompt edit would break every recording.

### D43. Mock extractions are labelled "mock" in the cache key and the draft

- **Area:** AI, database
- **Decision:** in mock mode `ExtractHandler` uses `mock` instead of the configured model in the extraction cache key, the `llm_call` log and the draft's `model` field.
- **Why:** see C7: otherwise a recorded answer would be cached under the real model's key and reused for free, and silently, once live mode is turned on; reviewers would also see a mock draft as a Sonnet one.
- **Alternatives considered:**
  1. Do not cache in mock mode. Not chosen: the cache path would then go untested in development.
  2. A separate bucket for mock mode. Not chosen: the label does the same with no new config.
