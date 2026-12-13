# F0 Foundations and F1 Rewards Engine Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Both services run locally with one command, the shared reward rule schema exists, and a pure Java rewards engine calculates points and cashback exactly for three fictional cards, proven by unit and property tests in CI.

**Architecture:** `infra/docker-compose.yml` runs Postgres (pgvector), Redis and RustFS (S3-compatible object store). `core-api` is a Gradle multi-project: `engine` (plain Java library, no Spring, no database, no clock) and `app` (Spring Boot). `ai-service` is a uv FastAPI project. `schema/reward-rules.schema.json` is the single source of truth for rule sets, and its example files are the engine's test fixtures.

**Tech Stack:** Java 21 (Temurin), Gradle Kotlin DSL, Spring Boot (latest stable from start.spring.io), Jackson, networknt json-schema-validator, JUnit 5, AssertJ, jqwik, Testcontainers; Python 3.12, uv, FastAPI, pytest, Ruff; Docker Compose; GitHub Actions.

**Prompts:** one copy-paste prompt per task, for Cursor, Claude Code or any coding agent, in [`docs/superpowers/prompts/f0-f1-task-prompts.md`](../prompts/f0-f1-task-prompts.md).

**Spec:** `docs/plan/roadmap.md` (sections F0 and F1) and `docs/design/solution-design.md` (sections "Data model" and "Rewards engine").

## Global Constraints

- The LLM never produces a reward number. Nothing in this plan calls an LLM.
- Money is `BigDecimal` rupees in the engine. Never `double` or `float` for money or points maths.
- Points are whole numbers (`long`). Fractional bonus points are floored.
- The engine module has no Spring, JPA or database dependency, and never reads the current time.
- No secrets in the repo: `.env` is git-ignored; `.env.example` is committed with placeholders.
- Only fictional cards (`demo-bank-gold`, `demo-cashback`, `demo-percent-back`) and invented merchants (`demo-style`, `demo-mart`, `demo-merchant`) in fixtures. No real card terms from memory.
- The schema is generic: a card is composed from four building blocks (condition, earn, cap, milestone). Never add a field for one specific card; anything the blocks cannot express goes in `not_modelled`.
- Java package roots: `com.pointproof.engine` (engine), `com.pointproof.core` (app).
- Postgres image: `pgvector/pgvector:pg19` (latest stable as of 2026-12-11). If Flyway or Testcontainers refuses Postgres 19, use `pg18` in both places and note it in the PR.
- Commits are authored by Vinayak. Branch: `feat/f0-f1-foundations-engine`.

## Review Focus

1. **Amounts with paise** (₹1,499.99): must floor on the rupee amount, not round. Test in Task 6.
2. **A category both excluded and accelerated**: exclusion must win, with 0 points. Test in Task 7.
3. **Cap state already above its limit** (data entered late, or a limit lowered in a new version): headroom is 0, never negative, so points are never negative. Test in Task 8.
4. **Excluded spend near a milestone threshold**: must not count towards the milestone or trigger its bonus. Test in Task 9.
5. **Global caps** (a cap no accelerator names) must clip every earning purchase, including base-only categories. Test in Task 8.
6. **A merchant left out of an accelerator** (`not` in a condition) must fall back to the base rate, not to zero. Test in Task 7.
7. **Rupee caps on cashback cards** must convert to paise exactly, and a `bonus_only` cap must leave the base rate after it is full. Test in Task 8.
8. **Spend that earns nothing but still counts** (below the minimum transaction, or excluded from earn only) must still move milestone counters; spend excluded from milestones must not. Test in Task 9.
9. **Card setup windows**: the window end is exclusive, and an unknown card open date never pays the milestone. Test in Task 9.

## File structure

```
.gitignore                                   # adds .env, build dirs, .venv
.env.example
infra/docker-compose.yml
schema/reward-rules.schema.json
schema/examples/demo-bank-gold.json
schema/examples/demo-cashback.json
schema/examples/demo-percent-back.json
core-api/settings.gradle.kts                 # include("engine", "app")
core-api/gradlew, core-api/gradle/           # wrapper (from start.spring.io)
core-api/engine/build.gradle.kts
core-api/engine/src/main/java/com/pointproof/engine/
    Category.java  Rounding.java  Period.java  CapScope.java  RedemptionType.java  RewardUnit.java  ExclusionScope.java
    Condition.java
    RuleSet.java   (records: RuleSet, Earn, Accelerator, Cap, Exclusion, Milestone, Redemption, Fees, NotModelled; sealed EarnRate, Boost, MilestoneReward with their records — one file each is fine)
    RuleSetParser.java  InvalidRuleSetException.java
    Purchase.java  Channel.java  PeriodState.java
    RewardResult.java  ExplanationStep.java  MilestoneReached.java
    RewardsEngine.java
core-api/engine/src/test/java/com/pointproof/engine/
    Fixtures.java  RewardRulesSchemaTest.java  RuleSetParserTest.java
    BaseEarnTest.java  ConditionTest.java  AcceleratorAndExclusionTest.java  CapTest.java
    MilestoneAndStateTest.java  EngineInvariantsTest.java
core-api/app/build.gradle.kts
core-api/app/src/main/java/com/pointproof/core/CoreApiApplication.java
core-api/app/src/main/resources/application.yml
core-api/app/src/test/java/com/pointproof/core/HealthEndpointIT.java
ai-service/pyproject.toml  ai-service/app/__init__.py  ai-service/app/main.py
ai-service/tests/test_health.py
.github/workflows/ci.yml
```

---

### Task 1: Local infrastructure

**Files:**
- Create: `infra/docker-compose.yml`, `.env.example`
- Modify: `.gitignore` (create if missing)

**Interfaces:**
- Produces: services `postgres` (port 5432), `redis` (6379), `object-store` (RustFS: 9000 S3 API, 9001 console at `/rustfs/console/`), reading `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `RUSTFS_ACCESS_KEY`, `RUSTFS_SECRET_KEY` from the root `.env`.
- Changed during implementation: MinIO's image is no longer published, so RustFS replaces it. See `docs/decisions/F0-foundations.md` D1 and D6.

- [ ] **Step 1: Write `.env.example`** with `POSTGRES_USER=pointproof`, `POSTGRES_PASSWORD=change-me`, `POSTGRES_DB=pointproof`, `RUSTFS_ACCESS_KEY=pointproof`, `RUSTFS_SECRET_KEY=change-me-too`, `ANTHROPIC_API_KEY=` (empty).
- [ ] **Step 2: Write `.gitignore`** with `.env`, `**/build/`, `.gradle/`, `.venv/`, `__pycache__/`, `.idea/`, `.DS_Store`.
- [ ] **Step 3: Write `infra/docker-compose.yml`.** First line `name: pointproof`, so Docker Desktop groups the containers under that name. Images `pgvector/pgvector:pg19`, `redis:7-alpine` (or newer major), `rustfs/rustfs:1.0.7` as service `object-store` with `RUSTFS_CONSOLE_ENABLE=true`. Named volumes for each. `env_file: ../.env` (postgres and object-store). Healthchecks: `pg_isready -U $${POSTGRES_USER}`, `redis-cli ping`, `curl -f http://localhost:9000/health`; interval 5s, retries 10.
- [ ] **Step 4: Verify.**
  Run: `cp .env.example .env && docker compose -f infra/docker-compose.yml up -d && sleep 30 && docker compose -f infra/docker-compose.yml ps`
  Expected: three services, each `healthy`.
  Run: `docker compose -f infra/docker-compose.yml exec postgres psql -U pointproof -c "CREATE EXTENSION IF NOT EXISTS vector;"`
  Expected: `CREATE EXTENSION`.
- [ ] **Step 5: Commit** `chore(infra): add local Postgres, Redis and RustFS object store`.

---

### Task 2: core-api skeleton (engine and app modules)

**Files:**
- Create: `core-api/settings.gradle.kts`, `core-api/engine/build.gradle.kts`, `core-api/app/**` (from start.spring.io), `core-api/app/src/main/resources/application.yml`
- Test: `core-api/app/src/test/java/com/pointproof/core/HealthEndpointIT.java`

**Interfaces:**
- Produces: Gradle projects `:engine` and `:app`; `:app` depends on `:engine`. Commands `./gradlew :engine:test`, `./gradlew :app:test`, `./gradlew test`.

- [ ] **Step 1: Generate the app** (on the Mac, from `core-api/`):
  `curl https://start.spring.io/starter.zip -d type=gradle-project-kotlin -d language=java -d javaVersion=21 -d groupId=com.pointproof -d artifactId=app -d packageName=com.pointproof.core -d name=core-api -d dependencies=web,validation,data-jpa,flyway,postgresql,actuator,testcontainers -o app.zip && unzip app.zip -d app && rm app.zip`
  Then move `app/gradlew`, `app/gradlew.bat` and `app/gradle/` up to `core-api/`, and delete `app/settings.gradle.kts`.
- [ ] **Step 2: Write `core-api/settings.gradle.kts`**: `rootProject.name = "core-api"`, `include("engine", "app")`.
- [ ] **Step 3: Write `core-api/engine/build.gradle.kts`**: plugins `java-library`; Java toolchain 21; `implementation` Jackson databind and networknt `json-schema-validator`; `testImplementation` JUnit Jupiter, AssertJ, jqwik (latest versions from Maven Central); `tasks.test { useJUnitPlatform { includeEngines("junit-jupiter", "jqwik") }; systemProperty("schemaDir", rootDir.resolve("../schema").canonicalPath) }`. No Spring dependency of any kind.
- [ ] **Step 4: In `app/build.gradle.kts`** add `implementation(project(":engine"))`.
- [ ] **Step 5: Write the failing test `HealthEndpointIT`.** `@SpringBootTest(webEnvironment = RANDOM_PORT)` with `@Testcontainers` and a `@Container @ServiceConnection static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg19").asCompatibleSubstituteFor("postgres"))`.
  Test `healthIsUpWhenPostgresIsReachable`: `GET /actuator/health` → status 200 and body contains `"status":"UP"`.
- [ ] **Step 6: Run it.** `cd core-api && ./gradlew :app:test --tests '*HealthEndpointIT'`. Expected: PASS once `application.yml` sets `management.endpoints.web.exposure.include: health` and `spring.jpa.open-in-view: false`. (If it passes before you write `application.yml`, keep the file anyway for these two settings.)
- [ ] **Step 7: Commit** `feat(core-api): add Spring Boot app and engine modules with health check`.

---

### Task 3: ai-service skeleton

**Files:**
- Create: `ai-service/pyproject.toml` (via uv), `ai-service/app/__init__.py`, `ai-service/app/main.py`
- Test: `ai-service/tests/test_health.py`

**Interfaces:**
- Produces: FastAPI instance `app.main:app` with `GET /health -> {"status": "ok"}`.

- [ ] **Step 1: Create the project.** From the repo root: `uv init --app --python 3.12 ai-service && cd ai-service && uv add fastapi "uvicorn[standard]" pydantic && uv add --dev pytest ruff httpx`. Remove the generated `main.py` at the project root.
- [ ] **Step 2: Write the failing test** `test_health_returns_ok`: with `fastapi.testclient.TestClient(app)`, `GET /health` → `status_code == 200` and `json() == {"status": "ok"}`.
- [ ] **Step 3: Run it.** `uv run pytest -q`. Expected: FAIL (import error).
- [ ] **Step 4: Implement** `app/main.py` with `app = FastAPI(title="PointProof AI service")` and `def health() -> dict[str, str]` on `GET /health`.
- [ ] **Step 5: Run.** `uv run pytest -q && uv run ruff check . && uv run ruff format --check .`. Expected: all pass. Add `[tool.ruff] line-length = 100` and `[tool.ruff.lint] select = ["E", "F", "I", "B", "UP"]` to `pyproject.toml`.
- [ ] **Step 6: Commit** `feat(ai-service): add FastAPI skeleton with health check`.

---

### Task 4: Continuous integration

**Files:**
- Create: `.github/workflows/ci.yml`

- [ ] **Step 1: Write the workflow.** Triggers: `push` and `pull_request`. Job `core-api`: `actions/checkout`, `actions/setup-java` (temurin, 21, cache gradle), `working-directory: core-api`, run `./gradlew test`. Docker is available on `ubuntu-latest`, so Testcontainers works. Job `ai-service`: checkout, `astral-sh/setup-uv`, `working-directory: ai-service`, run `uv sync`, `uv run ruff check .`, `uv run ruff format --check .`, `uv run pytest -q`.
- [ ] **Step 2: Verify.** Push the branch and open a draft PR. Expected: both jobs green.
- [ ] **Step 3: Commit** `ci: run Java and Python checks on push and pull request`.
- [ ] **Step 4 (Vinayak, in GitHub settings):** protect `main`: require a PR and both checks to pass.

---

### Task 5: Reward rule schema and fixtures

**Files:**
- Create: `schema/reward-rules.schema.json`, `schema/examples/demo-bank-gold.json`, `schema/examples/demo-cashback.json`, `schema/examples/demo-percent-back.json`
- Test: `core-api/engine/src/test/java/com/pointproof/engine/RewardRulesSchemaTest.java`, `.../Fixtures.java`

**Interfaces:**
- Produces: the JSON shape every later feature uses (snake_case keys). `Fixtures.schemaDir(): Path` (from system property `schemaDir`), `Fixtures.read(String fileName): String`.

**Design (agreed with Vinayak on 2026-12-13, see `docs/decisions/F1-rewards-engine.md` D1 to D12 and `docs/superpowers/specs/2026-12-13-schema-real-card-check.md`).** The schema has a fixed vocabulary of four building blocks that every card is composed from. A new card is new data, never new schema:

1. **Condition** (`when`): which purchases a rule applies to, built only from facts every card transaction carries (category, merchant, channel, domestic or international, amount).
2. **Earn**: the card's base rate (`earn`) and better rates for some purchases (`accelerators`).
3. **Cap**: a limit per period, linked to an accelerator or scoped by its own condition, or global.
4. **Milestone**: spend over a period unlocks a bonus, a voucher or a benefit.

Clauses the blocks cannot express go in `not_modelled` as quotes and are never calculated. A new kind of block is a planned `schema_version` change.

Schema content (JSON Schema 2020-12, `additionalProperties: false` on every object; every object in the table except conditions and earn types has `key` matching `^[a-z0-9][a-z0-9-]*$`):

| Field | Shape |
| --- | --- |
| `schema_version` | const `2`, required |
| `card` | string, required |
| `version` | integer ≥ 1, required |
| `currency` | const `"INR"`, required |
| `reward_unit` | `"points" \| "cashback"`, required. Cashback amounts are rupees. |
| `earn` | required. `{key, type: "points_per_amount", points: integer > 0, per_amount: number > 0, rounding, min_txn_amount?: number > 0}` or `{key, type: "percent", percent: number > 0 and ≤ 100, rounding, min_txn_amount?}` (`oneOf` on `type`) |
| `accelerators` | array of `{key, when: condition, earn: {type: "multiplier", factor: number > 0} \| {type: "percent", percent: number > 0 and ≤ 100}, cap?: key}` |
| `caps` | array of `{key, limit: number > 0, period: reset_period, applies_to: "bonus_only" \| "total", when?: condition}`. `limit` is in the card's reward unit (points, or rupees of cashback). |
| `exclusions` | array of `{key, when: condition, excludes_from?: ["earn" \| "milestones"] (minItems 1, unique; absent means both)}` |
| `milestones` | array of `{key, spend_threshold: number > 0, period: reset_period \| "card_setup_window", window_days?: integer ≥ 1, reward}`; `window_days` is required when `period` is `card_setup_window` (`if`/`then`) |
| `redemption` | array (minItems 1) of `{key, type: "statement_credit" \| "partner_portal" \| "air_miles" \| "vouchers" \| "cashback", value_per_point: number > 0, max_points_per_month?: integer > 0, max_share_of_booking?: number > 0 and ≤ 1}`. Required when `reward_unit` is `points` (`if`/`then`). |
| `fees` | `{key, annual_fee: number ≥ 0, waiver_spend: number > 0 or null}` |
| `points_validity_months` | integer ≥ 1, optional (stored for F10 expiry reminders; the engine ignores it) |
| `not_modelled` | array of `{key, quote: string (minLength 1), reason: string (minLength 1)}` |
| `$defs/rounding` | `"floor_per_txn" \| "floor_on_cycle_total"` |
| `$defs/reset_period` | `"statement_cycle" \| "calendar_month" \| "calendar_quarter" \| "card_year"` |
| `$defs/condition_leaf` | `{categories?: [category], merchants?: [key-pattern string], channels?: ["online" \| "offline" \| "upi"], international?: boolean, min_amount?: number > 0}`; arrays minItems 1 and unique; `minProperties: 1` |
| `$defs/condition` | the same five fields plus `any?: [condition_leaf] (minItems 1)` and `not?: condition_leaf`; `minProperties: 1`. Nesting is one level only. |
| `$defs/reward` | `oneOf` on `type`: `{type: "bonus", amount: number > 0}` (in the card's reward unit), `{type: "voucher", value: number > 0, description: string}`, `{type: "benefit", description: string}` |
| `$defs/category` | `dining, food_delivery, groceries, online_shopping, shopping, travel, flights, hotels, fuel, rent, property_management, wallet_load, money_transfer, utilities, government, tolls, insurance, education, healthcare, charity, jewellery, gambling, business_services, emi, entertainment, other` |

Condition semantics (write this in the schema's `description` for `$defs/condition`): every field present must match (AND); if `any` is present, at least one of its leaves must match; if `not` is present, it must not match. Merchants are normalised merchant keys from the merchant catalogue (F2), compared exactly.

Cap scope (write this in the `description` for `caps`): a cap named by an accelerator's `cap` applies only when that accelerator is the one chosen, and must not have its own `when`. Any other cap applies to every earning purchase its `when` matches; with no `when` it is **global**.

Fixtures (all fictional; merchants `demo-style`, `demo-mart` and `demo-merchant` are invented):

`demo-bank-gold.json`, exactly:

```json
{
  "schema_version": 2,
  "card": "demo-bank-gold",
  "version": 1,
  "currency": "INR",
  "reward_unit": "points",
  "earn": { "key": "base", "type": "points_per_amount", "points": 4, "per_amount": 150, "rounding": "floor_per_txn" },
  "accelerators": [
    { "key": "dining-5x", "when": { "categories": ["dining"] }, "earn": { "type": "multiplier", "factor": 5 }, "cap": "dining-cap" },
    { "key": "partner-10x", "when": { "merchants": ["demo-style", "demo-mart"] }, "earn": { "type": "multiplier", "factor": 10 }, "cap": "partner-cap" }
  ],
  "caps": [
    { "key": "dining-cap", "limit": 2500, "period": "statement_cycle", "applies_to": "bonus_only" },
    { "key": "partner-cap", "limit": 3000, "period": "calendar_month", "applies_to": "bonus_only" }
  ],
  "exclusions": [
    { "key": "no-fuel", "when": { "categories": ["fuel", "rent", "wallet_load"] } },
    { "key": "emi-no-milestones", "when": { "categories": ["emi"] }, "excludes_from": ["milestones"] }
  ],
  "milestones": [
    { "key": "annual-5l", "spend_threshold": 500000, "period": "card_year", "reward": { "type": "bonus", "amount": 10000 } },
    { "key": "quarter-1-5l", "spend_threshold": 150000, "period": "calendar_quarter", "reward": { "type": "voucher", "value": 1500, "description": "Demo Travel voucher" } },
    { "key": "welcome", "spend_threshold": 50000, "period": "card_setup_window", "window_days": 90, "reward": { "type": "benefit", "description": "Demo Lounge membership for one year" } }
  ],
  "redemption": [
    { "key": "cash", "type": "statement_credit", "value_per_point": 0.20 },
    { "key": "flights", "type": "partner_portal", "value_per_point": 0.50, "max_share_of_booking": 0.7 }
  ],
  "fees": { "key": "fees", "annual_fee": 2500, "waiver_spend": 300000 },
  "points_validity_months": 24
}
```

`demo-cashback.json`, exactly:

```json
{
  "schema_version": 2,
  "card": "demo-cashback",
  "version": 1,
  "currency": "INR",
  "reward_unit": "points",
  "earn": { "key": "base", "type": "points_per_amount", "points": 1, "per_amount": 100, "rounding": "floor_on_cycle_total" },
  "accelerators": [
    { "key": "online-5x", "when": { "categories": ["online_shopping"] }, "earn": { "type": "multiplier", "factor": 5 }, "cap": "online-cap" }
  ],
  "caps": [
    { "key": "online-cap", "limit": 1500, "period": "statement_cycle", "applies_to": "total" },
    { "key": "monthly-cap", "limit": 5000, "period": "calendar_month", "applies_to": "total" }
  ],
  "exclusions": [
    { "key": "no-fuel-rent", "when": { "categories": ["fuel", "rent", "wallet_load"] } }
  ],
  "redemption": [
    { "key": "cash", "type": "cashback", "value_per_point": 1.00 }
  ],
  "fees": { "key": "fees", "annual_fee": 999, "waiver_spend": 200000 }
}
```

`demo-percent-back.json`, exactly:

```json
{
  "schema_version": 2,
  "card": "demo-percent-back",
  "version": 1,
  "currency": "INR",
  "reward_unit": "cashback",
  "earn": { "key": "base", "type": "percent", "percent": 1, "rounding": "floor_per_txn", "min_txn_amount": 100 },
  "accelerators": [
    {
      "key": "everyday-10pct",
      "when": { "categories": ["dining", "food_delivery", "groceries"], "not": { "merchants": ["demo-mart"] } },
      "earn": { "type": "percent", "percent": 10 },
      "cap": "everyday-cap"
    }
  ],
  "caps": [
    { "key": "everyday-cap", "limit": 1000, "period": "calendar_month", "applies_to": "bonus_only" },
    { "key": "insurance-cap", "when": { "categories": ["insurance"] }, "limit": 200, "period": "calendar_month", "applies_to": "total" }
  ],
  "exclusions": [
    { "key": "no-fuel-rent", "when": { "categories": ["fuel", "rent", "wallet_load"] } },
    { "key": "no-international", "when": { "international": true }, "excludes_from": ["earn"] }
  ],
  "milestones": [
    { "key": "quarter-1l", "spend_threshold": 100000, "period": "calendar_quarter", "reward": { "type": "voucher", "value": 1000, "description": "Demo Shop voucher" } },
    { "key": "annual-3l", "spend_threshold": 300000, "period": "card_year", "reward": { "type": "bonus", "amount": 500 } }
  ],
  "fees": { "key": "fees", "annual_fee": 999, "waiver_spend": 200000 },
  "not_modelled": [
    { "key": "portal-offer", "quote": "Extra cashback on the Demo Bank offers portal, as listed there each month.", "reason": "Portal offers change monthly and are out of scope." }
  ]
}
```

- [ ] **Step 1: Write the failing tests** in `RewardRulesSchemaTest`, validating with networknt against `schema/reward-rules.schema.json` (modify fixture JSON in the test with Jackson's tree model):
  - `demoBankGoldIsValid`, `demoCashbackIsValid`, `demoPercentBackIsValid`: zero validation errors.
  - `multiplierFactorZeroIsRejected`: gold with `accelerators[0].earn.factor = 0` → at least one error.
  - `ruleWithoutKeyIsRejected`: gold with `earn.key` removed → at least one error.
  - `unknownCategoryIsRejected`: gold with `exclusions[0].when.categories = ["petrol"]` → at least one error.
  - `unknownFieldIsRejected`: gold with `earn.bonus = 1` added → at least one error.
  - `emptyConditionIsRejected`: gold with `exclusions[0].when = {}` → at least one error.
  - `nestedAnyIsRejected`: gold with `accelerators[0].when = {"any": [{"any": [{"categories": ["dining"]}]}]}` → at least one error.
  - `windowWithoutDaysIsRejected`: gold with `milestones[2].window_days` removed → at least one error.
  - `pointsCardWithoutRedemptionIsRejected`: gold with `redemption` removed → at least one error.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*RewardRulesSchemaTest'`. Expected: FAIL (files missing).
- [ ] **Step 3: Write the schema and the three fixtures** as specified above.
- [ ] **Step 4: Run.** Same command. Expected: 11 PASS.
- [ ] **Step 5: Commit** `feat(schema): add reward rule JSON Schema with three fictional cards`.

The real-card check (Regalia Gold and Live+) is already done: see `docs/superpowers/specs/2026-12-13-schema-real-card-check.md`. Nothing from those cards goes into the fixtures.

---

### Task 6: Engine model, parser and base earn

**Files:**
- Create: the model files listed under `engine/src/main` in the file structure, `RuleSetParser.java`, `InvalidRuleSetException.java`, `RewardsEngine.java`
- Test: `RuleSetParserTest.java`, `BaseEarnTest.java`

**Interfaces:**
- Produces (records unless stated):
  - enums: `Category` (values match `$defs/category`, serialised in lower snake case), `Rounding { FLOOR_PER_TXN, FLOOR_ON_CYCLE_TOTAL }`, `Period { STATEMENT_CYCLE, CALENDAR_MONTH, CALENDAR_QUARTER, CARD_YEAR, CARD_SETUP_WINDOW }`, `CapScope { BONUS_ONLY, TOTAL }`, `RedemptionType`, `Channel { ONLINE, OFFLINE, UPI }`, `RewardUnit { POINTS, CASHBACK }`, `ExclusionScope { EARN, MILESTONES }`
  - `Condition(Set<Category> categories, Set<String> merchants, Set<Channel> channels, Boolean international, BigDecimal minAmount, List<Condition> any, Condition not)` with `boolean matches(Purchase p)`. Absent sets and lists become empty; `international`, `minAmount` and `not` are nullable. `minAmount` matches when `amount ≥ minAmount`.
  - `sealed interface EarnRate permits PointsPerAmount, Percent`; `sealed interface Boost permits Multiplier, Percent`; `PointsPerAmount(int points, BigDecimal perAmount)`, `Percent(BigDecimal percent)` (implements both), `Multiplier(BigDecimal factor)`
  - `Earn(String key, EarnRate rate, Rounding rounding, BigDecimal minTxnAmount /* nullable */)`
  - `Accelerator(String key, Condition when, Boost boost, String capKey /* nullable */)`
  - `Cap(String key, BigDecimal limit, Period period, CapScope appliesTo, Condition when /* nullable */)`
  - `Exclusion(String key, Condition when, Set<ExclusionScope> excludesFrom)` (absent means both)
  - `sealed interface MilestoneReward permits Bonus, Voucher, Benefit`; `Bonus(BigDecimal amount)`, `Voucher(BigDecimal value, String description)`, `Benefit(String description)`
  - `Milestone(String key, BigDecimal spendThreshold, Period period, Integer windowDays /* nullable */, MilestoneReward reward)`
  - `Redemption(String key, RedemptionType type, BigDecimal valuePerPoint, Long maxPointsPerMonth, BigDecimal maxShareOfBooking)` (last two nullable)
  - `Fees(String key, BigDecimal annualFee, BigDecimal waiverSpend /* nullable */)`, `NotModelled(String key, String quote, String reason)`
  - `RuleSet(int schemaVersion, String card, int version, RewardUnit rewardUnit, Earn earn, List<Accelerator> accelerators, List<Cap> caps, List<Exclusion> exclusions, List<Milestone> milestones, List<Redemption> redemption, Fees fees, Integer pointsValidityMonths, List<NotModelled> notModelled)` with absent lists as empty lists, plus `long toUnits(BigDecimal amountInRewardUnit)` (points: the whole number; cashback: rupees × 100)
  - `RuleSetParser.parse(String json): RuleSet`: validates against the schema first, then the cross-field checks below, and throws `InvalidRuleSetException` (unchecked) listing every error
  - `Purchase(Category category, String merchantNorm, BigDecimal amount, LocalDate date, Channel channel, boolean international)`
  - `PeriodState(Map<String, Long> capUsed, Map<String, BigDecimal> milestoneSpend, BigDecimal cycleEligibleSpend, LocalDate cardOpenedOn /* nullable */)` with `static PeriodState empty()`, `long capUsed(String key)` (0 if absent), `BigDecimal milestoneSpent(String key)` (0 if absent); maps copied immutably. Cap usage is in units.
  - `ExplanationStep(String ruleKey, String description, long delta)`
  - `MilestoneReached(String key, MilestoneReward reward)`
  - `RewardResult(long earned, RewardUnit unit, Map<String, BigDecimal> valueByRedemption, List<String> appliedRuleKeys, List<String> capsHit, List<MilestoneReached> milestonesReached, List<ExplanationStep> explanation, PeriodState newState)`
  - `RewardsEngine` (final class, no state): `public RewardResult evaluate(RuleSet rules, Purchase purchase, PeriodState state)`

**Units.** The engine counts in whole **units**: points on a points card, paise on a cashback card. `earned`, explanation deltas and cap counters are units. Rupee limits and bonuses on cashback cards convert with `toUnits`. Value: points cards get `valueByRedemption[key] = earned × valuePerPoint` (scale 2, `HALF_UP`); cashback cards get exactly one entry, `cashback = earned / 100` (scale 2).

Parser cross-field checks (each produces an error naming the offending key):
- every key is unique across the whole rule set;
- every accelerator `cap` names an existing cap, and that cap has no `when`;
- a `percent` earn or accelerator only on a `cashback` card, and a `points_per_amount` earn only on a `points` card;
- on a `points` card, cap `limit` and bonus `amount` are whole numbers.

Test helper: `Fixtures.gold()`, `Fixtures.cashback()` and `Fixtures.percentBack()` parse the three example files; `Fixtures.purchase(Category c, String amount): Purchase` uses merchant `demo-merchant`, date 2027-01-15, channel ONLINE, domestic; `Fixtures.purchaseAt(Category c, String amount, String merchant)` and `Fixtures.international(Category c, String amount)` vary one field.

- [ ] **Step 1: Write the failing tests.**
  `RuleSetParserTest`:
  - `parsesDemoBankGold`: `card == "demo-bank-gold"`, `rewardUnit == POINTS`, `earn.rate` is `PointsPerAmount(4, 150)`, two accelerators (the first `dining-5x` with `Multiplier` factor 5 and capKey `dining-cap`), two redemptions, three milestones (the third has `windowDays == 90` and a `Benefit` reward), `pointsValidityMonths == 24`.
  - `parsesDemoPercentBack`: `rewardUnit == CASHBACK`, `earn.rate` is `Percent(1)`, `earn.minTxnAmount` equals 100, the accelerator's `when.not.merchants == {"demo-mart"}`, `caps[1].when.categories == {INSURANCE}`, `exclusions[1].excludesFrom == {EARN}`, one `notModelled` entry.
  - `rejectsInvalidJson`: gold with factor 0 throws `InvalidRuleSetException`.
  - `rejectsUnknownCapReference`: gold with `accelerators[0].cap = "no-such-cap"` throws, and the message contains `no-such-cap`.
  - `rejectsDuplicateKeys`: gold with `caps[0].key = "base"` throws.
  - `rejectsConditionOnLinkedCap`: gold with `caps[0].when = {"categories": ["dining"]}` throws.
  - `rejectsPercentOnPointsCard`: gold with `accelerators[0].earn = {"type": "percent", "percent": 10}` throws.
  - `rejectsFractionalPointsLimit`: gold with `caps[0].limit = 2500.5` throws.
  `BaseEarnTest` (empty state):
  - `shopping1500Earns40`: gold, ₹1,500 shopping → earned 40, unit POINTS; `valueByRedemption` `cash` = `8.00`, `flights` = `20.00` (compare with `isEqualByComparingTo`).
  - `belowOneBlockEarnsZero`: gold, ₹149 → 0.
  - `flooredPerTransaction`: gold, ₹299 → 4.
  - `paiseAreFlooredNotRounded`: gold, ₹1499.99 → 36.
  - `cycleTotalRounding`: cashback, state with `cycleEligibleSpend` 150, ₹99 `groceries` → 1.
  - `percentBaseEarn`: percent-back, ₹2,000 shopping → earned 2000 (paise), unit CASHBACK, `valueByRedemption` is exactly `{cashback: 20.00}`.
  - `percentFloorsToWholePaise`: percent-back, ₹1,234.56 shopping → 1234 (₹12.34).
  - `belowMinimumTransactionEarnsZero`: percent-back, ₹99 shopping → 0; the only explanation step is `base` with delta 0 and a description naming the ₹100 minimum.
  - `exactlyMinimumTransactionEarns`: percent-back, ₹100 shopping → 100 (₹1.00).
  - `nonPositiveAmountThrows`: ₹0 and ₹-10 → `IllegalArgumentException`.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*RuleSetParserTest' --tests '*BaseEarnTest'`. Expected: FAIL (classes missing).
- [ ] **Step 3: Implement** the model, `RuleSetParser` (Jackson with snake_case naming and `type`-based polymorphism for the sealed types, after schema validation, then the cross-field checks) and `RewardsEngine.evaluate` for base earn and value only:
  - Below `minTxnAmount`: base is 0, with an explanation step `base` that says so.
  - `PointsPerAmount`, `FLOOR_PER_TXN`: `floor(amount / perAmount) × points`.
  - `PointsPerAmount`, `FLOOR_ON_CYCLE_TOTAL`: `(floor((cycle + amount) / perAmount) − floor(cycle / perAmount)) × points`.
  - `Percent` (cashback, units are paise), `FLOOR_PER_TXN`: `floor(amount × percent)`; `FLOOR_ON_CYCLE_TOTAL`: `floor((cycle + amount) × percent) − floor(cycle × percent)`.
  - Explanation step `base` with the base units. `newState.cycleEligibleSpend` = old + amount when the purchase met the minimum, else unchanged.
- [ ] **Step 4: Run.** Same command. Expected: 18 PASS.
- [ ] **Step 5: Commit** `feat(engine): parse rule sets and calculate base earn`.

---

### Task 7: Conditions, accelerators and exclusions

**Files:**
- Modify: `RewardsEngine.java`, `Condition.java`
- Test: `ConditionTest.java`, `AcceleratorAndExclusionTest.java`

**Interfaces:**
- Earn exclusion: the first exclusion (list order) whose scope includes `EARN` and whose `when` matches. If found: earned 0, `appliedRuleKeys == [its key]`, one explanation step with its key and delta 0, and no change to cap counters or `cycleEligibleSpend`. Skip base, accelerators and caps.
- Minimum transaction: a purchase below `earn.minTxnAmount` earns nothing at all; skip accelerators and caps (Task 6 already sets base to 0).
- Accelerator choice: for each accelerator whose `when` matches, compute its bonus. `Multiplier`: `bonus = floor(base × (factor − 1))`. `Percent`: `bonus = floor(amount × percent) − base` (always per transaction). Ignore accelerators whose bonus is ≤ 0. Choose the largest bonus (ties: first in list). Explanation step with the accelerator key and the bonus; `appliedRuleKeys = [base, acceleratorKey]`.

- [ ] **Step 1: Write the failing tests.**
  `ConditionTest` (hand-built `Condition`s and `Fixtures` purchases):
  - `emptyFieldsMatchEverything`: a condition with only `international = false` matches a domestic purchase and not an international one.
  - `fieldsAreAnded`: `categories {DINING}` + `channels {OFFLINE}` does not match an ONLINE dining purchase.
  - `anyNeedsOneLeaf`: `any [ {categories {DINING}}, {merchants {"demo-mart"}} ]` matches groceries at `demo-mart` and does not match groceries at `demo-merchant`.
  - `notExcludes`: `categories {GROCERIES}`, `not {merchants {"demo-mart"}}` matches groceries at `demo-merchant` and not at `demo-mart`.
  - `minAmountIsInclusive`: `minAmount 500` matches ₹500 and not ₹499.99.
  `AcceleratorAndExclusionTest` (empty state):
  - `dining1500OnGoldEarns200`: earned 200; `appliedRuleKeys` contains exactly `base`, `dining-5x`; explanation has `dining-5x` with delta 160.
  - `unmentionedCategoryGetsBaseOnly`: `travel` ₹1,500 on gold → 40.
  - `merchantAccelerator`: gold, ₹1,500 `shopping` at `demo-style` → 400; `appliedRuleKeys` is `base`, `partner-10x`.
  - `largestBonusWinsAcrossCategoryAndMerchant`: gold, ₹1,500 `dining` at `demo-mart` → 400; `appliedRuleKeys` lacks `dining-5x`.
  - `highestFactorWins`: a rule set from gold's JSON with a third accelerator `dining-3x` (`categories [dining]`, factor 3, no cap) → ₹1,500 dining → 200, `appliedRuleKeys` lacks `dining-3x`.
  - `percentAccelerator`: percent-back, ₹2,000 `dining` → 20000 (₹200.00); explanation `base` 2000 and `everyday-10pct` 18000.
  - `excludedMerchantFallsBackToBase`: percent-back, ₹2,000 `groceries` at `demo-mart` → 2000 (₹20.00); `appliedRuleKeys == ["base"]`.
  - `fuelIsExcluded`: ₹2,000 fuel on gold → 0; the only explanation step is `no-fuel` with delta 0; `appliedRuleKeys == ["no-fuel"]`.
  - `exclusionBeatsAccelerator`: a rule set from gold's JSON with `dining` added to `no-fuel`'s categories → ₹1,500 dining → 0.
  - `internationalIsExcludedFromEarn`: percent-back, `international(SHOPPING, "5000")` → 0; `appliedRuleKeys == ["no-international"]`.
  - `excludedSpendLeavesStateUnchanged`: fuel ₹2,000 on gold with a non-empty state → `newState` equals the input state.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*ConditionTest' --tests '*AcceleratorAndExclusionTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** `Condition.matches`, the earn exclusion check and accelerator choice as above.
- [ ] **Step 4: Run.** Same command. Expected: 16 PASS. Then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): match conditions, apply accelerators and exclusions`.

---

### Task 8: Caps

**Files:**
- Modify: `RewardsEngine.java`
- Test: `CapTest.java`

**Interfaces:**
- Cap order (fixed): first the cap named by the chosen accelerator; then, in list order, every cap that no accelerator names and whose `when` matches the purchase (no `when` = global). Caps named by an accelerator that was not chosen are skipped.
- `limitUnits = rules.toUnits(limit)`, `headroom = max(0, limitUnits − used)`. For `BONUS_ONLY`, clip the bonus to headroom. For `TOTAL`, clip `base + bonus` to headroom, removing bonus before base. Add the units counted under the cap to `capUsed[key]`. A cap is in `capsHit` only if it removed units. Each clipping cap adds an explanation step with a negative delta.

- [ ] **Step 1: Write the failing tests** (state built with `capUsed` only):
  - `belowCapUnclipped`: gold, dining ₹1,500, `dining-cap` used 2,340 → 200, `capsHit` empty, `newState.capUsed("dining-cap") == 2500`.
  - `partlyClipped`: same, used 2,400 → 140, `capsHit == ["dining-cap"]`.
  - `exactlyAtCap`: same, used 2,500 → 40, `capsHit == ["dining-cap"]`.
  - `aboveCapNeverNegative`: same, used 2,600 → 40, `newState.capUsed("dining-cap") == 2600`.
  - `unchosenAcceleratorCapUntouched`: gold, ₹1,500 dining at `demo-mart` → `newState.capUsed("partner-cap") == 360` and `newState.capUsed("dining-cap") == 0`.
  - `totalCapOnCashback`: cashback, `online-cap` used 1,450, ₹2,000 `online_shopping` → 50, `capsHit == ["online-cap"]`.
  - `globalCapClipsBaseOnlyPurchase`: cashback, `monthly-cap` used 4,990, ₹2,000 `groceries` → 10, `capsHit == ["monthly-cap"]`.
  - `globalCapAppliesAfterCategoryCap`: cashback, `online-cap` used 0, `monthly-cap` used 4,960, ₹2,000 `online_shopping` → 40, `capsHit == ["monthly-cap"]`.
  - `rupeeCapBonusOnlyLeavesBase`: percent-back, `everyday-cap` used 95,000 (₹950), ₹2,000 dining → 7000 (₹70.00), `capsHit == ["everyday-cap"]`, `newState.capUsed("everyday-cap") == 100000`.
  - `fullRupeeCapPaysBaseRate`: percent-back, `everyday-cap` used 100,000, ₹2,000 dining → 2000 (₹20.00).
  - `scopedCapWithoutAccelerator`: percent-back, `insurance-cap` used 15,000 (₹150), ₹30,000 `insurance` → 5000 (₹50.00), `capsHit == ["insurance-cap"]`, `newState.capUsed("insurance-cap") == 20000`.
  - `scopedCapIgnoresOtherCategories`: percent-back, `insurance-cap` used 20,000, ₹30,000 `shopping` → 30000 (₹300.00), `capsHit` empty.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*CapTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** the cap order above.
- [ ] **Step 4: Run.** Same command, then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): apply linked, scoped and global caps`.

---

### Task 9: Milestones, explanations and state

**Files:**
- Modify: `RewardsEngine.java`
- Test: `MilestoneAndStateTest.java`

**Interfaces:**
- Milestone exclusion: if any exclusion whose scope includes `MILESTONES` matches, no milestone counter changes. If that exclusion did not also exclude earn, add its key to `appliedRuleKeys` and an explanation step with delta 0.
- Otherwise every purchase counts towards milestones, including purchases excluded from earn only and purchases below the minimum transaction amount.
- For each milestone in list order: if its period is `CARD_SETUP_WINDOW`, skip it unless `state.cardOpenedOn` is set and `cardOpenedOn ≤ date < cardOpenedOn + windowDays`. Then `before = state.milestoneSpent(key)`, `newState.milestoneSpend[key] = before + amount`, and it is reached when `before < threshold ≤ before + amount`.
- A reached milestone goes into `milestonesReached` and adds an explanation step with its key. `Bonus` adds `toUnits(amount)` to `earned` (never capped) and the step's delta; `Voucher` and `Benefit` have delta 0 and their description in the step.
- `newState` is always a new object.

- [ ] **Step 1: Write the failing tests.**
  Gold:
  - `crossingMilestonePaysOnce`: `annual-5l` spent 499,000, ₹1,500 shopping → 10,040; explanation includes `annual-5l` with delta 10,000.
  - `afterMilestoneNoBonus`: spent 500,500, ₹1,500 shopping → 40.
  - `exactlyReachingThresholdPays`: spent 498,500, ₹1,500 shopping → 10,040.
  - `excludedSpendDoesNotCountTowardsMilestone`: spent 499,000, ₹2,000 fuel → 0, `newState.milestoneSpent("annual-5l") == 499000`.
  - `emiEarnsButSkipsMilestones`: spent 499,000, ₹15,000 `emi` → 400, no `milestonesReached`, `newState.milestoneSpent("annual-5l") == 499000`, `appliedRuleKeys` contains `base` and `emi-no-milestones`.
  - `voucherMilestoneAddsNoPoints`: `quarter-1-5l` spent 149,000, ₹1,500 shopping → 40, `milestonesReached == [MilestoneReached("quarter-1-5l", Voucher(1500, "Demo Travel voucher"))]`.
  - `welcomeInsideWindow`: `cardOpenedOn` 2027-01-01, `welcome` spent 49,000, ₹1,500 shopping (dated 2027-01-15) → 40, `milestonesReached` has `welcome` with a `Benefit`.
  - `welcomeWindowEndIsExclusive`: `cardOpenedOn` 2026-10-17 (90 days later is 2027-01-15), `welcome` spent 49,000 → no `welcome`, `newState.milestoneSpent("welcome") == 49000`. With `cardOpenedOn` 2026-10-18 → `welcome` reached.
  - `welcomeWithoutOpenDateIsSkipped`: `cardOpenedOn` null, `welcome` spent 49,000 → no `welcome`, counter unchanged.
  - `explanationKeysExistInRuleSet`: dining ₹1,500 with `dining-cap` used 2,400 → every `ExplanationStep.ruleKey` is one of the rule set's keys, and the deltas sum to `earned`.
  - `inputStateIsNotModified`: evaluate with a state; the original state object still has its old values.
  Percent-back:
  - `voucherOnCashbackCard`: `quarter-1l` spent 99,000, ₹1,500 dining → 15000 (₹150.00), `milestonesReached` has `quarter-1l` with `Voucher(1000, "Demo Shop voucher")`.
  - `bonusMilestoneInRupees`: `annual-3l` spent 299,000, ₹2,000 `groceries` at `demo-mart` → 52000 (₹520.00).
  - `belowMinimumStillCountsTowardsMilestones`: ₹99 dining → 0, `newState.milestoneSpent("quarter-1l") == 99`.
  - `earnOnlyExclusionStillCountsTowardsMilestones`: `international(SHOPPING, "5000")` → 0, `newState.milestoneSpent("quarter-1l") == 5000`.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*MilestoneAndStateTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** milestones as specified, after caps, and build `newState` as a new object.
- [ ] **Step 4: Run.** Same command, then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): add milestones with bonus, voucher and benefit rewards`.

---

### Task 10: Engine invariants (property tests)

**Files:**
- Test: `EngineInvariantsTest.java` (jqwik)

- [ ] **Step 1: Write the properties** with generators for: card (`gold()`, `cashback()` or `percentBack()`), any `Category`, merchant (`demo-merchant`, `demo-mart` or `demo-style`), any `Channel`, international or not, amount between ₹0.01 and ₹10,00,000 (two decimal places, `BigDecimal`), and a state with random cap usage between 0 and 2× each cap's limit in units, random milestone spend between 0 and ₹10,00,000, random `cycleEligibleSpend`, and `cardOpenedOn` either null or a date between 2026-07-01 and 2027-01-15.
  - `earnedIsNeverNegative`
  - `earnExcludedPurchasesEarnOnlyMilestoneBonuses`: when an exclusion with scope `EARN` matches, `earned` equals the sum of the `Bonus` units in `milestonesReached`.
  - `capCountersNeverGrowPastLimit`: for each cap, if `capUsed` was ≤ its limit in units before, it is ≤ the limit after; if it was above, it is unchanged.
  - `explanationDeltasSumToEarned`
  - `milestoneExcludedPurchasesNeverMoveMilestoneCounters`
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*EngineInvariantsTest'`. Expected: PASS. If a property fails, jqwik prints the shrunk counter-example. Fix the engine (not the property) and add that example as a plain unit test in the matching test class.
- [ ] **Step 3: Run everything.** `cd core-api && ./gradlew test` and `cd ai-service && uv run pytest -q`. Expected: all PASS. Push, and CI is green.
- [ ] **Step 4: Commit** `test(engine): add property tests for engine invariants`.
- [ ] **Step 5: Update `docs/plan/roadmap.md`:** mark F0 and F1 Done and F2 Next. Update the Commands block in `CLAUDE.md` if any command changed. Open the PR.
