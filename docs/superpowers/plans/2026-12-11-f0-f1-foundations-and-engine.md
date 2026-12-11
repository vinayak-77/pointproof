# F0 Foundations and F1 Rewards Engine Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Both services run locally with one command, the shared reward rule schema exists, and a pure Java rewards engine calculates points exactly for two fictional cards, proven by unit and property tests in CI.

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
- Only fictional cards (`demo-bank-gold`, `demo-cashback`) in fixtures. No real card terms from memory.
- Java package roots: `com.pointproof.engine` (engine), `com.pointproof.core` (app).
- Postgres image: `pgvector/pgvector:pg19` (latest stable as of 2026-12-11). If Flyway or Testcontainers refuses Postgres 19, use `pg18` in both places and note it in the PR.
- Commits are authored by Vinayak. Branch: `feat/f0-f1-foundations-engine`.

## Review Focus

1. **Amounts with paise** (₹1,499.99): must floor on the rupee amount, not round. Test in Task 6.
2. **A category both excluded and accelerated**: exclusion must win, with 0 points. Test in Task 7.
3. **Cap state already above its limit** (data entered late, or a limit lowered in a new version): headroom is 0, never negative, so points are never negative. Test in Task 8.
4. **Excluded spend near a milestone threshold**: must not count towards the milestone or trigger its bonus. Test in Task 9.
5. **Global caps** (a cap no multiplier references) must clip every earning purchase, including base-only categories. Test in Task 8.

## File structure

```
.gitignore                                   # adds .env, build dirs, .venv
.env.example
infra/docker-compose.yml
schema/reward-rules.schema.json
schema/examples/demo-bank-gold.json
schema/examples/demo-cashback.json
core-api/settings.gradle.kts                 # include("engine", "app")
core-api/gradlew, core-api/gradle/           # wrapper (from start.spring.io)
core-api/engine/build.gradle.kts
core-api/engine/src/main/java/com/pointproof/engine/
    Category.java  Rounding.java  Period.java  CapScope.java  RedemptionType.java
    RuleSet.java   (records: RuleSet, Earn, Multiplier, Cap, Exclusion, Milestone, Redemption, Fees — one file each is fine)
    RuleSetParser.java
    Purchase.java  Channel.java  PeriodState.java
    RewardResult.java  ExplanationStep.java
    RewardsEngine.java
core-api/engine/src/test/java/com/pointproof/engine/
    Fixtures.java  RewardRulesSchemaTest.java  RuleSetParserTest.java
    BaseEarnTest.java  MultiplierAndExclusionTest.java  CapTest.java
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
- Create: `schema/reward-rules.schema.json`, `schema/examples/demo-bank-gold.json`, `schema/examples/demo-cashback.json`
- Test: `core-api/engine/src/test/java/com/pointproof/engine/RewardRulesSchemaTest.java`, `.../Fixtures.java`

**Interfaces:**
- Produces: the JSON shape every later feature uses (snake_case keys). `Fixtures.schemaDir(): Path` (from system property `schemaDir`), `Fixtures.read(String fileName): String`.

Schema content (JSON Schema 2020-12, `additionalProperties: false` on every object, every rule object requires `key` matching `^[a-z0-9][a-z0-9-]*$`):

| Field | Shape |
| --- | --- |
| `card` | string, required |
| `version` | integer ≥ 1, required |
| `currency` | const `"INR"`, required |
| `earn` | `{key, points: integer > 0, per_amount: number > 0, rounding: "floor_per_txn" \| "floor_on_cycle_total"}`, required |
| `multipliers` | array of `{key, categories: [category] (minItems 1), factor: number > 0, cap?: string}` |
| `caps` | array of `{key, limit_points: integer > 0, period: period, applies_to: "bonus_only" \| "total"}` |
| `exclusions` | array of `{key, categories: [category] (minItems 1)}` |
| `milestones` | array of `{key, spend_threshold: number > 0, period: period, bonus_points: integer > 0}` |
| `redemption` | array (minItems 1) of `{key, type: "statement_credit" \| "partner_portal" \| "air_miles" \| "vouchers" \| "cashback", value_per_point: number > 0}`, required |
| `fees` | `{key, annual_fee: number ≥ 0, waiver_spend: number > 0 or null}` |
| `$defs/period` | `"statement_cycle" \| "calendar_month" \| "card_year"` |
| `$defs/category` | `dining, groceries, online_shopping, shopping, travel, flights, hotels, fuel, rent, wallet_load, utilities, government, insurance, education, emi, entertainment, other` |

Cap scope rule (document it in the schema's `description` for `caps`): a cap named by a multiplier's `cap` applies only to purchases that multiplier matches; a cap no multiplier names is **global** and applies to every earning purchase.

Fixtures:
- `demo-bank-gold.json`: exactly the example in the design doc's "Data model" section (4 points per ₹150, `floor_per_txn`; `dining-5x` factor 5 with cap `dining-cap`; `dining-cap` 2500, `statement_cycle`, `bonus_only`; `no-fuel` excludes fuel, rent, wallet_load; `annual-5l` 500000 `card_year` bonus 10000; redemption `cash` statement_credit 0.20 and `flights` partner_portal 0.50; fee 2500, waiver 300000).
- `demo-cashback.json`: earn `base` 1 point per ₹100, `floor_on_cycle_total`; multiplier `online-5x` categories `[online_shopping]` factor 5 cap `online-cap`; caps `online-cap` 1500 `statement_cycle` `total` and `monthly-cap` 5000 `calendar_month` `total` (global); exclusion `no-fuel-rent` fuel, rent, wallet_load; no milestones; redemption `cash` cashback 1.00; fee 999, waiver 200000.

- [ ] **Step 1: Write the failing tests** in `RewardRulesSchemaTest`, validating with networknt against `schema/reward-rules.schema.json`:
  - `demoBankGoldIsValid`, `demoCashbackIsValid`: zero validation errors.
  - `multiplierFactorZeroIsRejected`: demo-bank-gold with `multipliers[0].factor = 0` → at least one error.
  - `ruleWithoutKeyIsRejected`: demo-bank-gold with `earn.key` removed → at least one error.
  - `unknownCategoryIsRejected`: `exclusions[0].categories = ["petrol"]` → at least one error.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*RewardRulesSchemaTest'`. Expected: FAIL (files missing).
- [ ] **Step 3: Write the schema and both fixtures** as specified above.
- [ ] **Step 4: Run.** Same command. Expected: 5 PASS.
- [ ] **Step 5: Vinayak checks** the schema against the terms pages of his Regalia Gold and Live+ cards (read on the banks' sites) and notes in the PR whether each rule they state can be expressed. Change the schema now if not.
- [ ] **Step 6: Commit** `feat(schema): add reward rule JSON Schema with two fictional cards`.

---

### Task 6: Engine model, parser and base earn

**Files:**
- Create: the model files listed under `engine/src/main` in the file structure, `RuleSetParser.java`, `RewardsEngine.java`
- Test: `RuleSetParserTest.java`, `BaseEarnTest.java`

**Interfaces:**
- Produces (records unless stated):
  - `enum Category` (values match `$defs/category`, serialised in lower snake case), `enum Rounding { FLOOR_PER_TXN, FLOOR_ON_CYCLE_TOTAL }`, `enum Period { STATEMENT_CYCLE, CALENDAR_MONTH, CARD_YEAR }`, `enum CapScope { BONUS_ONLY, TOTAL }`, `enum RedemptionType`, `enum Channel { ONLINE, OFFLINE, UPI }`
  - `Earn(String key, int points, BigDecimal perAmount, Rounding rounding)`
  - `Multiplier(String key, Set<Category> categories, BigDecimal factor, String capKey /* nullable */)`
  - `Cap(String key, long limitPoints, Period period, CapScope appliesTo)`
  - `Exclusion(String key, Set<Category> categories)`
  - `Milestone(String key, BigDecimal spendThreshold, Period period, long bonusPoints)`
  - `Redemption(String key, RedemptionType type, BigDecimal valuePerPoint)`
  - `Fees(String key, BigDecimal annualFee, BigDecimal waiverSpend /* nullable */)`
  - `RuleSet(String card, int version, Earn earn, List<Multiplier> multipliers, List<Cap> caps, List<Exclusion> exclusions, List<Milestone> milestones, List<Redemption> redemption, Fees fees)` with absent lists as empty lists
  - `RuleSetParser.parse(String json): RuleSet` — validates against the schema first and throws `InvalidRuleSetException` (unchecked) listing the errors
  - `Purchase(Category category, String merchantNorm, BigDecimal amount, LocalDate date, Channel channel)`
  - `PeriodState(Map<String, Long> capPointsUsed, Map<String, BigDecimal> milestoneSpend, BigDecimal cycleEligibleSpend)` with `static PeriodState empty()`, `long capUsed(String key)` (0 if absent), `BigDecimal milestoneSpent(String key)` (0 if absent); maps copied immutably
  - `ExplanationStep(String ruleKey, String description, long pointsDelta)`
  - `RewardResult(long points, Map<String, BigDecimal> valueByRedemption, List<String> appliedRuleKeys, List<String> capsHit, List<ExplanationStep> explanation, PeriodState newState)`
  - `RewardsEngine` (final class, no state): `public RewardResult evaluate(RuleSet rules, Purchase purchase, PeriodState state)`

Test helper: `Fixtures.gold(): RuleSet` and `Fixtures.cashback(): RuleSet` parse the two example files; `Fixtures.purchase(Category c, String amount): Purchase` uses date 2027-01-15 and channel ONLINE.

- [ ] **Step 1: Write the failing tests.**
  `RuleSetParserTest`:
  - `parsesDemoBankGold`: `card == "demo-bank-gold"`, `earn.points == 4`, `earn.perAmount` equals `150`, one multiplier with factor 5 and capKey `dining-cap`, two redemptions.
  - `rejectsInvalidJson`: parsing demo-bank-gold with factor 0 throws `InvalidRuleSetException`.
  `BaseEarnTest` (all on `gold()` unless stated, empty state):
  - `shopping1500Earns40`: points 40; `valueByRedemption` `cash` = `8.00`, `flights` = `20.00` (compare with `isEqualByComparingTo`).
  - `belowOneBlockEarnsZero`: ₹149 → 0.
  - `flooredPerTransaction`: ₹299 → 4.
  - `paiseAreFlooredNotRounded`: ₹1499.99 → 36.
  - `cycleTotalRounding`: `cashback()`, state with `cycleEligibleSpend` 150, ₹99 on `groceries` → 1.
  - `nonPositiveAmountThrows`: ₹0 and ₹-10 → `IllegalArgumentException`.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*RuleSetParserTest' --tests '*BaseEarnTest'`. Expected: FAIL (classes missing).
- [ ] **Step 3: Implement** the records, `RuleSetParser` (Jackson with snake_case naming, after schema validation) and `RewardsEngine.evaluate` for base earn and value only:
  - `FLOOR_PER_TXN`: `floor(amount / perAmount) × points`.
  - `FLOOR_ON_CYCLE_TOTAL`: `(floor((cycle + amount) / perAmount) − floor(cycle / perAmount)) × points`.
  - Value per redemption: `points × valuePerPoint`, scale 2, `RoundingMode.HALF_UP`.
  - Explanation step `base` with the base points. `newState.cycleEligibleSpend` = old + amount.
- [ ] **Step 4: Run.** Same command. Expected: 8 PASS.
- [ ] **Step 5: Commit** `feat(engine): parse rule sets and calculate base earn`.

---

### Task 7: Multipliers and exclusions

**Files:**
- Modify: `RewardsEngine.java`
- Test: `MultiplierAndExclusionTest.java`

- [ ] **Step 1: Write the failing tests** (empty state):
  - `dining1500OnGoldEarns200`: points 200; `appliedRuleKeys` contains exactly `base`, `dining-5x`; explanation has `dining-5x` with delta 160.
  - `unmentionedCategoryGetsBaseOnly`: `travel` ₹1,500 on gold → 40.
  - `highestFactorWins`: a rule set built from gold's JSON with a second multiplier `dining-3x` (factor 3, dining, no cap) added → ₹1,500 dining → 200, `appliedRuleKeys` lacks `dining-3x`.
  - `fuelIsExcluded`: ₹2,000 fuel on gold → 0 points; explanation's only step names `no-fuel` with delta 0; `appliedRuleKeys` is `["no-fuel"]`.
  - `exclusionBeatsMultiplier`: a rule set from gold's JSON with `dining` added to `no-fuel` categories → ₹1,500 dining → 0. (Build this JSON in the test without schema-level sanity checks; the schema allows it, F2 sanity checks will not.)
  - `excludedSpendLeavesStateUnchanged`: fuel ₹2,000 with any state → `newState` equals the input state.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*MultiplierAndExclusionTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Exclusion check first (return early). Then choose the matching multiplier with the highest factor (ties: first in list); `bonus = floor(base × (factor − 1))`.
- [ ] **Step 4: Run.** Same command. Expected: 6 PASS. Then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): apply category multipliers and exclusions`.

---

### Task 8: Caps

**Files:**
- Modify: `RewardsEngine.java`
- Test: `CapTest.java`

**Interfaces:**
- Cap order (fixed): first the cap named by the chosen multiplier, then each global cap in list order. For `BONUS_ONLY`, clip the bonus to headroom. For `TOTAL`, clip `base + bonus` to headroom, removing bonus before base. `headroom = max(0, limit − used)`. Add the points counted under the cap to `capPointsUsed[key]`. A cap is in `capsHit` only if it removed points.

- [ ] **Step 1: Write the failing tests** (`gold()`, dining ₹1,500 unless stated; state built with `capPointsUsed` only):
  - `belowCapUnclipped`: `dining-cap` used 2,340 → 200, `capsHit` empty, `newState.capUsed("dining-cap") == 2500`.
  - `partlyClipped`: used 2,400 → 140, `capsHit == ["dining-cap"]`.
  - `exactlyAtCap`: used 2,500 → 40, `capsHit == ["dining-cap"]`.
  - `aboveCapNeverNegative`: used 2,600 → 40, `newState.capUsed("dining-cap") == 2600`.
  - `totalCapOnCashback`: `cashback()`, `online-cap` used 1,450, ₹2,000 `online_shopping` → 50, `capsHit == ["online-cap"]`.
  - `globalCapClipsBaseOnlyPurchase`: `cashback()`, `monthly-cap` used 4,990, ₹2,000 `groceries` → 10, `capsHit == ["monthly-cap"]`.
  - `globalCapAppliesAfterCategoryCap`: `cashback()`, `online-cap` used 0, `monthly-cap` used 4,960, ₹2,000 `online_shopping` → 40, `capsHit == ["monthly-cap"]`.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*CapTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** the cap order above. Explanation gets one step per clipping cap with a negative delta.
- [ ] **Step 4: Run.** Same command, then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): apply category and global caps`.

---

### Task 9: Milestones, explanations and state

**Files:**
- Modify: `RewardsEngine.java`
- Test: `MilestoneAndStateTest.java`

**Interfaces:**
- A milestone pays `bonusPoints` once, when `before < threshold ≤ before + amount`, where `before = state.milestoneSpent(key)`. Milestone bonuses are not subject to caps. `newState.milestoneSpend[key] = before + amount` for earning purchases only.

- [ ] **Step 1: Write the failing tests** (`gold()`):
  - `crossingMilestonePaysOnce`: `annual-5l` spent 499,000, ₹1,500 shopping → 10,040 points; explanation includes `annual-5l` with delta 10,000.
  - `afterMilestoneNoBonus`: spent 500,500, ₹1,500 shopping → 40.
  - `exactlyReachingThresholdPays`: spent 498,500, ₹1,500 shopping → 10,040.
  - `excludedSpendDoesNotCountTowardsMilestone`: spent 499,000, ₹2,000 fuel → 0 points, `newState.milestoneSpent("annual-5l") == 499000`.
  - `explanationKeysExistInRuleSet`: dining ₹1,500 with `dining-cap` used 2,400 → every `ExplanationStep.ruleKey` is one of the rule set's keys, and the deltas sum to the result's points.
  - `inputStateIsNotModified`: evaluate with a state; the original state object still has its old values.
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*MilestoneAndStateTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** milestones as specified, after caps, and build `newState` as a new object.
- [ ] **Step 4: Run.** Same command, then `./gradlew :engine:test`. Expected: all PASS.
- [ ] **Step 5: Commit** `feat(engine): add milestones and immutable period state`.

---

### Task 10: Engine invariants (property tests)

**Files:**
- Test: `EngineInvariantsTest.java` (jqwik)

- [ ] **Step 1: Write the properties** with generators for: card (`gold()` or `cashback()`), any `Category`, amount between ₹0.01 and ₹10,00,000 (two decimal places), and a state with random cap usage between 0 and 2× each cap's limit and random milestone spend between 0 and ₹10,00,000.
  - `pointsAreNeverNegative`
  - `excludedCategoriesAlwaysEarnZero`
  - `capCountersNeverGrowPastLimit`: for each cap, if `capUsed` was ≤ limit before, it is ≤ limit after; if it was above, it is unchanged.
  - `explanationDeltasSumToPoints`
- [ ] **Step 2: Run.** `./gradlew :engine:test --tests '*EngineInvariantsTest'`. Expected: PASS. If a property fails, jqwik prints the shrunk counter-example. Fix the engine (not the property) and add that example as a plain unit test in the matching test class.
- [ ] **Step 3: Run everything.** `cd core-api && ./gradlew test` and `cd ai-service && uv run pytest -q`. Expected: all PASS. Push, and CI is green.
- [ ] **Step 4: Commit** `test(engine): add property tests for engine invariants`.
- [ ] **Step 5: Update `docs/plan/roadmap.md`:** mark F0 and F1 Done and F2 Next. Update the Commands block in `CLAUDE.md` if any command changed. Open the PR.
