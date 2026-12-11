# F0 and F1: one prompt per task

Copy-paste prompts for the 10 tasks in [the F0 and F1 plan](../plans/2026-12-11-f0-f1-foundations-and-engine.md). Each prompt stands on its own, so it works in Cursor, Claude Code or any other coding agent, in a fresh chat.

**How to use them**

- Run the tasks in order: 1, 2 and 3 can run in any order, 4 needs 2 and 3, 5 needs 2, and 6 to 10 build on each other.
- Use one chat per task. Start a new chat for the next task, so old context does not leak in.
- Each prompt makes the agent stop after its task and report. Read the report, check the diff, then commit (or let the agent commit) before the next task.
- Work on one branch for all ten tasks, for example `feat/f0-f1-foundations-engine`, and open one PR at the end (Task 10). Push earlier if you want a review.
- If a test's expected value looks wrong, do not let the agent change the number. Bring it to the project thread: the values come from the plan and were worked out by hand.

Decision logs: F0 tasks (1 to 4) log in `docs/decisions/F0-foundations.md`; F1 tasks (5 to 10) log in `docs/decisions/F1-rewards-engine.md`.

---

## Task 1: Local infrastructure

```text
You are working in the PointProof repo (credit card rewards assistant for India).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 1: Local infrastructure" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 1 only.

Goal: one command starts Postgres (with pgvector), Redis and MinIO locally for development.

Do this:
1. Create .env.example at the repo root with exactly:
   POSTGRES_USER=pointproof
   POSTGRES_PASSWORD=change-me
   POSTGRES_DB=pointproof
   MINIO_ROOT_USER=pointproof
   MINIO_ROOT_PASSWORD=change-me-too
   ANTHROPIC_API_KEY=
2. Create or extend .gitignore with: .env, **/build/, .gradle/, .venv/, __pycache__/, .idea/, .DS_Store. Never commit .env.
3. Create infra/docker-compose.yml:
   - First line: name: pointproof (so Docker Desktop groups the containers as "pointproof").
   - Services: postgres (image pgvector/pgvector:pg19, port 5432), redis (redis:7-alpine or a newer major, port 6379), minio (minio/minio, command: server /data --console-address ":9001", ports 9000 and 9001).
   - env_file: ../.env on the services that need it.
   - A named volume for each service's data.
   - Healthchecks, interval 5s, retries 10: postgres "pg_isready -U $${POSTGRES_USER}", redis "redis-cli ping", minio "curl -f http://localhost:9000/minio/health/live".
4. Verify, and show me the output:
   cp .env.example .env
   docker compose -f infra/docker-compose.yml up -d
   then wait about 30 seconds and run: docker compose -f infra/docker-compose.yml ps
   Expected: three services, each healthy.
   docker compose -f infra/docker-compose.yml exec postgres psql -U pointproof -c "CREATE EXTENSION IF NOT EXISTS vector;"
   Expected: CREATE EXTENSION.
   If a port is already taken on my machine, stop and tell me which one; do not change the ports silently.

Rules: no real secrets anywhere; no extra services beyond these three.

Decisions: log every choice (image tags, volume names, healthcheck details, anything the plan left open) in docs/decisions/F0-foundations.md using the decision-log skill's entry format, with at least two alternatives each.

When done: stop. Report the files changed, the verification output, then "Open assumptions" first and the one-line decision list last. Suggested commit message: chore(infra): add local Postgres, Redis and MinIO
```

---

## Task 2: core-api skeleton (engine and app modules)

```text
You are working in the PointProof repo.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 2" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 2 only.

Goal: a Gradle multi-project in core-api/ with two modules. :engine is a plain Java 21 library (no Spring). :app is a Spring Boot app that depends on :engine and has a passing health check test against a real Postgres in Testcontainers.

Do this:
1. From core-api/, generate the Spring Boot app (run this on my machine):
   curl https://start.spring.io/starter.zip -d type=gradle-project-kotlin -d language=java -d javaVersion=21 -d groupId=com.pointproof -d artifactId=app -d packageName=com.pointproof.core -d name=core-api -d dependencies=web,validation,data-jpa,flyway,postgresql,actuator,testcontainers -o app.zip && unzip app.zip -d app && rm app.zip
   Then move app/gradlew, app/gradlew.bat and app/gradle/ up to core-api/, and delete app/settings.gradle.kts.
2. core-api/settings.gradle.kts: rootProject.name = "core-api" and include("engine", "app").
3. core-api/engine/build.gradle.kts: plugin java-library; Java toolchain 21; implementation Jackson databind and networknt json-schema-validator; testImplementation JUnit Jupiter, AssertJ, jqwik (latest versions on Maven Central, check them, do not guess). Add:
   tasks.test { useJUnitPlatform { includeEngines("junit-jupiter", "jqwik") }; systemProperty("schemaDir", rootDir.resolve("../schema").canonicalPath) }
   The engine must have no Spring, JPA or database dependency of any kind.
4. In app/build.gradle.kts add implementation(project(":engine")).
5. Write the test first: core-api/app/src/test/java/com/pointproof/core/HealthEndpointIT.java
   - @SpringBootTest(webEnvironment = RANDOM_PORT), @Testcontainers
   - @Container @ServiceConnection static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg19").asCompatibleSubstituteFor("postgres"));
   - Test healthIsUpWhenPostgresIsReachable: GET /actuator/health returns 200 and the body contains "status":"UP".
6. core-api/app/src/main/resources/application.yml with management.endpoints.web.exposure.include: health and spring.jpa.open-in-view: false. Keep this file even if the test passes without it.
7. Run: cd core-api && ./gradlew :app:test --tests '*HealthEndpointIT' then ./gradlew test. Show me the output.
   If Flyway or Testcontainers refuses Postgres 19, switch to pgvector/pgvector:pg18 here AND in infra/docker-compose.yml, and log it as a decision.

Rules: constructor injection, records for DTOs, no secrets in application.yml (read from environment).

Decisions: log in docs/decisions/F0-foundations.md (Spring Boot version, library versions, module layout, any deviation from the plan), entry format from the decision-log skill.

When done: stop. Report files changed and test output, "Open assumptions" first, decision list last. Suggested commit: feat(core-api): add Spring Boot app and engine modules with health check
```

---

## Task 3: ai-service skeleton

```text
You are working in the PointProof repo.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 3" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 3 only.

Goal: a Python 3.12 FastAPI service in ai-service/, managed by uv, with a tested GET /health endpoint, Ruff lint and format passing.

Do this, test first:
1. From the repo root: uv init --app --python 3.12 ai-service && cd ai-service && uv add fastapi "uvicorn[standard]" pydantic && uv add --dev pytest ruff httpx
   Delete the generated main.py at the ai-service root.
2. Write ai-service/tests/test_health.py with test_health_returns_ok: using fastapi.testclient.TestClient(app), GET /health returns status_code 200 and json() == {"status": "ok"}.
3. Run uv run pytest -q. It must FAIL (import error). Show me.
4. Create ai-service/app/__init__.py and ai-service/app/main.py: app = FastAPI(title="PointProof AI service") and a typed handler def health() -> dict[str, str] on GET /health.
5. Add to pyproject.toml:
   [tool.ruff]
   line-length = 100
   [tool.ruff.lint]
   select = ["E", "F", "I", "B", "UP"]
6. Run uv run pytest -q && uv run ruff check . && uv run ruff format --check . All must pass. Show me.

Rules: type hints everywhere; no LLM calls; no API keys in code.

Decisions: log in docs/decisions/F0-foundations.md with the decision-log entry format (package layout, versions, anything not stated in the plan).

When done: stop. Report files changed and command output, "Open assumptions" first, decision list last. Suggested commit: feat(ai-service): add FastAPI skeleton with health check
```

---

## Task 4: Continuous integration

```text
You are working in the PointProof repo. Tasks 2 and 3 are done: core-api/ (Gradle) and ai-service/ (uv) both exist with passing tests.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 4" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 4 only.

Goal: GitHub Actions runs the Java and Python checks on every push and pull request.

Do this:
1. Create .github/workflows/ci.yml, triggered on push and pull_request, with two jobs on ubuntu-latest:
   - core-api: actions/checkout, actions/setup-java (distribution temurin, java-version 21, cache gradle), defaults.run.working-directory core-api, run ./gradlew test. Docker is available on ubuntu-latest, so Testcontainers works there.
   - ai-service: actions/checkout, astral-sh/setup-uv, working-directory ai-service, run uv sync, uv run ruff check ., uv run ruff format --check ., uv run pytest -q.
   Use the current major version of each action (check, do not guess).
2. Make sure core-api/gradlew is executable in git (git update-index --chmod=+x core-api/gradlew if needed).
3. Tell me the exact commands to push the branch and open a draft PR so I can check that both jobs go green. Do not push yourself unless I say so.

Decisions: log in docs/decisions/F0-foundations.md (action versions, caching, job split, triggers), decision-log entry format.

When done: stop. Report the workflow file, "Open assumptions" first, decision list last. Remind me to protect main in GitHub settings (require a PR and both checks). Suggested commit: ci: run Java and Python checks on push and pull request
```

---

## Task 5: Reward rule schema and fixtures

```text
You are working in the PointProof repo. core-api/ exists with an :engine module (plain Java 21, JUnit 5, AssertJ, jqwik, networknt json-schema-validator; the test task sets the system property schemaDir to the repo's schema/ folder).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 5" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Data model" section of docs/design/solution-design.md. Work on Task 5 only.

Goal: schema/reward-rules.schema.json is the single source of truth for a card's reward rules, with two FICTIONAL example cards that later become the engine's test fixtures. Never use real card terms from memory.

Schema (JSON Schema 2020-12; additionalProperties: false on every object; every rule object requires key matching ^[a-z0-9][a-z0-9-]*$; snake_case field names):
- card: string, required
- version: integer >= 1, required
- currency: const "INR", required
- earn (required): {key, points: integer > 0, per_amount: number > 0, rounding: "floor_per_txn" | "floor_on_cycle_total"}
- multipliers: array of {key, categories: [category] minItems 1, factor: number > 0, cap?: string}
- caps: array of {key, limit_points: integer > 0, period, applies_to: "bonus_only" | "total"}
  Put this in the caps description: a cap named by a multiplier's cap applies only to purchases that multiplier matches; a cap no multiplier names is GLOBAL and applies to every earning purchase.
- exclusions: array of {key, categories: [category] minItems 1}
- milestones: array of {key, spend_threshold: number > 0, period, bonus_points: integer > 0}
- redemption (required, minItems 1): array of {key, type: "statement_credit" | "partner_portal" | "air_miles" | "vouchers" | "cashback", value_per_point: number > 0}
- fees: {key, annual_fee: number >= 0, waiver_spend: number > 0 or null}
- $defs/period: "statement_cycle" | "calendar_month" | "card_year"
- $defs/category: dining, groceries, online_shopping, shopping, travel, flights, hotels, fuel, rent, wallet_load, utilities, government, insurance, education, emi, entertainment, other

Fixtures:
- schema/examples/demo-bank-gold.json: card demo-bank-gold, version 1; earn key base, 4 points per 150, floor_per_txn; multiplier dining-5x, [dining], factor 5, cap dining-cap; cap dining-cap 2500, statement_cycle, bonus_only; exclusion no-fuel [fuel, rent, wallet_load]; milestone annual-5l, 500000, card_year, 10000; redemption cash statement_credit 0.20 and flights partner_portal 0.50; fees key fees, annual_fee 2500, waiver_spend 300000. It must match the design doc's example.
- schema/examples/demo-cashback.json: card demo-cashback, version 1; earn base 1 point per 100, floor_on_cycle_total; multiplier online-5x [online_shopping] factor 5 cap online-cap; caps online-cap 1500 statement_cycle total, and monthly-cap 5000 calendar_month total (global, named by no multiplier); exclusion no-fuel-rent [fuel, rent, wallet_load]; no milestones; redemption cash cashback 1.00; fees annual_fee 999, waiver_spend 200000.

Test first, in core-api/engine/src/test/java/com/pointproof/engine/:
- Fixtures.java: Fixtures.schemaDir(): Path from System.getProperty("schemaDir"); Fixtures.read(String fileName): String reading from schema/examples/.
- RewardRulesSchemaTest.java, validating with networknt against schema/reward-rules.schema.json:
  demoBankGoldIsValid and demoCashbackIsValid: zero errors.
  multiplierFactorZeroIsRejected: gold with multipliers[0].factor = 0 gives at least one error.
  ruleWithoutKeyIsRejected: gold with earn.key removed gives at least one error.
  unknownCategoryIsRejected: exclusions[0].categories = ["petrol"] gives at least one error.
Run cd core-api && ./gradlew :engine:test --tests '*RewardRulesSchemaTest' and show it FAIL, then write the schema and fixtures, run again: 5 PASS.

Decisions: log in docs/decisions/F1-rewards-engine.md (create it with heading "# F1 Rewards engine: decisions"), entry format from the decision-log skill. Schema shape choices matter here: list them all.

When done: stop. Report, "Open assumptions" first, decision list last. Remind me to check the schema against the public terms pages of two of my real cards and note in the PR whether each rule fits. Suggested commit: feat(schema): add reward rule JSON Schema with two fictional cards
```

---

## Task 6: Engine model, parser and base earn

```text
You are working in the PointProof repo. The :engine module in core-api/ has the schema tests passing, with fixtures schema/examples/demo-bank-gold.json and demo-cashback.json.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 6" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 6 only.

Hard rules: package com.pointproof.engine; no Spring, no database, never read the current time; money is BigDecimal rupees, never double or float; points are long and fractional points are floored; records for data types.

Build these (in engine/src/main/java/com/pointproof/engine/):
- enums: Category (values match the schema's category list, serialised lower snake case), Rounding {FLOOR_PER_TXN, FLOOR_ON_CYCLE_TOTAL}, Period {STATEMENT_CYCLE, CALENDAR_MONTH, CARD_YEAR}, CapScope {BONUS_ONLY, TOTAL}, RedemptionType, Channel {ONLINE, OFFLINE, UPI}
- records: Earn(String key, int points, BigDecimal perAmount, Rounding rounding); Multiplier(String key, Set<Category> categories, BigDecimal factor, String capKey nullable); Cap(String key, long limitPoints, Period period, CapScope appliesTo); Exclusion(String key, Set<Category> categories); Milestone(String key, BigDecimal spendThreshold, Period period, long bonusPoints); Redemption(String key, RedemptionType type, BigDecimal valuePerPoint); Fees(String key, BigDecimal annualFee, BigDecimal waiverSpend nullable); RuleSet(String card, int version, Earn earn, List<Multiplier> multipliers, List<Cap> caps, List<Exclusion> exclusions, List<Milestone> milestones, List<Redemption> redemption, Fees fees), absent lists become empty lists
- RuleSetParser.parse(String json): RuleSet. Validate against the schema FIRST; on errors throw InvalidRuleSetException (unchecked) listing them; then map with Jackson using snake_case naming.
- Purchase(Category category, String merchantNorm, BigDecimal amount, LocalDate date, Channel channel)
- PeriodState(Map<String, Long> capPointsUsed, Map<String, BigDecimal> milestoneSpend, BigDecimal cycleEligibleSpend): static empty(); capUsed(key) returns 0 if absent; milestoneSpent(key) returns 0 if absent; maps copied immutably.
- ExplanationStep(String ruleKey, String description, long pointsDelta)
- RewardResult(long points, Map<String, BigDecimal> valueByRedemption, List<String> appliedRuleKeys, List<String> capsHit, List<ExplanationStep> explanation, PeriodState newState)
- RewardsEngine: final, stateless, public RewardResult evaluate(RuleSet rules, Purchase purchase, PeriodState state)

In this task, evaluate does base earn and value only:
- FLOOR_PER_TXN: floor(amount / perAmount) x points
- FLOOR_ON_CYCLE_TOTAL: (floor((cycle + amount) / perAmount) - floor(cycle / perAmount)) x points, where cycle = state.cycleEligibleSpend
- value per redemption = points x valuePerPoint, scale 2, RoundingMode.HALF_UP
- one explanation step "base" with the base points; newState.cycleEligibleSpend = old + amount
- amount <= 0 throws IllegalArgumentException

Tests first. Add to Fixtures: gold(), cashback() (parse the example files) and purchase(Category c, String amount) with date 2027-01-15 and channel ONLINE.
RuleSetParserTest:
- parsesDemoBankGold: card "demo-bank-gold", earn.points 4, earn.perAmount equals 150, one multiplier with factor 5 and capKey "dining-cap", two redemptions
- rejectsInvalidJson: gold with factor 0 throws InvalidRuleSetException
BaseEarnTest (gold(), empty state unless stated; compare BigDecimal with isEqualByComparingTo):
- shopping1500Earns40: 40 points; cash 8.00, flights 20.00
- belowOneBlockEarnsZero: Rs 149 gives 0
- flooredPerTransaction: Rs 299 gives 4
- paiseAreFlooredNotRounded: Rs 1499.99 gives 36
- cycleTotalRounding: cashback(), state cycleEligibleSpend 150, Rs 99 groceries gives 1
- nonPositiveAmountThrows: Rs 0 and Rs -10 throw IllegalArgumentException
Run ./gradlew :engine:test --tests '*RuleSetParserTest' --tests '*BaseEarnTest': show FAIL, implement, then 8 PASS. Then ./gradlew :engine:test: all pass.

Do not change any expected number in a test. If you believe one is wrong, stop and explain why.

Decisions: log in docs/decisions/F1-rewards-engine.md, decision-log entry format (record vs class choices, BigDecimal division scale, parser design, exception type).

When done: stop. Report, "Open assumptions" first, decision list last. Suggested commit: feat(engine): parse rule sets and calculate base earn
```

---

## Task 7: Multipliers and exclusions

```text
You are working in the PointProof repo. The rewards engine in core-api/engine (package com.pointproof.engine) parses rule sets and calculates base earn, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 7" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 7 only.

Behaviour to add to RewardsEngine.evaluate:
1. Exclusions first: if the purchase category is in any exclusion, return 0 points immediately. appliedRuleKeys is exactly [the exclusion key]; the explanation has one step with that key and delta 0; newState equals the input state (excluded spend changes nothing).
2. Then multipliers: among multipliers whose categories include the purchase category, pick the highest factor (ties: first in list). bonus = floor(base x (factor - 1)). Add an explanation step with the multiplier key and the bonus as delta; appliedRuleKeys = [base, multiplierKey].

Tests first, in MultiplierAndExclusionTest (empty state):
- dining1500OnGoldEarns200: 200 points; appliedRuleKeys contains exactly "base", "dining-5x"; explanation has "dining-5x" with delta 160
- unmentionedCategoryGetsBaseOnly: travel Rs 1,500 on gold gives 40
- highestFactorWins: gold's JSON plus a second multiplier dining-3x (factor 3, [dining], no cap); dining Rs 1,500 gives 200 and appliedRuleKeys lacks "dining-3x"
- fuelIsExcluded: Rs 2,000 fuel on gold gives 0; only explanation step is "no-fuel" with delta 0; appliedRuleKeys is ["no-fuel"]
- exclusionBeatsMultiplier: gold's JSON with "dining" added to no-fuel's categories; dining Rs 1,500 gives 0 (build this JSON in the test; the schema allows it)
- excludedSpendLeavesStateUnchanged: fuel Rs 2,000 with a non-empty state; newState equals the input state
Run ./gradlew :engine:test --tests '*MultiplierAndExclusionTest': show FAIL, implement, 6 PASS. Then ./gradlew :engine:test: all pass.

Hard rules: BigDecimal for money, long for points, floor fractional points, no Spring, no clock. Do not change any expected number; if one looks wrong, stop and explain.

Decisions: log in docs/decisions/F1-rewards-engine.md (tie-breaking, where exclusion lives, how JSON is modified in tests), decision-log entry format.

When done: stop. Report, "Open assumptions" first, decision list last. Suggested commit: feat(engine): apply category multipliers and exclusions
```

---

## Task 8: Caps

```text
You are working in the PointProof repo. The rewards engine in core-api/engine handles base earn, multipliers and exclusions, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 8" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 8 only.

Cap rules (fixed order):
1. First the cap named by the chosen multiplier's capKey (if any), then every GLOBAL cap (a cap no multiplier names) in list order.
2. headroom = max(0, limit - used), where used = state.capUsed(key). Never negative.
3. BONUS_ONLY: clip the bonus to headroom. TOTAL: clip base + bonus to headroom, removing bonus before base.
4. Add the points counted under the cap to newState capPointsUsed[key]. If used was already above the limit, it stays unchanged.
5. A cap goes in capsHit only if it removed points. Each clipping cap adds an explanation step with a negative delta.

Tests first, in CapTest (gold(), dining Rs 1,500 unless stated; state with capPointsUsed only):
- belowCapUnclipped: dining-cap used 2,340 gives 200; capsHit empty; newState.capUsed("dining-cap") == 2500
- partlyClipped: used 2,400 gives 140; capsHit == ["dining-cap"]
- exactlyAtCap: used 2,500 gives 40; capsHit == ["dining-cap"]
- aboveCapNeverNegative: used 2,600 gives 40; newState.capUsed("dining-cap") == 2600
- totalCapOnCashback: cashback(), online-cap used 1,450, Rs 2,000 online_shopping gives 50; capsHit == ["online-cap"]
- globalCapClipsBaseOnlyPurchase: cashback(), monthly-cap used 4,990, Rs 2,000 groceries gives 10; capsHit == ["monthly-cap"]
- globalCapAppliesAfterCategoryCap: cashback(), online-cap used 0, monthly-cap used 4,960, Rs 2,000 online_shopping gives 40; capsHit == ["monthly-cap"]
Run ./gradlew :engine:test --tests '*CapTest': show FAIL, implement, 7 PASS. Then ./gradlew :engine:test: all pass.

Note on the cashback card: earn uses floor_on_cycle_total, so with an empty cycle, Rs 2,000 gives base 20 and online 5x gives bonus 80 (total 100) before caps.

Hard rules: points never negative, BigDecimal for money, long for points, no Spring, no clock. Do not change any expected number; if one looks wrong, stop and explain your arithmetic.

Decisions: log in docs/decisions/F1-rewards-engine.md (how cap state is updated, ordering, the above-limit case), decision-log entry format.

When done: stop. Report, "Open assumptions" first, decision list last. Suggested commit: feat(engine): apply category and global caps
```

---

## Task 9: Milestones, explanations and state

```text
You are working in the PointProof repo. The rewards engine in core-api/engine handles base earn, multipliers, exclusions and caps, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 9" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 9 only.

Milestone rules:
- before = state.milestoneSpent(key). A milestone pays bonusPoints once, when before < threshold <= before + amount.
- Milestones are evaluated after caps and are NOT subject to caps.
- newState milestoneSpend[key] = before + amount, for earning purchases only. Excluded purchases change nothing.
- Each paid milestone adds an explanation step with its key and the bonus as delta.
- newState is always a new object; the input state is never modified.

Tests first, in MilestoneAndStateTest (gold()):
- crossingMilestonePaysOnce: annual-5l spent 499,000, Rs 1,500 shopping gives 10,040; explanation includes "annual-5l" with delta 10,000
- afterMilestoneNoBonus: spent 500,500, Rs 1,500 shopping gives 40
- exactlyReachingThresholdPays: spent 498,500, Rs 1,500 shopping gives 10,040
- excludedSpendDoesNotCountTowardsMilestone: spent 499,000, Rs 2,000 fuel gives 0; newState.milestoneSpent("annual-5l") == 499000
- explanationKeysExistInRuleSet: dining Rs 1,500 with dining-cap used 2,400; every ExplanationStep.ruleKey is a key in the rule set, and the deltas sum to the result's points
- inputStateIsNotModified: evaluate with a state; the original state still has its old values
Run ./gradlew :engine:test --tests '*MilestoneAndStateTest': show FAIL, implement, 6 PASS. Then ./gradlew :engine:test: all pass.

Hard rules: BigDecimal for money, long for points, no Spring, no clock, immutable state. Do not change any expected number; if one looks wrong, stop and explain.

Decisions: log in docs/decisions/F1-rewards-engine.md (state immutability approach, milestone placement, period handling left for later), decision-log entry format.

When done: stop. Report, "Open assumptions" first, decision list last. Suggested commit: feat(engine): add milestones and immutable period state
```

---

## Task 10: Engine invariants (property tests) and wrap-up

```text
You are working in the PointProof repo. The rewards engine in core-api/engine is feature complete for F1 (base earn, multipliers, exclusions, caps, milestones), with unit tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 10" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 10 only.

Goal: jqwik property tests prove the engine's invariants over random inputs.

Write core-api/engine/src/test/java/com/pointproof/engine/EngineInvariantsTest.java with generators for:
- card: gold() or cashback()
- any Category
- amount between Rs 0.01 and Rs 10,00,000 with two decimal places (BigDecimal, not double)
- state: random cap usage between 0 and 2x each cap's limit, random milestone spend between 0 and Rs 10,00,000, random cycleEligibleSpend
Properties:
- pointsAreNeverNegative
- excludedCategoriesAlwaysEarnZero
- capCountersNeverGrowPastLimit: for each cap, if capUsed was <= limit before, it is <= limit after; if it was above, it is unchanged
- explanationDeltasSumToPoints

Run ./gradlew :engine:test --tests '*EngineInvariantsTest'. If a property fails, jqwik prints a shrunk counter-example: fix the ENGINE, never weaken the property, and add that example as a plain unit test in the matching test class. Explain each fix to me.

Then:
1. Run everything: cd core-api && ./gradlew test, and cd ai-service && uv run pytest -q. All must pass. Show me.
2. Update docs/plan/roadmap.md: mark F0 and F1 Done and F2 Next. Update the Commands block in CLAUDE.md if any command changed.
3. Draft the PR description for the whole branch: summary, how to run, the full "## Design decisions" list from docs/decisions/F0-foundations.md and F1-rewards-engine.md (one line each, D<n> title: chosen), and "Open assumptions" at the top. Do not push or open the PR yourself unless I say so.

Decisions: log in docs/decisions/F1-rewards-engine.md, decision-log entry format.

When done: stop. Report, "Open assumptions" first, decision list last. Suggested commit: test(engine): add property tests for engine invariants
```
