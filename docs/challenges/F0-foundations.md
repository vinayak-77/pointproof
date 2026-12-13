# F0 Foundations: challenges

Written after the fact from `docs/decisions/F0-foundations.md` and the Task 1 to 4 reports.

### C1. The MinIO image in the plan could no longer be pulled

- **Task:** Task 1 (F0-S1), 2026-12-11
- **Problem:** `docker compose up` failed on the object store. Docker Hub returned 404 for `minio/minio`, `quay.io/minio/minio` returned 401, and the pinned `RELEASE.*` tags were gone.
- **Why it was hard:** the design doc, roadmap and later features (statement uploads, document storage) all assumed an S3-compatible store, and "one command starts everything" had to stay true.
- **What we tried:** SeaweedFS (S3 on a different port, credentials in a separate JSON file, no console), Garage (needs a config file and a one-time bootstrap after first start), and dropping the store until later (breaks F0-S1 and the Testcontainers plan).
- **Resolution:** RustFS, which speaks S3 on the same ports, configured by environment variables. The service is named `object-store` so clients don't change if the backend changes again. Its lifecycle expiry was verified with the AWS CLI. See F0 D1, D2, D6, D9 and D11.
- **Lesson:** pin and verify third-party images early, and name infrastructure by role, not vendor, so a forced swap stays a one-line change.

### C2. Postgres 18+ moved its data directory

- **Task:** Task 1 (F0-S1), 2026-12-11
- **Problem:** the usual volume mount `/var/lib/postgresql/data` no longer matches where Postgres 18+ images keep data (`PGDATA` became a versioned subdirectory).
- **Why it was hard:** the wrong mount still starts, but the data can end up outside the named volume and be lost when the container is removed.
- **What we tried:** keeping the old path and overriding `PGDATA` back to the old location; mounting the parent directory instead.
- **Resolution:** mount the parent `/var/lib/postgresql`, which keeps the data in the volume and leaves room for `pg_upgrade --link` later. See F0 D4.
- **Lesson:** read the release notes of the major version you pin; a "working" container can still be losing data.

### C3. Every service was reachable from the local network

- **Task:** Task 1 (F0-S1), 2026-12-11
- **Problem:** with default port publishing, Postgres, Redis (which has no password) and RustFS answered on the machine's LAN IP.
- **Why it was hard:** nothing failed, so it was easy to miss. Containers still need to reach each other over the compose network.
- **What we tried:** relying on the Mac firewall; adding a Redis password only.
- **Resolution:** publish every port on `127.0.0.1` only, verified as closed on the LAN IP and still reachable between containers. See F0 D13.
- **Lesson:** local dev defaults are often insecure by default; check what is exposed, not just what works.

### C4. New major versions broke code copied from the plan

- **Task:** Task 2 (F0-S2), 2026-12-11
- **Problem:** Spring Boot 4.2.0 brought Testcontainers 2, where `PostgreSQLContainer` moved package and lost its type parameter, so `PostgreSQLContainer<?>` from the plan did not compile. Flyway also warned that Postgres 19 was "not verified".
- **Why it was hard:** downgrading would avoid the errors but start a new project on old versions, and the warning could hide a real incompatibility.
- **What we tried:** pinning Testcontainers 1.x (conflicts with Boot 4's managed versions); switching to `pg18` as the plan allowed.
- **Resolution:** use the Testcontainers 2 API, and stay on `pg19` after checking that Flyway connects, migrates and the health test passes. See F0 D18 and D19.
- **Lesson:** treat a plan written before a release as a guide, and verify warnings with a real run instead of downgrading by reflex.

### C5. Python tooling had changed under the plan

- **Task:** Task 3 (F0-S3), 2026-12-11
- **Problem:** `uv init --app` no longer created the flat `main.py` the plan expected (it generated a packaged `src/` layout), and Starlette 1.10's `TestClient` warned that `httpx` is deprecated in favour of `httpx2`.
- **Why it was hard:** `httpx2` was unfamiliar, so it had to be checked as a genuine package before adding it to a project that will handle bank statements.
- **What we tried:** keeping the generated package layout (breaks the plan's `app.main:app` interface); keeping `httpx` and ignoring the warning.
- **Resolution:** a flat `app/` layout with `package = false`, and `httpx2` after confirming on PyPI that it is the maintained successor. See F0 D25 and D26.
- **Lesson:** check a new dependency's provenance before adding it, especially in a project that will hold personal financial data.

### C6. CI details that silently break branch protection

- **Task:** Task 4 (F0-S5), 2026-12-11
- **Problem:** `astral-sh/setup-uv` no longer publishes a floating `v10` tag (404), and path filters would leave required checks "pending" forever on docs-only PRs.
- **Why it was hard:** both look like optimisations (floating tags, skipping unchanged services) but cause failures that only show up later, on a PR.
- **What we tried:** a floating tag (does not exist); path filters per service.
- **Resolution:** pin `setup-uv` to its exact release, run both jobs on every push and PR, add a concurrency group, read-only token, timeouts and `uv sync --locked`. See F0 D30 to D34.
- **Lesson:** design CI around the required-check rules you will turn on, not just around speed.
