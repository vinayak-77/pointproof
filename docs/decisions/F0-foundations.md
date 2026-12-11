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
