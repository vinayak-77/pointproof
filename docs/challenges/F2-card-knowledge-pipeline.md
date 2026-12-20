# F2 Card knowledge pipeline: challenges

Tasks 1 to 12 append from C1, in the format from [README.md](README.md).

### C1. The test containers could not start in the build sandbox

- **Task:** Task 1 (F2-S1), 2026-12-15
- **Problem:** the first Testcontainers run failed: no Docker daemon was running in the cloud build container, and after starting it by hand, pulling `redis:7-alpine` from Docker Hub returned `429 Too Many Requests`. The mirror at `public.ecr.aws` redirected to a host the network did not allow.
- **Why it was hard:** the database tests are the point of Task 1 (constraints, the one-published-version index); skipping them or mocking Postgres would hide exactly the bugs they exist to catch.
- **What we tried:** another registry mirror (blocked by the network policy); waiting and pulling again from Docker Hub, which worked.
- **Resolution:** start `dockerd` once per session, pull the two images (`pgvector/pgvector:pg19`, `redis:7-alpine`), then run the tests as normal. No code change.
- **Lesson:** integration tests depend on the machine as much as the code; write down the setup steps so the next person does not lose an hour to it.

### C2. A YAML list would not bind with `@Value`

- **Task:** Task 2 (F2-S1), 2026-12-15
- **Problem:** the issuer allow-list in `issuers.yml` failed at startup: `@Value("${pointproof.issuer-domains}")` cannot read a YAML list (`Could not resolve placeholder`), because YAML lists become indexed keys (`issuer-domains[0]`).
- **Why it was hard:** the error points at a missing placeholder, not at the list format, so it looks like the file was not loaded.
- **What we tried:** a comma-separated string (works, but the file becomes harder to review); then a typed `@ConfigurationProperties` record.
- **Resolution:** `IssuerProperties` record bound with `@ConfigurationProperties("pointproof")`; the YAML stays a readable list (see D19).
- **Lesson:** use typed configuration properties for anything that is not a single value; `@Value` is for scalars.

### C3. A second refresh stayed "extracting" forever

- **Task:** Task 5 (F2-S2), 2026-12-15
- **Problem:** the fan-in test that refreshes a card twice failed with `409` on the second refresh ("a refresh is already in progress"). The first refresh's extract job had succeeded, but nothing moved the refresh out of `extracting`. Looking further: when two refreshes see the same documents they share one extract job, so a job finishing could only ever update the refresh that created it.
- **Why it was hard:** the shared extract job is what stops us paying twice for the same documents, so the sharing had to stay; the fix had to work from the job's side instead of the refresh's side.
- **What we tried:** setting `done` on the job's own refresh (fixed the test, but left a second refresh linked to the same job stuck); then updating every refresh linked to the job.
- **Resolution:** a finished extract job sets every linked refresh in `extracting` to `done` or `failed`. While there, a related gap was closed: a refresh where nothing changed now still queues the extraction if the last one for those documents failed (D24).
- **Lesson:** when two records share one piece of work, the work's completion must update all of them; test the second run, not just the first.

### C4. Bold text inside a sentence would have broken word-for-word quotes

- **Task:** Task 6 (F2-S3), 2026-12-15
- **Problem:** trying trafilatura on the Demo Bank page with one bold number (`Earn <b>4</b> Reward Points`) gave `Earn **4** Reward Points`, even with formatting output switched off. The model would quote the sentence as it reads it, `Earn 4 Reward Points`, and the quote check (Task 8) would report a mismatch on a correct rule.
- **Why it was hard:** banks bold the important numbers, which are exactly the ones we quote; and the same text is shown to the model, so cleaning it only for the check would leave the two out of step.
- **What we tried:** `include_formatting=False` (markers still present for bold inside paragraphs); considered trafilatura's XML output and writing the text ourselves (not chosen: it means rebuilding the Markdown writer for tables and headings).
- **Resolution:** remove `**` from the Markdown before anything else sees it, so the model, the check and the reviewer all read the same plain sentence (D26). A test covers a bold number inside a sentence.
- **Lesson:** when a check compares two copies of a text, make sure there is only one copy; normalise once, early, and use that everywhere.

### C5. The SDK refused a plain request for a long extraction

- **Task:** Task 7 (F2-S3), 2026-12-15
- **Problem:** the plan called `messages.parse(...)` with `max_tokens=32000`. Reading the installed `anthropic` 2.21 SDK showed it raises before sending: "Streaming is required for operations that may take longer than 10 minutes", because it budgets about an hour per 128,000 output tokens.
- **Why it was hard:** the parse helper is the convenient path, and lowering `max_tokens` to fit would risk cutting off long MITC answers, which then fail validation and still cost money.
- **What we tried:** the streaming helper with `output_format=ExtractionResult` (works, but when the answer fails validation it raises inside the stream and the token usage is lost, so the call could not be charged against the $5 limit).
- **Resolution:** stream with the structured-output schema in `output_config`, take the final message, and validate it ourselves after logging the usage (D27). Tests cover refusal, cut-off and invalid answers, each logged once and charged.
- **Lesson:** read the installed SDK, not just its examples; limits like this only show up at your real settings, and cost tracking has to survive the failure paths too.

### C6. Unit tests silently picked up the browser tests

- **Task:** Task 11 (F2-S5), 2026-12-15
- **Problem:** after adding the Playwright smoke test as `e2e/admin.spec.ts`, `npm test` printed "Tests 6 passed", which looked fine. Only the summary line above it said "Test Files 1 failed": Vitest's default pattern also matches `*.spec.ts`, it tried to load the Playwright file and failed on import, and the green test count hid it.
- **Why it was hard:** the run did not look red at a glance, and in CI a failed file would have failed the job with an error that points at Playwright, not at the test runner's config.
- **What we tried:** nothing else; the cause was clear once the file summary was read.
- **Resolution:** `vitest.config.ts` limits unit tests to `src/**/*.test.ts`; browser tests stay in `e2e/` under Playwright (D38).
- **Lesson:** read the test runner's file summary, not only the test count, when you add a second test runner to a project.

### C7. A mock answer could have been reused as a real extraction

- **Task:** LLM_MODE mock switch, 2026-12-20
- **Problem:** the first version of mock mode cached the recorded Demo Bank Gold answer under `sha256(documents + prompt version + claude-sonnet-5-5)`, the same key a live run computes. After switching to live, the worker would have found the cache entry and published a hand-written answer as Sonnet's, without any call.
- **Why it was hard:** every test passed: the cache works exactly as designed. The problem only appears across two runs in different modes, which no test did.
- **What we tried:** traced which values feed the cache key and the draft while writing the explainer.
- **Resolution:** mock mode labels the cache key, the log and the draft with `mock` (D43); a test checks that the mock key differs from the live one.
- **Lesson:** when a stand-in shares a cache or ledger with the real thing, give it its own name in every key.
