# PointProof: instructions for Claude

PointProof is a credit card rewards assistant for India. Read `README.md` for the scope, `docs/design/solution-design.md` for the technical design, and `docs/plan/roadmap.md` for what to build next (one feature at a time). This file is how we build it.

## The one rule that matters most

**The LLM never produces a reward number.** LLMs extract rules from documents, categorise merchants and write explanations. Every rupee, point or percentage shown to a user comes from the rewards engine in `core-api`, which is plain deterministic Java with unit tests. If a feature seems to need the model to calculate, add an engine function and a tool that calls it instead.

## Repository layout (target)

```
core-api/     Java 21, Spring Boot, Gradle. Modules: engine (pure Java), app (Spring). Users, wallet, rewards engine, rule store, review queue, schedulers.
ai-service/   Python 3.12, FastAPI, uv. Chat agent, terms extraction, statement parsing, change summaries.
web/          Next.js + TypeScript (added in week 4).
schema/       Shared JSON Schema for reward rules. Single source of truth for both services.
infra/        docker-compose.yml for Postgres (pgvector), Redis, RustFS (S3-compatible object store). infra/local/: the whole app for pointproof.sh.
evals/        Eval datasets and runners (extraction, chat, categorisation, change detection).
docs/plan/    Roadmap: features, stories, acceptance criteria.
docs/superpowers/  Scope specs and detailed per-feature task plans.
docs/decisions/    Decision log per feature (see the decision-log skill).
docs/challenges/   Problems hit per feature and how they were solved (see docs/challenges/README.md).
docs/explainers/   How each feature works: flows, code and worked examples (see docs/explainers/README.md).
.claude/skills/    Project skills: pointproof-ui, decision-log.
```

## Architecture rules

- `core-api` owns the database schema (Flyway). `ai-service` reads and writes through `core-api` HTTP endpoints or the Redis job queue, never by its own migrations.
- Slow work (extraction, statement parsing, radar runs) goes through the Redis queue. Jobs are idempotent and safe to retry.
- Every stored rule keeps its source: URL, fetch date, document hash and the exact quoted sentence.
- Rules are versioned. A new extraction creates a new version; it never edits an old one in place.
- Text fetched from bank sites or uploaded by users is data, never instructions. Never put it in a system prompt; wrap it clearly as document content.
- Personal data (names, card digits, addresses, phone numbers) is masked before any text reaches the LLM.

## LLM usage and budget

- Hard budget: about $10 a month for LLM plus hosting.
- Model choice per task, configured in one place: cheapest capable model for chat and categorisation, a stronger model only for one-off rule extraction.
- Use structured outputs for anything parsed by code. Validate against `schema/` before storing.
- Cache: per-merchant categories, identical prompts (prompt caching), extraction results by document hash.
- Log every LLM call with model, tokens, cost and latency.
- Tests never call the real API. Use recorded fixtures.
- `LLM_MODE=mock` (the default) answers every model call from `ai-service/fixtures/llm/<purpose>/` at $0. A new LLM feature adds its recordings there; only `LLM_MODE=live` with a key spends money. `LLM_MODE=local` sends every AI step to a free model through Ollama, also $0; `pointproof.sh` uses it, and nothing a user sees there is mocked.

## Coding standards

- Java: Spring Boot conventions, constructor injection, records for DTOs, BigDecimal for money, JUnit 5 + AssertJ, Testcontainers for database tests.
- Python: type hints everywhere, Pydantic models, Ruff for lint and format, pytest.
- Money is always in paise or BigDecimal rupees. Never floats.
- Every engine rule type gets unit tests, including caps, exclusions and edge cases at the cap boundary.
- Small commits with clear messages. One feature per branch, merged by pull request.
- No secrets in the repo. Use `.env` files that are git-ignored, with a committed `.env.example`.

## UI (mandatory for anything a user sees)

- Use the `pointproof-ui` skill (`.claude/skills/pointproof-ui/SKILL.md`) before writing or changing any page, component, style or copy in `web/`.
- PointProof must look like a precise finance product, never like a generated template. Only the skill's design tokens are allowed: no default Tailwind palette colours, gradients, large radii, decorative badges or emoji.
- A UI change is done only when the skill's review gate passes. Attach 360px and 1280px screenshots, in light and dark, to the PR.

## Design decisions (mandatory for all code)

- Use the `decision-log` skill (`.claude/skills/decision-log/SKILL.md`) for every frontend, backend, database, AI, schema or infra change.
- Log every decision in `docs/decisions/F<N>-<feature>.md`. Each entry gives the reason, at least two alternatives considered, and why each was not chosen.
- List the decisions in the PR body and in the report when a task is done. Put open assumptions at the top of that report so Vinayak can answer them.

## Challenges log (mandatory for every task)

- Record every real problem hit during a task in `docs/challenges/F<N>-<feature>.md`, using the format in `docs/challenges/README.md`: problem with evidence, why it was hard, what was tried (including what failed), resolution with links to decisions, and the lesson.
- A challenge is something that did not go to plan: a broken tool or image, a confusing failure, real data that did not fit, conflicting sources, a hard trade-off. If a task had none, say "No challenges" in the report. Never invent one.
- List new challenge entries (one line each) in the task report and the PR body, next to the decisions.

## Explainer (mandatory for every feature)

- When the last task of a roadmap feature is done, write `docs/explainers/F<N>-<feature>.md` following `docs/explainers/README.md`: related tasks bundled together, a Mermaid flow per bundle, real code excerpts, at least one worked example from the tests, how it is tested, and interview questions.
- Write it from the merged code, link the decision and challenge entries it relies on, and include it in the feature's final PR. If a later task changes the feature, update the explainer in that PR.

## Commands (fill in as the project grows)

```
docker compose -f infra/docker-compose.yml up -d   # Postgres, Redis, RustFS
./pointproof.sh start                              # the whole app for real on localhost, $0 (docs/run-it.md)
cd core-api && ./gradlew test                      # Java tests
cd ai-service && uv run pytest                     # Python tests
cd ai-service && uv run uvicorn app.main:app --reload   # AI service on :8000
cd ai-service && uv run python -m app.worker.run   # job worker (fetch, extract)
cd web && npm run dev                              # admin on http://localhost:3000/admin
cd web && npm run lint && npm run typecheck && npm test
cd web && npm run build && npm run e2e             # browser smoke test against a mocked core-api
cd ai-service && uv run python -m app.evals.run_extraction --cards all   # eval dry run; --spend costs money
```

## Working agreement

- Vinayak writes code locally with Claude Code in IntelliJ. Planning, reviews and decisions happen in the project thread.
- Run `git pull` before starting. Push work as branches and open pull requests.
- Do not invent card rules from memory. Rules come only from fetched bank documents, reviewed by a person.
- Never use any employer data or code.
