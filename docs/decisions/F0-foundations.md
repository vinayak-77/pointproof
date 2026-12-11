# F0 Foundations: decisions

## Conventions followed

- Compose project `name: pointproof`, `env_file: ../.env`, healthcheck interval 5s / retries 10, ports 5432 / 6379 / 9000 / 9001: as specified in Task 1 of `docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md`.
- `.gitignore` entries and the committed `.env.example` with placeholder values: CLAUDE.md "No secrets in the repo".

### D1. Replace MinIO with RustFS as the local S3-compatible store

- **Area:** infra
- **Decided by:** Vinayak, 2026-12-11 (from options Claude presented after the plan's image failed to pull)
- **Decision:** Use `rustfs/rustfs` in place of `minio/minio`.
- **Why:** `minio/minio` can no longer be pulled. Docker Hub returns 404 for the repository, `quay.io/minio/minio` returns 401, and the pinned `RELEASE.*` tags are gone. RustFS speaks the S3 API, uses the same ports (9000 API, 9001 console) and ships `curl` for a healthcheck, so the rest of the plan barely changes.
- **Alternatives considered:**
  1. SeaweedFS (`chrislusf/seaweedfs server -s3`). Not chosen: S3 runs on 8333 and credentials live in a separate JSON config file, so the plan's ports and env-only setup would both change, and it has no web console for inspecting stored bank documents.
  2. Garage (`dxflrs/garage`). Not chosen: it needs a `garage.toml` plus a one-time layout and key bootstrap after first start, which breaks "one command starts everything".
  3. Postgres and Redis only for now, with the store added in a later feature. Not chosen: F0-S1 asks for an object store, and the design doc's Testcontainers plan for core-api assumes one exists.
- **Trade-off accepted:** RustFS is a younger project than MinIO, so its S3 compatibility may have gaps (for example bucket lifecycle rules, which the 24-hour statement expiry in F-statements needs).
- **Revisit if:** a required S3 feature (lifecycle expiry, presigned URLs, SSE) misbehaves on RustFS.
- **Assumptions to confirm:** README, CLAUDE.md, the roadmap and the solution design still say "MinIO" and have not been edited in this task.

### D2. Pin RustFS to `1.0.7`; float the Postgres and Redis tags

- **Area:** infra
- **Decided by:** Claude (for review)
- **Decision:** `rustfs/rustfs:1.0.7`, `pgvector/pgvector:pg19`, `redis:7-alpine`.
- **Why:** RustFS is young and changes quickly, so an exact version keeps every machine on the same behaviour. The Postgres and Redis tags already pin the major version (from the plan), which is the level that matters for data compatibility.
- **Alternatives considered:**
  1. `rustfs/rustfs:latest`. Not chosen: an unreviewed upstream change could break uploads silently, and the MinIO episode shows images can vanish or change without notice.
  2. Pin all three by digest. Not chosen: it blocks security patch releases for Postgres and Redis and adds upgrade work to a one-person project with no production data yet.
- **Trade-off accepted:** RustFS upgrades are manual.
- **Revisit if:** deploying to the VM (F-deploy), where all images should be pinned by digest.
- **Assumptions to confirm:** none.

### D3. Stay on Redis 7 rather than move to Redis 8

- **Area:** infra
- **Decided by:** Claude (for review)
- **Decision:** `redis:7-alpine`.
- **Why:** The plan allows 7 or newer. Redis 7 is BSD-licensed and has everything the job queue needs (lists, streams, `SET NX`).
- **Alternatives considered:**
  1. `redis:8-alpine`. Not chosen: it is licensed under AGPL/RSAL/SSPL, nothing in F0–F8 needs a Redis 8 feature, and the hosting provider is undecided, so license terms could matter later.
  2. Valkey (`valkey/valkey`). Not chosen: the plan names Redis, and switching servers is a separate decision with no current benefit.
- **Trade-off accepted:** Redis 7 reaches end of life sooner.
- **Revisit if:** Redis 7 stops getting security patches, or a needed feature exists only in 8.
- **Assumptions to confirm:** none.

### D4. Mount the Postgres volume at `/var/lib/postgresql`, not `/var/lib/postgresql/data`

- **Area:** infra / database
- **Decided by:** Claude (for review)
- **Decision:** `postgres-data:/var/lib/postgresql`.
- **Why:** Since Postgres 18, the official images (which pgvector builds on) set `PGDATA` to a versioned subdirectory (`/var/lib/postgresql/<major>/docker`). Mounting the parent puts the data in the named volume and leaves room for `pg_upgrade --link` across major versions.
- **Alternatives considered:**
  1. `/var/lib/postgresql/data` (the pre-18 convention). Not chosen: on pg18+ the real data directory sits outside this mount, so data would go to an anonymous volume and be lost on `docker compose down`.
  2. Set `PGDATA=/var/lib/postgresql/data` explicitly to restore the old layout. Not chosen: it works against the image's upgrade design and adds an env var nobody asked for.
- **Trade-off accepted:** anyone used to the old path may be confused at first; the comment in the compose file explains it.
- **Revisit if:** the image changes its data layout again.
- **Assumptions to confirm:** none.

### D5. Named volumes `postgres-data`, `redis-data`, `object-store-data`

- **Area:** infra
- **Decided by:** Claude (for review)
- **Decision:** One named volume per service, called `<service>-data`. Compose adds the `pointproof_` prefix.
- **Why:** The plan asks for a named volume per service. The `<service>-data` pattern makes ownership obvious in `docker volume ls`.
- **Alternatives considered:**
  1. Bind mounts under `infra/data/`. Not chosen: data files would sit inside the repo tree, need `.gitignore` entries, and can hit permission problems with the non-root `rustfs` user on macOS.
  2. Volumes with an explicit `name: pointproof-postgres` so they don't depend on the project name. Not chosen: the project name is already fixed by `name: pointproof`, so this adds config without changing anything.
- **Trade-off accepted:** `docker compose down -v` deletes all local data in one go.
- **Revisit if:** volumes need to be shared with another compose project.
- **Assumptions to confirm:** none.

### D6. Name the third service `object-store` and its credentials `RUSTFS_ACCESS_KEY` / `RUSTFS_SECRET_KEY`

- **Area:** infra / scope
- **Decided by:** Claude (for review)
- **Decision:** The compose service is `object-store`. In `.env.example`, `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` are replaced by `RUSTFS_ACCESS_KEY=pointproof` / `RUSTFS_SECRET_KEY=change-me-too`. Same values, different names.
- **Why:** RustFS reads only `RUSTFS_*` variables, and `env_file` passes them straight through. A vendor-neutral service name means core-api config (`http://object-store:9000`) won't change if the backend changes again, which matches the design doc's "behind an S3 API so a cloud bucket can replace it".
- **Alternatives considered:**
  1. Keep `MINIO_ROOT_*` in `.env` and remap them in compose. Not chosen: compose interpolation reads `infra/.env` or the shell, not `../.env`, so the remap needs an `sh -c` entrypoint wrapper. That is fragile, and the variable names would no longer describe the actual software.
  2. Call the service `minio` (the plan's name) or `rustfs`. Not chosen: `minio` is wrong now, and `rustfs` would have to be renamed in every client config if the backend changes again.
- **Trade-off accepted:** this departs from the exact `.env.example` the task specified, and the plan's Task 1 interface still says `minio`.
- **Revisit if:** Vinayak prefers the plan's names.
- **Assumptions to confirm:** the env var and service renames are acceptable; later tasks and docs that mention `minio` should be updated when they are touched.

### D7. RustFS healthcheck on `/health`, console turned on explicitly

- **Area:** infra
- **Decided by:** Claude (for review)
- **Decision:** Healthcheck `curl -f http://localhost:9000/health`. `RUSTFS_CONSOLE_ENABLE=true` and `RUSTFS_CONSOLE_ADDRESS=:9001` are set in the compose `environment:` block (not secrets, so not in `.env`). The console is at `http://localhost:9001/rustfs/console/`.
- **Why:** `/minio/health/live` does not exist on RustFS. `/health` returns 200 without credentials, and the image ships `curl`. The console is off by default, but the plan expects one on 9001.
- **Alternatives considered:**
  1. A signed S3 `ListBuckets` call as the healthcheck. Not chosen: it would put credentials inside the healthcheck command and fail for auth reasons unrelated to liveness.
  2. A plain TCP check (`nc -z localhost 9000`). Not chosen: it passes while the server is still starting and rejecting requests.
- **Trade-off accepted:** `/health` shows the process is up, not that the disk is writable.
- **Revisit if:** we need a readiness check that proves writes succeed.
- **Assumptions to confirm:** none.

### D8. `env_file` on postgres and object-store only

- **Area:** infra
- **Decided by:** Claude (for review)
- **Decision:** Redis gets no `env_file`.
- **Why:** Redis reads no variables from `.env`. Leaving it off keeps `ANTHROPIC_API_KEY` and the database password out of a container that doesn't need them.
- **Alternatives considered:**
  1. `env_file` on all three for uniformity. Not chosen: it would expose secrets to a service that doesn't use them, for no benefit.
  2. Per-variable `environment:` entries instead of `env_file`. Not chosen: the plan specifies `env_file`, and interpolation from `../.env` doesn't work without `--env-file` on every command.
- **Trade-off accepted:** postgres and object-store still receive `ANTHROPIC_API_KEY` from the shared `.env`.
- **Revisit if:** a second `.env` per service becomes worthwhile, at deploy time at the latest.
- **Assumptions to confirm:** Redis runs with no password locally. Like Postgres and RustFS, its port is published on all interfaces (`0.0.0.0`), so it is reachable from your LAN. The plan's port syntax was kept; binding to `127.0.0.1` would be a one-line change per service.

### D9. Keep the compose service name `object-store`

- **Area:** infra
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Confirms the service-name half of D6. Clients reach the store at `http://object-store:9000`.
- **Why:** A vendor-neutral name survives another backend swap without changing client config.
- **Alternatives considered:**
  1. `minio`, as in the original plan. Not chosen: it names software that is no longer used.
  2. `rustfs`. Not chosen: every client config would have to be renamed if the backend changes again.
- **Trade-off accepted:** Anyone reading the compose file has to look at the image line to see which store runs.
- **Revisit if:** never, unless a second object store is added.
- **Assumptions to confirm:** the `RUSTFS_*` credential names (the other half of D6) are still unconfirmed.

### D10. Update the MinIO references in place; leave the task prompts file unchanged

- **Area:** scope / docs
- **Decided by:** Vinayak, 2026-12-11 (asked for the docs to be updated). Claude (for review) chose to leave the prompts file.
- **Decision:** `CLAUDE.md`, `docs/design/solution-design.md`, `docs/plan/roadmap.md` and the F0/F1 plan now say RustFS. The plan's Task 1 describes what was built and points to D1 and D6. `docs/superpowers/prompts/f0-f1-task-prompts.md` still says MinIO.
- **Why:** Docs that describe the system should match it. The prompts file records what was asked, and Task 1 is already done, so it will not be pasted again.
- **Alternatives considered:**
  1. Also rewrite the prompts file. Not chosen: it would hide the fact that the original request named MinIO, which D1 explains.
  2. Fix each document when a later task touches it. Not chosen: Vinayak asked for the update now, and in the meantime Claude would keep reading "MinIO" in CLAUDE.md and the design doc.
- **Trade-off accepted:** A search for "MinIO" still finds the prompts file and this decision log.
- **Revisit if:** the Task 1 prompt is ever reused.
- **Assumptions to confirm:** none.

### D11. Use RustFS bucket lifecycle rules for the 24-hour statement expiry (verified)

- **Area:** infra / backend
- **Decided by:** Claude (for review); verification requested by Vinayak, 2026-12-11
- **Decision:** Delete uploaded statements after 24 hours with an S3 bucket lifecycle `Expiration` rule on RustFS, as the solution design plans. This resolves the open question in D1.
- **Why:** Verified on `rustfs/rustfs:1.0.7` with the AWS CLI:
  - `PutBucketLifecycleConfiguration` with `Expiration.Days=1` is accepted, and `Get…` returns it unchanged.
  - Uploaded objects get the S3 `x-amz-expiration` header with the expected expiry date and rule id.
  - A rule with an `Expiration.Date` already in the past really deleted the object: within about 9 minutes, `ListObjectsV2` returned nothing and `HeadObject` returned 404. A control object under the 1-day rule stayed.
- **Alternatives considered:**
  1. A core-api scheduler that deletes statement objects older than 24 hours. Not chosen: it duplicates a feature the store already has, and a missed run leaves sensitive statements behind.
  2. Delete the object as soon as `statement.parse` finishes. Not chosen: a failed job that is retried needs the file, and a job that never runs would leave it forever. This can still be added on top of the lifecycle rule.
- **Trade-off accepted:** Deletion runs on RustFS's background scan, so objects can outlive the 24 hours by some minutes (the exact scan interval wasn't measured). Days-based rules round up to the next midnight UTC, as on AWS S3, so a statement can last up to about 48 hours.
- **Revisit if:** the privacy promise to users needs deletion at exactly 24 hours. In that case, add delete-after-parse plus a scheduled sweep.
- **Assumptions to confirm:** the up-to-48-hour retention from midnight rounding is acceptable, or the user-facing copy says "within 48 hours".

### D12. Keep the credential names `RUSTFS_ACCESS_KEY` / `RUSTFS_SECRET_KEY`

- **Area:** infra
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Confirms the credential half of D6. `.env.example` keeps `RUSTFS_ACCESS_KEY` and `RUSTFS_SECRET_KEY` instead of the `MINIO_ROOT_*` names from the original task.
- **Why:** RustFS reads these names directly through `env_file`, so no remapping is needed.
- **Alternatives considered:**
  1. Keep `MINIO_ROOT_*` and remap in compose. Not chosen: compose can't interpolate from `../.env` without an `sh -c` entrypoint wrapper, and the names would describe software that isn't used.
  2. Neutral names such as `OBJECT_STORE_ACCESS_KEY`. Not chosen: they still need a remap for RustFS, with the same wrapper problem.
- **Trade-off accepted:** A backend swap means renaming these keys in everyone's `.env`.
- **Revisit if:** the object store backend changes.
- **Assumptions to confirm:** none.

### D13. Publish all ports on `127.0.0.1` only

- **Area:** infra
- **Decided by:** Vinayak, 2026-12-11 (Claude recommended it)
- **Decision:** Port mappings are `127.0.0.1:<port>:<port>` for 5432, 6379, 9000 and 9001. This resolves the open assumption in D8.
- **Why:** With `0.0.0.0`, Postgres, Redis (no password) and RustFS were reachable from any device on the LAN. Verified after the change: all ports answer on localhost and are closed on the machine's LAN IP. Containers still talk to each other over the compose network.
- **Alternatives considered:**
  1. Keep `0.0.0.0` and add a Redis password. Not chosen: Postgres and RustFS would still be exposed, with the placeholder passwords from `.env.example`.
  2. Publish no ports and reach the services only from inside the compose network. Not chosen: core-api, ai-service and Testcontainers-free local runs from IntelliJ need localhost access while the apps run outside Docker.
- **Trade-off accepted:** Another device (such as a phone testing the web app) can't reach these services directly. It shouldn't need to; it talks to the web app.
- **Revisit if:** a dev setup needs access from another machine. Use an SSH tunnel rather than reopening the ports.
- **Assumptions to confirm:** none.

### D14. Statement retention of up to 48 hours is acceptable

- **Area:** scope / privacy
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Resolves the open assumption in D11. Uploaded statements are deleted only by the RustFS lifecycle rule (`Expiration.Days=1`), which can keep a file for up to about 48 hours. User-facing copy must say "within 48 hours", not "after 24 hours".
- **Why:** Lifecycle expiry alone is simple and reliable, and the extra day is an acceptable privacy cost for a single-user project.
- **Alternatives considered:**
  1. Delete the file as soon as `statement.parse` succeeds, with the lifecycle rule as a backstop. Not chosen for now: it adds delete handling to the job, and the shorter retention isn't needed yet.
  2. A core-api scheduled sweep that deletes objects older than exactly 24 hours. Not chosen: it duplicates the lifecycle rule and is one more job to monitor within the $10/month budget.
- **Trade-off accepted:** Sensitive statement PDFs can stay stored for up to about 48 hours.
- **Revisit if:** PointProof gets users other than Vinayak, or the privacy copy needs to promise 24 hours.
- **Assumptions to confirm:** none.

### D15. Spring Boot 4.2.0 on Gradle 9.9.3, as generated by start.spring.io

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** Keep what start.spring.io generated on 2026-12-11: Spring Boot 4.2.0, dependency-management plugin 1.1.7, and the Gradle 9.9.3 wrapper (Kotlin DSL).
- **Why:** These are the current stable releases, and Boot 4 brings the Testcontainers 2 and Jackson 3 support used below. A new project has no reason to start on an older line.
- **Alternatives considered:**
  1. Spring Boot 3.5.x. Not chosen: it is the older line, still on Jackson 2, so the engine (Jackson 3, see D16) and the app would use different Jackson major versions.
  2. Pin generator parameters such as `-d bootVersion=…` in the plan. Not chosen: the plan's curl deliberately takes the current default, and the wrapper and plugin versions are now pinned in the committed files anyway.
- **Trade-off accepted:** Boot 4 is newer, so fewer answers online apply to it directly. For example, `TestRestTemplate` and test-starter names changed from 3.x.
- **Revisit if:** a library we need does not support Boot 4.
- **Assumptions to confirm:** none.

### D16. Engine uses Jackson 3 (`tools.jackson.core`) at 3.1.8, Boot's managed version

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `tools.jackson.core:jackson-databind:3.1.8` in `:engine`.
- **Why:** Spring Boot 4.2.0 manages Jackson 3.1.8, and json-schema-validator 3.0.9 is built against 3.1.8. In `:app`, Boot's dependency management would force 3.1.8 anyway, so a higher version in the engine would mean engine tests run on one Jackson and the app on another.
- **Alternatives considered:**
  1. Latest Jackson 3.3.0, as the task's "latest versions" asked. Not chosen: the app would silently downgrade it to 3.1.8, so the engine would be tested against a version it never runs on.
  2. Jackson 2 (`com.fasterxml.jackson.core:jackson-databind:2.23.0`). Not chosen: the validator and Boot 4 both use Jackson 3, so Jackson 2 would put a second copy of Jackson on the app classpath.
- **Trade-off accepted:** The engine's Jackson version must be bumped by hand when Boot is upgraded.
- **Revisit if:** Spring Boot is upgraded; then match its `jackson-bom.version`.
- **Assumptions to confirm:** none.

### D17. Engine test libraries: JUnit 6.1.3 (BOM), AssertJ 3.27.7, jqwik 1.10.2; validator 3.0.9

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** These are the latest stable releases on Maven Central as of 2026-12-11: `com.networknt:json-schema-validator:3.0.9`, JUnit via `junit-bom:6.1.3`, `assertj-core:3.27.7`, `jqwik:1.10.2`.
- **Why:** The latest releases are milestones (JUnit 6.2.0-M1, AssertJ 4.0.0-M1), and milestones can change their API before release. The chosen JUnit and AssertJ versions are also the ones Boot 4.2.0 manages. jqwik 1.10.2 is built against the JUnit Platform 1.14 line, so I checked it on Platform 6.1.3 with a throwaway `@Test` + `@Property` class: both engines ran, then the class was deleted.
- **Alternatives considered:**
  1. The milestone versions. Not chosen: an engine whose job is correctness shouldn't rest on pre-release test tooling.
  2. Gradle version catalog (`gradle/libs.versions.toml`) for these versions. Not chosen yet: only one module declares them, and `:app` gets its versions from Boot's BOM. A catalog becomes useful when a second module shares versions.
- **Trade-off accepted:** jqwik on JUnit Platform 6 isn't officially listed by jqwik, only checked by this smoke test.
- **Revisit if:** a jqwik release targets Platform 6, or a property test fails to be discovered.
- **Assumptions to confirm:** none.

### D18. Use the Testcontainers 2 API: non-generic `org.testcontainers.postgresql.PostgreSQLContainer`

- **Area:** backend (deviation from the plan)
- **Decided by:** Claude (for review)
- **Decision:** `HealthEndpointIT` declares `static PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg19").asCompatibleSubstituteFor("postgres"))`, imported from `org.testcontainers.postgresql`.
- **Why:** Boot 4.2.0 brings Testcontainers 2.0.5, where the class moved package and lost its type parameter. The plan's `PostgreSQLContainer<?>` doesn't compile against it.
- **Alternatives considered:**
  1. The deprecated `org.testcontainers.containers.PostgreSQLContainer<?>`, as in the plan. Not chosen: it is deprecated in 2.x and slated for removal, so a later upgrade would break the test again.
  2. Pin Testcontainers 1.x. Not chosen: Boot 4's `spring-boot-testcontainers` targets 2.x, and mixing them risks `@ServiceConnection` not wiring up.
- **Trade-off accepted:** Testcontainers 1.x examples copied from the web need adjusting.
- **Revisit if:** never; this follows the library.
- **Assumptions to confirm:** none.

### D19. Stay on `pgvector/pgvector:pg19` despite Flyway's "not verified" warning

- **Area:** database
- **Decided by:** Claude (for review)
- **Decision:** Keep Postgres 19 in Testcontainers and compose.
- **Why:** Flyway 12.11.0 logs `WARN Using PostgreSQL 19.0 which is newer than the version Flyway has been verified with`, but it connects, creates `flyway_schema_history` and the test passes. The task said to switch to pg18 only if Flyway or Testcontainers refuses, and neither did.
- **Alternatives considered:**
  1. Switch to `pg18` now to silence the warning. Not chosen: it would mean a database major-version change later, and nothing is broken.
  2. Raise the `org.flywaydb.core.internal.database` log level to ERROR to hide the warning. Not chosen: the warning is the only reminder that this combination is unverified, and hiding it gains nothing.
- **Trade-off accepted:** A Flyway bug specific to PG19 could surface when real migrations arrive (F2). The fallback is the pg18 switch named in the task.
- **Revisit if:** a migration fails on PG19, or a Flyway release verifies PG19.
- **Assumptions to confirm:** none.

### D20. Drop the generated sample tests and Testcontainers dev launcher

- **Area:** backend / scope
- **Decided by:** Claude (for review)
- **Decision:** Deleted from the generated app: `CoreApiApplicationTests`, `TestcontainersConfiguration`, `TestCoreApiApplication`, `HELP.md`, `app/.gitignore` and `application.properties` (replaced by `application.yml`). `.gitattributes` moved up to `core-api/` next to `gradlew`, where its `/gradlew text eol=lf` rule applies.
- **Why:**
  - `TestcontainersConfiguration` used `postgres:latest`, which has no pgvector and isn't version-pinned. `contextLoads` duplicates what `HealthEndpointIT` already proves.
  - Local runs use compose (D21).
  - The root `.gitignore` already covers the build outputs.
- **Alternatives considered:**
  1. Keep the scaffold and switch its image to pgvector. Not chosen: it would be two Testcontainers setups to keep in step, with a second container start in every test run.
  2. Keep `TestCoreApiApplication` for a "Testcontainers at dev time" workflow. Not chosen: it duplicates `docker compose up`, which also gives Redis and RustFS.
- **Trade-off accepted:** When a second integration test arrives, it will need a shared container setup (likely an abstract base class or `@ImportTestcontainers`).
- **Revisit if:** there are two or more `@SpringBootTest` classes.
- **Assumptions to confirm:** none.

### D21. Datasource settings in `application.yml` from environment variables (scope addition)

- **Area:** backend / scope
- **Decided by:** Claude (for review)
- **Decision:** `spring.datasource.url = jdbc:postgresql://${POSTGRES_HOST:localhost}:${POSTGRES_PORT:5432}/${POSTGRES_DB:pointproof}`, `username = ${POSTGRES_USER:pointproof}`, `password = ${POSTGRES_PASSWORD}` with no default. Also `spring.application.name: core-api`, carried over from the generated properties.
- **Why:** The task said no secrets in `application.yml` and to read them from the environment. Without a datasource, the app can't start outside tests. The variable names match the root `.env`. Verified: with `POSTGRES_PASSWORD=change-me`, the jar starts against compose Postgres and `/actuator/health` returns `UP`. Without it, startup fails with `password authentication failed`.
- **Alternatives considered:**
  1. No datasource config until a feature needs it. Not chosen: then `./gradlew bootRun` fails immediately, and the next task would have to add this anyway.
  2. Spring's `SPRING_DATASOURCE_*` variables only, with nothing in the yml. Not chosen: it would duplicate the `POSTGRES_*` values already in `.env` under a second set of names.
- **Trade-off accepted:** Spring doesn't read `.env` files. The variables must be exported (or set in the IntelliJ run configuration). A missing password shows up as an authentication error, not a "missing property" error.
- **Revisit if:** deployment (F-deploy) uses a secrets manager or a different variable scheme.
- **Assumptions to confirm:** non-secret defaults (`localhost`, `5432`, `pointproof`) in the yml are acceptable.

### D22. Health test calls the endpoint with `java.net.http.HttpClient`

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `HealthEndpointIT` sends a real HTTP GET with the JDK `HttpClient` to `http://localhost:{port}/actuator/health` and checks the status code and raw body text.
- **Why:** It needs no extra test dependency, and it checks the exact JSON bytes the plan specifies (`"status":"UP"`).
- **Alternatives considered:**
  1. `TestRestTemplate`. Not chosen: in Boot 4 it moved to a separate module that isn't in the generated starter set, so it would mean adding a dependency for one call.
  2. `MockMvc`. Not chosen: it skips the real server and port, which this test (RANDOM_PORT) is meant to cover.
- **Trade-off accepted:** More lines than a one-line `TestRestTemplate` call.
- **Revisit if:** API tests multiply; then adopt Boot 4's `RestTestClient` for all of them.
- **Assumptions to confirm:** none.

### D23. Module layout and ignore rule for jqwik

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:**
  - `core-api/` is the Gradle root with the wrapper, `settings.gradle.kts` and `.gitattributes`.
  - `:engine` uses package `com.pointproof.engine`, group `com.pointproof`, and its own `repositories` and toolchain blocks.
  - `:app` uses `com.pointproof.core`.
  - `.jqwik-database` is added to the root `.gitignore`.
- **Why:** Two modules don't justify shared build logic yet. jqwik writes `.jqwik-database` into the module directory after each run, and it shouldn't be committed.
- **Alternatives considered:**
  1. A `buildSrc` convention plugin for the toolchain and repositories. Not chosen: it saves about six duplicated lines and makes Gradle configuration slower.
  2. Configure jqwik with `database = false` (`junit-platform.properties`). Not chosen: the database lets jqwik re-run the last failing sample first, which helps when fixing Task 10 invariants.
- **Trade-off accepted:** The toolchain version is declared in two build files.
- **Revisit if:** a third JVM module is added.
- **Assumptions to confirm:** none.

### D24. Task 2 assumptions accepted

- **Area:** scope
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Accepts the open points reported for Task 2:
  - the datasource settings and non-secret defaults in `application.yml` (D21);
  - Jackson 3.1.8 instead of the latest 3.3.0 (D16);
  - the Testcontainers 2 test code (D18);
  - staying on Postgres 19 despite Flyway's warning (D19);
  - a health test that passed before `application.yml` existed.
- **Why:** Each was reported with its reason in the Task 2 report and found acceptable.
- **Alternatives considered:**
  1. Drop the datasource settings until a feature needs them. Not chosen: see D21.
  2. Switch to pg18 now. Not chosen: see D19.
- **Trade-off accepted:** as stated in D16, D18, D19 and D21.
- **Revisit if:** as stated in those entries.
- **Assumptions to confirm:** none.

### D25. ai-service uses a flat, unpackaged `app/` layout instead of uv's `src/` package

- **Area:** backend (deviation from what the tool generated)
- **Decided by:** Claude (for review)
- **Decision:** In `ai-service/`, code lives in `app/` (`app/__init__.py`, `app/main.py`) and tests in `tests/`. `pyproject.toml` has `[tool.uv] package = false`, no `[build-system]` and no `[project.scripts]`. `[tool.pytest.ini_options] pythonpath = ["."]` and `testpaths = ["tests"]` let tests import `app`.
- **Why:** The plan's interface is `app.main:app`. uv 0.13.13's `uv init --app` no longer writes a root `main.py`. It generates a packaged `src/ai_service/` with a `uv_build` backend and a console script, which doesn't match the plan, so I removed it. The service is deployed as a container, never installed as a wheel, so it doesn't need to be a package.
- **Alternatives considered:**
  1. Keep uv's `src/ai_service/` layout and use `ai_service.main:app`. Not chosen: it changes the plan's interface name, which later tasks and the Dockerfile refer to, and adds a build step nothing needs.
  2. `app/` at the root but still packaged (`[build-system]` kept). Not chosen: `uv sync` would build and install the project into `.venv` on every change for no benefit, and the generated script entry point would point at code that doesn't exist.
- **Trade-off accepted:** Imports rely on running from `ai-service/` (or pytest's `pythonpath`), not on an installed package.
- **Revisit if:** code needs to be shared as a library with another Python project.
- **Assumptions to confirm:** none.

### D26. Use `httpx2` instead of `httpx` as the test HTTP client

- **Area:** backend (deviation from the plan)
- **Decided by:** Claude (for review)
- **Decision:** Dev dependencies are `pytest`, `ruff` and `httpx2` (2.18.1), not `httpx`.
- **Why:** The installed Starlette 1.10.0 (under FastAPI's `TestClient`) imports `httpx2` first. With `httpx` it emits `StarletteDeprecationWarning: Using httpx with starlette.testclient is deprecated; install httpx2 instead`. `httpx2` is the Pydantic-maintained successor (github.com/pydantic/httpx2). Since this is a brand-new project, starting on the supported client avoids a known migration.
- **Alternatives considered:**
  1. Keep `httpx` as the plan says and ignore the warning. Not chosen: the warning appears in every test run, and the next Starlette major release is likely to drop `httpx` support.
  2. Keep `httpx` and filter the warning in pytest config. Not chosen: it hides a real deprecation and leaves the same migration for later.
- **Trade-off accepted:** `httpx2` is newer and less documented than `httpx`. The ai-service's own outbound HTTP code (fetching bank pages, later) should use the same client for consistency, which is a decision for that feature.
- **Revisit if:** `httpx2` causes problems with any test utility; then go back to `httpx` and filter the warning.
- **Assumptions to confirm:** the deviation from the plan's `httpx` is acceptable.

### D27. Dependency bounds: `>=` minimums in `pyproject.toml`, exact pins in `uv.lock`; Python 3.12 via `.python-version`

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** Keep uv's defaults: `fastapi>=0.167.0`, `pydantic>=2.14.4`, `uvicorn[standard]>=0.56.0`, and dev `pytest>=9.2.0`, `ruff>=0.17.7`, `httpx2>=2.18.1`. `uv.lock` (committed) pins exact versions. `requires-python = ">=3.12"`, and `.python-version` pins `3.12` for uv.
- **Why:** The lock file gives reproducible installs in CI and on the deploy VM. Minimums let `uv lock --upgrade` move forward on purpose, without editing every bound.
- **Alternatives considered:**
  1. Exact pins (`==`) in `pyproject.toml`. Not chosen: it duplicates the lock file and makes every upgrade a manual edit across all lines.
  2. Upper bounds (`<1.0`, `<3`). Not chosen: upper bounds in applications cause resolution conflicts. The lock already protects against surprise upgrades.
- **Trade-off accepted:** A fresh `uv lock --upgrade` can pull a breaking major release, which CI should catch.
- **Revisit if:** a dependency upgrade breaks CI.
- **Assumptions to confirm:** none.

### D28. Remove the personal email uv added to `pyproject.toml`; write a minimal README

- **Area:** scope
- **Decided by:** Claude (for review)
- **Decision:**
  - Delete the `authors` entry (name plus personal email) that `uv init` copied from git config.
  - Replace the placeholder `description` with one line.
  - Fill the empty `README.md` (required by `readme =`) with the run, test and lint commands.
- **Why:** A personal email address doesn't need to be in a public repo file. Authorship is already in the git history. The README tells the next person how to run the service.
- **Alternatives considered:**
  1. Keep the `authors` line as generated. Not chosen: it publishes a personal email address and adds nothing a non-published package needs.
  2. Remove `readme =` and delete `README.md`. Not chosen: running instructions should sit next to the code, and CLAUDE.md only covers the test command.
- **Trade-off accepted:** The README must be kept up to date as commands change.
- **Revisit if:** never.
- **Assumptions to confirm:** none.

### D29. Task 3 assumptions accepted

- **Area:** scope
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Accepts the open points reported for Task 3:
  - `httpx2` instead of `httpx` (D26);
  - the flat, unpackaged `app/` layout instead of uv's `src/` package (D25);
  - removing the personal email from `pyproject.toml` (D28).
- **Why:** Each was reported with its reason in the Task 3 report and found acceptable.
- **Alternatives considered:**
  1. Go back to the plan's `httpx`. Not chosen: see D26.
  2. Keep uv's `src/ai_service/` package. Not chosen: see D25.
- **Trade-off accepted:** as stated in D25, D26 and D28.
- **Revisit if:** as stated in those entries.
- **Assumptions to confirm:** none.

### D30. Action versions: `checkout@v7` and `setup-java@v6` on floating major tags, `setup-uv@v10.4.2` on its exact tag

- **Area:** infra / CI
- **Decided by:** Claude (for review)
- **Decision:** Use `actions/checkout@v7` (latest v7.0.1), `actions/setup-java@v6` (latest v6.3.0) and `astral-sh/setup-uv@v10.4.2`, each checked against the GitHub releases API on 2026-12-11.
- **Why:** The task asked for the current major version of each action. GitHub's own actions keep a floating `vN` tag. `astral-sh/setup-uv` no longer publishes one (`refs/tags/v10` returns 404), so its exact release is the only way to say "v10".
- **Alternatives considered:**
  1. Pin every action to a full commit SHA. Not chosen for now: it is the strongest supply-chain protection, but each SHA needs a bot such as Dependabot to stay current, and the repo has no secrets for a compromised action to steal yet. Worth doing at deploy time, when secrets arrive.
  2. `astral-sh/setup-uv@v6` or another older major that still has a floating tag. Not chosen: it is several majors behind and would miss fixes for the current uv 0.13.
- **Trade-off accepted:** checkout and setup-java can change underneath us within their major version. setup-uv needs manual bumps.
- **Revisit if:** the workflow gets access to secrets (deploy, LLM keys); then pin all actions by SHA and add Dependabot for `github-actions`.
- **Assumptions to confirm:** none.

### D31. Triggers on every push and pull request, with a concurrency group that cancels superseded runs

- **Area:** infra / CI
- **Decided by:** Vinayak (plan: `push` and `pull_request`), 2026-12-11. Claude (for review) added the concurrency group.
- **Decision:** `on: push` and `on: pull_request` with no branch filters. `concurrency.group: ci-<workflow>-<event>-<ref>` with `cancel-in-progress: true`.
- **Why:** Every pushed commit gets checked, and PRs get the `pull_request` checks that branch protection requires. Including the event name in the group stops a push run and a PR run for the same commit from cancelling each other. A new push cancels the previous run for that ref, which saves Actions minutes.
- **Alternatives considered:**
  1. `push` only on `main` plus `pull_request`. Not chosen: pushes to a branch without an open PR would get no feedback, and the plan asks for every push.
  2. No concurrency group. Not chosen: quick fix-up pushes would queue full Testcontainers runs that nobody reads.
- **Trade-off accepted:** A commit on a branch with an open PR runs twice (push and pull_request). On a public repo, Actions minutes on standard runners are free, so this costs nothing against the $10 budget.
- **Revisit if:** the repo becomes private and minutes count, or duplicate runs get confusing.
- **Assumptions to confirm:** none.

### D32. Caching through setup-java (`cache: gradle`) and setup-uv (`enable-cache: true`)

- **Area:** infra / CI
- **Decided by:** Vinayak (plan: `cache gradle`), 2026-12-11. Claude (for review) chose the uv cache setting.
- **Decision:** Gradle's caches are keyed by setup-java on the Gradle build files and wrapper. uv's cache is keyed by setup-uv on `uv.lock`. `enable-cache` is set to `true`, not the default `auto`.
- **Why:** Each action already offers the cache, so no extra step is needed. An explicit `true` makes the behaviour clear in the file and doesn't depend on setup-uv's `auto` rules.
- **Alternatives considered:**
  1. `gradle/actions/setup-gradle@v6` instead of setup-java's cache. Not chosen: it caches more cleverly and adds build scans, but it is a third action to track, and the plan specifies setup-java's cache. Worth it if core-api CI gets slow.
  2. No caching. Not chosen: every run would download Gradle 9.9.3 and all Spring Boot dependencies (about 1–2 minutes each run).
- **Trade-off accepted:** setup-java's Gradle cache is coarse and can grow stale until a build file changes.
- **Revisit if:** the core-api job regularly takes longer than about 5 minutes.
- **Assumptions to confirm:** none.

### D33. Two parallel jobs named `core-api` and `ai-service`, with no path filters

- **Area:** infra / CI
- **Decided by:** Vinayak (plan: two jobs), 2026-12-11. Claude (for review) chose the job names and no path filters.
- **Decision:** One job per service, with `defaults.run.working-directory` set to the service folder. Job names are fixed (`core-api`, `ai-service`) so they can be selected as required checks. Both jobs run on every trigger, whatever files changed.
- **Why:** The jobs run in parallel and fail separately, so a red check says which service broke. With path filters, a skipped workflow never reports a status, so a required check would stay "pending" forever on a PR that only touched docs.
- **Alternatives considered:**
  1. One job running both test suites. Not chosen: it runs them one after the other (slower), and one failure hides the other result.
  2. `paths:` filters per service. Not chosen: they block merges when combined with required checks, as described above. Getting around that needs a separate filter step, which isn't worth it for two fast jobs.
- **Trade-off accepted:** A docs-only change still runs both test suites (about 2–3 minutes of free runner time).
- **Revisit if:** web/ is added (a third job) or CI time becomes a problem.
- **Assumptions to confirm:** none.

### D34. CI hardening beyond the plan: read-only token, job timeouts, `uv sync --locked`

- **Area:** infra / CI (scope addition)
- **Decided by:** Claude (for review)
- **Decision:**
  - `permissions: contents: read` for the whole workflow.
  - `timeout-minutes` of 20 for core-api and 10 for ai-service.
  - `uv sync --locked` instead of plain `uv sync`.
- **Why:**
  - Neither job needs to write to the repo. A read-only `GITHUB_TOKEN` limits what a compromised dependency or action could do, which matters more since D30 doesn't pin SHAs.
  - The timeouts are well above the expected run times but stop a hung Testcontainers start from burning the 6-hour default.
  - `--locked` fails the build if `uv.lock` doesn't match `pyproject.toml`, so CI tests exactly what is committed.
- **Alternatives considered:**
  1. Plain `uv sync` as in the task. Not chosen: it silently rewrites an out-of-date lock file inside CI, so the run can pass with versions nobody committed.
  2. Leave permissions and timeouts at GitHub's defaults. Not chosen: the default token may have write access depending on repo settings, and a 6-hour hang blocks the PR's checks for that long.
- **Trade-off accepted:** Forgetting to commit `uv.lock` after `uv add` now fails CI with an error that needs reading.
- **Revisit if:** a job legitimately needs more time or a write permission (for example a future release job).
- **Assumptions to confirm:** none.

### D35. Task 4 assumptions accepted

- **Area:** scope
- **Decided by:** Vinayak, 2026-12-11
- **Decision:** Accepts the open points reported for Task 4:
  - the CI additions: read-only token, job timeouts, `uv sync --locked` (D34);
  - setup-uv pinned to `v10.4.2` (D30);
  - duplicate push and pull_request runs on PR branches (D31).
- **Why:** Each was reported with its reason in the Task 4 report and found acceptable.
- **Alternatives considered:**
  1. Plain `uv sync` and default permissions. Not chosen: see D34.
  2. Restrict `push` to `main`. Not chosen: see D31.
- **Trade-off accepted:** as stated in D30, D31 and D34.
- **Revisit if:** as stated in those entries.
- **Assumptions to confirm:** none.
