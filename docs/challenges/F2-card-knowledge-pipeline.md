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
