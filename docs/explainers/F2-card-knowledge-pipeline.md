# F2 explainer: the card knowledge pipeline

**Tasks covered:** F2 Tasks 1 to 12 (stories F2-S1 to F2-S6).
**Code:** `core-api/app/src/main/java/com/pointproof/core/{card,job,pipeline,review,catalog,llm}`, `ai-service/app/{fetch,normalise,extraction,evals,worker}`, `web/src/app/admin`, `evals/extraction/`.
**Plan:** [`docs/superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md`](../superpowers/plans/2026-12-13-f2-card-knowledge-pipeline.md).
**Decisions:** [`docs/decisions/F2-card-knowledge-pipeline.md`](../decisions/F2-card-knowledge-pipeline.md) (D1 to D40).
**Challenges:** [`docs/challenges/F2-card-knowledge-pipeline.md`](../challenges/F2-card-knowledge-pipeline.md) (C1 to C6).

## Bundles

| # | Bundle | Tasks | The question it answers |
|---|---|---|---|
| 1 | Registry and jobs | 1 to 3 | How do we ask for a card's terms to be read, reliably, across two services? |
| 2 | Fetch and normalise | 4 to 6 | How do we get a bank's page politely and turn it into one plain text everyone reads? |
| 3 | Extraction | 7 | How does Claude turn that text into rules with quotes, within $5 all time? |
| 4 | Validation, review and publish | 8 to 11 | How do we catch invented rules and make sure a person and the engine both agree before users see anything? |
| 5 | Measuring it | 12 | How do we know a prompt change made extraction better, not worse? |

## Big picture

F1 built an engine that computes rewards from rules. F2 fills that engine with real rules. An admin adds a card with the URLs of its terms pages; the system fetches them, Claude reads them and writes rules in the F1 schema with the exact sentence behind each one, code checks every quote and value, a person approves each rule next to the bank's sentence, and the engine must reproduce hand-worked examples before the version goes live.

The rule that shapes all of it: **the LLM never produces a reward number.** Claude only extracts what the terms say. The engine computes, and a person decides.

```mermaid
flowchart LR
  A[Admin adds card<br/>web /admin] --> B[core-api<br/>card, refresh, fetch jobs + outbox]
  B -->|Redis stream jobs:terms.fetch| C[ai-service worker<br/>fetch + store raw]
  C -->|/internal/source-documents| B
  B -->|last fetch done, something changed| D[extract job]
  D -->|Redis stream jobs:terms.extract| E[ai-service<br/>normalise + Claude + cost log]
  E -->|/internal/rule-drafts| F[core-api<br/>schema, quotes, sanity checks]
  F --> G[Review queue<br/>web /admin/drafts]
  G -->|all approved| H[Publish<br/>golden examples through the engine]
  H --> I[GET /api/v1/cards/slug/rules]
```

## 1. Registry and jobs (Tasks 1 to 3)

**Files:** `card/*`, `job/*`, `V1__card_pipeline.sql`, `ai-service/app/worker/*`, `core_client.py`.

**Why it exists.** Fetching and extracting are slow and can fail, and they run in a second service. We need: a record of what was asked, work that survives crashes, retries with backoff, and no lost or doubled work.

**How it works.**

- `POST /admin/cards` creates the card, its `card_source` URLs (only allow-listed issuer domains, D19), a `refresh` row and one `terms.fetch` job per URL, all in one transaction.
- Each job also gets an **outbox** row in the same transaction. A scheduler (`OutboxRelay`) publishes unpublished rows to Redis Streams. Writing the job and "send it" together means a crash can never leave a job that nobody will ever run (D20).

```java
// core-api job/OutboxRelay.java
@Transactional
public int publishBatch() {
    List<OutboxRow> rows = outbox.lockUnpublished(BATCH);
    for (OutboxRow row : rows) {
        String type = jobs.find(row.jobId()).map(Job::type).orElse("unknown");
        redis.opsForStream().add(StreamRecords.newRecord().in(row.stream())
                .ofMap(Map.of("job_id", Long.toString(row.jobId()), "type", type)));
        outbox.markPublished(row.id());
    }
    return rows.size();
}
```

- The worker reads the stream in a consumer group, calls `POST /internal/jobs/{id}/start` (409 if already finished, so a doubled message is harmless), runs the handler, then calls `succeed` or `fail-attempt`.
- **Core owns retries (D6):** a retryable failure waits 30s × 2^(n−1) and is re-queued by a scheduler; the fifth failure, or a permanent error, marks the job `failed` and it shows on the admin's Failed jobs page with a Retry button.
- Two tokens: `ADMIN_API_TOKEN` for `/admin/**`, `SERVICE_TOKEN` for `/internal/**`; neither works on the other's routes (D5).

## 2. Fetch and normalise (Tasks 4 to 6)

**Files:** `ai-service/app/fetch/*`, `app/normalise/normalise.py`, `pipeline/SourceDocumentIntake.java`, `card/RefreshCoordinator.java`.

**Fetching politely (D25).** One request at a time per bank domain (a Redis `SET NX PX` lock), robots.txt checked and cached for 24 hours, https only, at most 5 redirects and only within the same registrable domain, a 15 MB limit and a 30 second timeout. 429 and 5xx are retryable; other 4xx are permanent.

```python
# ai-service app/fetch/fetcher.py (inside the redirect loop)
if urlsplit(target).scheme != "https" or registrable_domain(_host(target)) != home:
```

**Change check (D23).** The worker stores the raw bytes once in RustFS under `raw/{sha256}` and reports the hash. Core compares it with the latest document for that URL: same hash means `changed: false` and no new row.

**Fan-in.** A card has several URLs, so several fetch jobs. Only the last one to finish decides what happens, under a row lock on the refresh:

```java
// core-api card/RefreshCoordinator.java
List<Job> fetches = jobs.findByRefresh(refresh.id(), Job.FETCH);
if (fetches.stream().anyMatch(j -> !j.isFinal())) {
    return; // not the last one out
}
boolean anyChanged = fetches.stream().anyMatch(this::changed);
boolean allFailed = fetches.stream().allMatch(j -> "failed".equals(j.status()));
if (allFailed) {
    refreshes.updateStatus(refresh.id(), "failed");
    return;
}
if (!anyChanged && alreadyExtracted(refresh.cardId())) {
    refreshes.updateStatus(refresh.id(), "unchanged");
    return;
}
queueExtract(refresh);
```

The extract job's key is `extract:{card_id}:{sha256 of the sorted document hashes}`, so two refreshes over the same documents share one job and we never pay twice (C3 is the bug this sharing caused, and its fix). Unchanged documents whose last extraction failed are extracted again (D24).

**Normalising (D26).** HTML goes through trafilatura to Markdown-like text; PDFs through pdfplumber with `[page N]` markers; then Unicode NFC and odd spaces cleaned. Bold markers are removed because banks bold the very numbers we quote (C4):

```python
# ai-service app/normalise/normalise.py
return "\n".join(lines).replace("**", "")
```

The worker sends this text to core (`PUT /internal/source-documents/{id}/text`) **before** calling Claude, so the model, the quote check and the reviewer all read the same characters.

## 3. Extraction (Task 7)

**Files:** `ai-service/app/extraction/*`, `prompts/extract_rules.v1.md`, `models.yaml`.

**Why it exists.** Reading card terms into the F1 schema is the one job an LLM is good at here. Everything around it is about trust and cost.

**How it works.**

- **Prompt:** the system prompt explains the schema and the rules (quote every rule word for word, put clauses the schema cannot express in `not_modelled`, list what the terms do not say in `not_stated`). Bank text goes only in the user message, wrapped in `<document>` tags with any look-alike tags escaped, so a page cannot pose as instructions (D29).
- **Output:** structured outputs with the JSON Schema of `ExtractionResult` (rule set + citations + not_stated); the rule set model is generated from `schema/` so both services share one definition.
- **Call:** Sonnet 5.5, effort high, `max_tokens` 32,000, streamed because the SDK refuses a plain request that long (C5), with server-side refusal fallback. We parse and validate the answer ourselves after logging usage, so a broken answer is still charged (D27).
- **Cost control (D11, D28):** before every call, the all-time `extract` spend from core's `llm_call` ledger plus this call's worst case (characters ÷ 2 at the priciest input price, plus `max_tokens` at the priciest output price) must stay under `LLM_EXTRACT_BUDGET_USD` ($5):

```python
# ai-service app/extraction/extract.py
spent = await self._core.llm_total_usd(PURPOSE)
worst = worst_case_micros(self._models.prices, len(system) + len(user), task.max_tokens)
spent_micros = int(spent * 1_000_000)
if spent_micros + worst > self._budget_micros:
    raise PermanentError(...)
```

- **Mock mode (D41 to D43, added 2026-12-20):** `LLM_MODE=mock`, the default, answers the call from `ai-service/fixtures/llm/extract/*.json` (the recording whose `match`, here `Card slug: demo-bank-gold.`, appears in the user message) with model `mock` and zero tokens, so it is logged at $0. The cache key and the draft then say `mock`, never the real model (C7). `LLM_MODE=live` with `ANTHROPIC_API_KEY` uses the real API.
- **Cache:** the result is stored at `extractions/{sha256(sorted doc hashes + prompt version + model)}.json` before core is called, so a retried callback never pays again.

## 4. Validation, review and publish (Tasks 8 to 11)

**Files:** `pipeline/{DraftIntake,DraftChecker,QuoteMatcher,SanityChecker,RuleKeys}.java`, `review/*`, `catalog/PublicCardController.java`, `web/src/app/admin/*`.

**Why it exists.** A model can invent a rule, misread a number, or quote a sentence that is not there. Three layers catch that: code, a person, and the engine.

**Code checks on intake (D31).** `POST /internal/rule-drafts` locks the card, gives the draft the next version, and:

1. parses the rules with the F1 `RuleSetParser`; invalid rules become `rejected_by_validation` with the errors, and no review items;
2. checks every quote against the stored text with `QuoteMatcher` (case-sensitive, whitespace runs count as one space, offsets mapped back to the original text, D30);
3. runs sanity checks: multipliers 1 to 20, percent above 0 and at most 25, a category both accelerated and excluded, a `not_modelled` quote that is not in the documents.

Every rule key gets a `new_rule` review item; a quote not found adds `quote_mismatch`, a rule without a quote adds `missing_quote`, a sanity problem adds `low_confidence`.

```java
// core-api pipeline/QuoteMatcher.java
String needle = collapse(quote.strip(), null);
int[] origin = new int[text.length()];
String haystack = collapse(text, origin);
int at = haystack.indexOf(needle);
if (at < 0) {
    return Optional.empty();
}
int start = origin[at];
int end = origin[at + needle.length() - 1] + 1;
return Optional.of(new Span(start, end));
```

**A person reviews (D32, D37).** The admin's draft screen lists each rule in plain words, with its quote highlighted in the bank's text using those offsets. Approving a `new_rule` is refused while a quote problem on the same rule is open. Editing the JSON re-validates and reopens checks only for the rules that changed. Every decision is a `review_event` with reviewer and time.

**The engine has the last word (D33, D34).** Each card needs at least 3 golden examples: purchases with an answer worked out by hand from the bank's own text. Publishing runs every one through `RewardsEngine.evaluate`:

```java
// core-api review/PublishService.java
for (GoldenExample g : examples) {
    RewardResult result = engine.evaluate(rules,
            GoldenExampleService.purchase(json.read(g.purchase(), PurchaseInput.class)),
            GoldenExampleService.state(json.read(g.state(), StateInput.class)));
    if (result.earned() != g.expectedUnits()) {
        failures.add(new Failure(g.name(), g.expectedUnits(), result.earned(), ...));
    }
}
```

Any failure returns 422 with expected, actual and the engine's explanation; nothing is published. When all pass, one transaction supersedes the old version and publishes the new one; a partial unique index on `rule_set (card_id) WHERE status = 'published'` turns a race into a clean 409. `GET /api/v1/cards/{slug}/rules` serves only the published version, with each quote and its document URL: the source behind every number in later features.

**The admin (D35 to D38).** Next.js 16 server components call core-api from the server only (the admin token never reaches the browser), behind Basic auth in `proxy.ts`. Screens: review queue, draft review, card with golden examples, add a card, failed jobs.

```mermaid
stateDiagram-v2
  [*] --> in_review: valid draft
  [*] --> rejected_by_validation: schema errors
  in_review --> in_review: approve / reject / edit (reopens changed rules)
  in_review --> rejected: reviewer rejects draft
  in_review --> published: all items decided, ≥3 golden examples pass
  published --> superseded: newer version published
```

## 5. Measuring it (Task 12)

**Files:** `ai-service/app/evals/*`, `evals/extraction/`, `.github/workflows/eval-extraction.yml`.

Once real cards are published, each is exported (`export_card`) with the exact text the reviewer checked. `run_extraction --spend` re-extracts them with the current prompt and model and scores the result:

- **field precision, recall, F1:** every leaf value under a rule is a field; rules are paired by content, because the model names its own keys (D39);
- **rule recall:** share of expected rules found;
- **quote match rate:** share of quotes found word for word.

The paid run happens on the laptop, where the spend ledger is; every call is logged as `extract` and counted against the same $5. CI only checks that a result was committed for the current prompt and model and that F1 did not drop more than 2 points (D40).

## Worked example: one Demo Bank Gold refresh

Values from the tests (`SourceDocumentIntakeIT`, `DraftIntakeIT`, `PublishServiceIT`, `test_extract.py`). Demo Bank is fictional.

1. `POST /admin/cards` with slug `demo-bank-gold` and the features page URL creates card, refresh (`fetching`), one fetch job and one outbox row.
2. The relay publishes `{job_id, type: terms.fetch}` to `jobs:terms.fetch`. The worker fetches the page, stores `raw/{sha256}`, calls `POST /internal/source-documents`; it is new, so `changed: true`.
3. That was the only fetch, so it is the last one out: core queues `extract:{card_id}:{hash}` and the refresh moves to `extracting`.
4. The worker normalises the page to text that contains `Earn 4 Reward Points per ₹150 spent on all retail purchases.`, sends it to core, checks the budget, and calls Claude. The recorded answer costs 35,000 input and 8,000 output tokens on Sonnet: 35,000 × $2/M + 8,000 × $10/M = **$0.15**, logged as 150,000 micro-dollars.
5. `POST /internal/rule-drafts`: the rules parse, every quote is found, no sanity issue, so the draft is version 1, `in_review`, with one `new_rule` item per rule key. Changing one quote by a word in the test adds a `quote_mismatch` instead.
6. The reviewer approves every item and adds three golden examples. With the schema's Demo Bank Gold rules (4 points per ₹150, 5x on dining, 2,500-point dining bonus cap): shopping ₹1,500 earns 10 × 4 = **40**; dining ₹1,500 earns 40 base + 160 bonus = **200**; dining ₹1,500 with 2,400 of the cap already used fits only 100 bonus, so **140**.
7. Publish runs the three through the engine; all match, version 1 is `published`, and `GET /api/v1/cards/demo-bank-gold/rules` returns it. A golden example that says 150 for the capped case gets a 422 naming it, with `actual: 140` and the `dining-cap` step.

## How it is tested

| Where | What it pins down |
|---|---|
| `OutboxRelayIT`, `JobLifecycleServiceIT` | outbox rows published once even with two relays; backoff 30s doubling; fifth failure is final; idempotent start and succeed; dead-letter retry |
| `CardAdminControllerIT`, `IssuerAllowListTest` | token separation; only allow-listed bank domains |
| `SourceDocumentIntakeIT` | same hash is unchanged; fan-in queues exactly one extract even with concurrent last callbacks; failed extract is retried on unchanged documents |
| `QuoteMatcherTest`, `SanityCheckerTest` | whitespace and offsets, case, changed words; limits on multipliers and percents |
| `DraftIntakeIT` | review items per issue type; invalid rules rejected; versions count up; retried callback returns the same draft |
| `ReviewServiceIT`, `PublishServiceIT` | approve/reject events; quote problems block approval; edits reopen only changed rules; golden failures block publish; racing publishes leave one |
| `ai-service/tests/test_fetcher.py`, `test_fetch_handler.py` | robots, redirects off-domain, size limit, retryable vs permanent |
| `test_normalise.py`, `test_prompt.py` | HTML and PDF text, bold numbers, scanned PDFs refused; document tags escaped |
| `test_extract.py` | recorded Claude answers (never the real API): cache, budget stop, refusal, cut-off and invalid answers each logged and charged once |
| `test_eval_scoring.py`, `test_eval_runner.py` | key-independent pairing, precision vs recall, quote rate, budget over the whole run, CI result check |
| `web/e2e/admin.spec.ts` | Basic auth required; a rule highlights its quote; missing quote called out; Publish disabled until every check is decided; golden failures shown |

```bash
cd core-api && ./gradlew test                 # Docker needed for Testcontainers
cd ai-service && uv run pytest
cd web && npm test && npm run build && npm run e2e
```

## Questions to be ready for

1. **Why an outbox instead of writing to Redis after the database commit?** A crash between the commit and the Redis write loses the job; writing to Redis first can publish a job the database then rolls back. The outbox row commits with the job, and a relay publishes it at least once; the worker's `start` call makes a duplicate harmless.
2. **Two fetches finish at the same moment. Who queues the extraction?** Both take a row lock on the refresh; the second sees every fetch final and decides. The extract job key is the hash of the documents, so even two refreshes share one job (`concurrentLastCallbacksQueueExactlyOneExtract`).
3. **Why does the model never compute rewards?** Its arithmetic is not reliable or testable, and a wrong number costs users money. It extracts values with a quote; the deterministic engine, with unit tests, computes; golden examples prove the two agree.
4. **How do you catch an invented rule?** Every rule needs a quote that must appear word for word in the stored text; sanity limits flag odd values; a person approves each rule beside the highlighted sentence; the engine must reproduce hand-worked examples before publishing.
5. **How do you guarantee the $5 limit?** Every call is logged with its cost in one ledger; before each call the all-time total plus the worst case of this call must fit; the credit is prepaid with auto-reload off; results are cached by document hash; evals log to the same ledger and CI never calls the model.
6. **How would you know a prompt change made things worse?** The eval re-extracts published cards and scores field F1, rule recall and quote match rate against what a person approved; CI blocks a prompt change without a committed result or with F1 more than 2 points lower.
