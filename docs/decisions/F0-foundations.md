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
