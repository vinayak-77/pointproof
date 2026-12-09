# Week 1: foundations and the rewards engine

**Goal:** both services run locally with one command, the reward rule schema is defined, and the rewards engine calculates rewards correctly for hand-written rules, proven by tests. No LLM calls this week.

## Tasks

1. **Local infrastructure.** `infra/docker-compose.yml` with Postgres with pgvector (pgvector/pgvector image, latest stable), Redis and MinIO. Healthchecks on each. `.env.example` at the root.
2. **core-api skeleton.** Spring Boot project on the latest stable release (Gradle, Java 21) with web, validation, data-jpa, Flyway, actuator. `/actuator/health` returns UP when Postgres is reachable.
3. **ai-service skeleton.** uv project with FastAPI, Pydantic, Ruff, pytest. `GET /health` returns ok. Dockerfile for both services.
4. **Reward rule schema.** `schema/reward-rules.schema.json`, covering:
    - card identity and rule version
    - earn rate (for example points per ₹150) and the rupee value of a point for each redemption type
    - category multipliers and accelerated merchants
    - caps: per statement cycle, per month, per category, per year
    - exclusions: fuel, rent, wallet loads, government, insurance, EMI (by category)
    - milestones: spend threshold, period, bonus
    - fee and fee waiver threshold
    - source for every rule: URL, fetch date, document hash, quoted sentence
5. **Database tables.** Flyway migrations for `card`, `rule_set` (versioned, JSONB rules validated against the schema) and `rule_source`.
6. **Rewards engine.** A pure Java module: given a rule set, a purchase (merchant category, amount, date) and spend so far in the period, return points, rupee value, which caps applied, and which rules were used. No database or Spring inside the engine.
7. **Engine tests.** Hand-written rule fixtures for 2 fictional cards that cover every rule type. Tests for: base earn, multipliers, each cap at, below and above its limit, exclusions, rounding, milestone crossing.
8. **CI.** GitHub Actions running `./gradlew test` and `uv run pytest` on every push and pull request.

## Done when

- `docker compose up` plus both services start cleanly on a fresh clone.
- All engine tests pass in CI.
- The schema is reviewed by Vinayak against his own cards' terms (Regalia Gold, Live+) to check it can express them.

## Out of scope this week

LLM extraction, chat, web app, auth, real card data.
