# F0 and F1: one prompt per task

Copy-paste prompts for the 10 tasks in [the F0 and F1 plan](../plans/2026-12-11-f0-f1-foundations-and-engine.md). Each prompt stands on its own, so it works in Cursor, Claude Code or any other coding agent, in a fresh chat.

**How to use them**

- Run the tasks in order: 1, 2 and 3 can run in any order, 4 needs 2 and 3, 5 needs 2, and 6 to 10 build on each other.
- Use one chat per task. Start a new chat for the next task, so old context does not leak in.
- Each prompt makes the agent stop after its task and report. Read the report, check the diff, then commit (or let the agent commit) before the next task.
- Work on one branch for all ten tasks, for example `feat/f0-f1-foundations-engine`, and open one PR at the end (Task 10). Push earlier if you want a review.
- If a test's expected value looks wrong, do not let the agent change the number. Bring it to the project thread: the values come from the plan and were worked out by hand.

Challenges: every task also appends the problems it hit to `docs/challenges/F0-foundations.md` or `docs/challenges/F1-rewards-engine.md` (format in `docs/challenges/README.md`).

Decision logs: F0 tasks (1 to 4) log in `docs/decisions/F0-foundations.md`; F1 tasks (5 to 10) append to `docs/decisions/F1-rewards-engine.md`, which already holds D1 to D12 for the schema design (agreed 2026-12-13).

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

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F0-foundations.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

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

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F0-foundations.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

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

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F0-foundations.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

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

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F0-foundations.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report the workflow file, "Open assumptions" first, decision list last. Remind me to protect main in GitHub settings (require a PR and both checks). Suggested commit: ci: run Java and Python checks on push and pull request
```

---

## Task 5: Reward rule schema and fixtures

```text
You are working in the PointProof repo. core-api/ exists with an :engine module (plain Java 21, JUnit, AssertJ, jqwik, networknt json-schema-validator; the test task sets the system property schemaDir to the repo's schema/ folder).

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 5" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md (the schema table and the three fixture JSON files are there), docs/decisions/F1-rewards-engine.md (D1 to D12 explain the schema design) and the "Data model" section of docs/design/solution-design.md. Work on Task 5 only.

Goal: schema/reward-rules.schema.json is the single source of truth for a card's reward rules. It is GENERIC: every card is composed from four building blocks, so a new card is new data, never a new field.
1. Condition ("when"): categories, merchants, channels, international, min_amount; fields are ANDed; optional "any" (list of leaves, one must match) and "not" (one leaf that must not match); one level of nesting only.
2. Earn: base "earn" (points_per_amount or percent, with rounding and optional min_txn_amount) and "accelerators" (a condition plus a multiplier or percent, optionally linked to a cap).
3. Cap: limit per reset period (statement_cycle, calendar_month, calendar_quarter, card_year), bonus_only or total, linked to an accelerator, or scoped by its own "when", or global.
4. Milestone: spend threshold per period (or card_setup_window with window_days) with a reward that is a bonus, a voucher or a benefit.
Plus: reward_unit (points or cashback in rupees), exclusions with excludes_from (earn, milestones; absent means both), redemption (required for points cards), fees, points_validity_months, and not_modelled (quotes the blocks cannot express; never calculated).

Rules: JSON Schema 2020-12; additionalProperties: false on every object; keys match ^[a-z0-9][a-z0-9-]*$; snake_case; schema_version const 2. Write the condition semantics and the cap scope rule from the plan into the schema's description fields. Copy the three fixtures (demo-bank-gold, demo-cashback, demo-percent-back) EXACTLY from the plan. They are fictional; never use real card terms from memory.

Test first, in core-api/engine/src/test/java/com/pointproof/engine/:
- Fixtures.java: schemaDir(): Path from System.getProperty("schemaDir"); read(String fileName): String reading from schema/examples/.
- RewardRulesSchemaTest.java (networknt against the schema; modify fixture JSON with Jackson's tree model):
  demoBankGoldIsValid, demoCashbackIsValid, demoPercentBackIsValid: zero errors.
  multiplierFactorZeroIsRejected: gold accelerators[0].earn.factor = 0.
  ruleWithoutKeyIsRejected: gold with earn.key removed.
  unknownCategoryIsRejected: gold exclusions[0].when.categories = ["petrol"].
  unknownFieldIsRejected: gold earn.bonus = 1 added.
  emptyConditionIsRejected: gold exclusions[0].when = {}.
  nestedAnyIsRejected: gold accelerators[0].when = {"any": [{"any": [{"categories": ["dining"]}]}]}.
  windowWithoutDaysIsRejected: gold milestones[2].window_days removed.
  pointsCardWithoutRedemptionIsRejected: gold with redemption removed.
  Each "Rejected" test expects at least one error.
Run cd core-api && ./gradlew :engine:test --tests '*RewardRulesSchemaTest' and show it FAIL, then write the schema and fixtures, run again: 11 PASS.

Decisions: append to docs/decisions/F1-rewards-engine.md, continuing the numbering after the existing entries, in the decision-log entry format. The overall design is already decided (D1 to D12); log only the choices you make implementing it (for example how if/then is written, how conditions are defined in $defs).

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: feat(schema): add reward rule JSON Schema with three fictional cards
```

---

## Task 6: Engine model, parser and base earn

```text
You are working in the PointProof repo. The :engine module in core-api/ has the schema tests passing, with three fictional fixtures in schema/examples/.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 6" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md (it lists every enum, record and sealed interface with exact signatures), and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 6 only.

Hard rules: package com.pointproof.engine; no Spring, no database, never read the current time; money is BigDecimal rupees, never double or float; records for data; sealed interfaces for EarnRate (PointsPerAmount, Percent), Boost (Multiplier, Percent) and MilestoneReward (Bonus, Voucher, Benefit).

Units: the engine counts whole units, points on a points card and paise on a cashback card. earned, explanation deltas and cap counters are units; RuleSet.toUnits converts a limit or bonus written in the card's reward unit. Value: points cards get earned x valuePerPoint per redemption (scale 2, HALF_UP); cashback cards get exactly one entry, cashback = earned / 100.

RuleSetParser.parse(json): validate against the schema first, then these cross-field checks, and throw InvalidRuleSetException (unchecked) listing every error with the offending key: keys unique across the rule set; an accelerator's cap names an existing cap that has no "when"; percent earn only on cashback cards and points_per_amount only on points cards; on points cards, cap limit and bonus amount are whole numbers. Map with Jackson (snake_case, "type"-based polymorphism).

In this task, evaluate does base earn and value only:
- below earn.minTxnAmount: base 0, explanation step "base" saying so
- PointsPerAmount FLOOR_PER_TXN: floor(amount / perAmount) x points
- PointsPerAmount FLOOR_ON_CYCLE_TOTAL: (floor((cycle + amount) / perAmount) - floor(cycle / perAmount)) x points, cycle = state.cycleEligibleSpend
- Percent FLOOR_PER_TXN: floor(amount x percent) paise; FLOOR_ON_CYCLE_TOTAL: floor((cycle + amount) x percent) - floor(cycle x percent)
- explanation step "base" with the base units; newState.cycleEligibleSpend = old + amount if the minimum was met, else unchanged
- amount <= 0 throws IllegalArgumentException

Tests first. Fixtures: gold(), cashback(), percentBack(); purchase(Category, String amount) with merchant "demo-merchant", date 2027-01-15, ONLINE, domestic; purchaseAt(Category, String amount, String merchant); international(Category, String amount).
RuleSetParserTest:
- parsesDemoBankGold: card "demo-bank-gold", POINTS, earn.rate PointsPerAmount(4, 150), two accelerators (first dining-5x, Multiplier factor 5, capKey "dining-cap"), two redemptions, three milestones (third: windowDays 90, Benefit), pointsValidityMonths 24
- parsesDemoPercentBack: CASHBACK, earn.rate Percent(1), minTxnAmount 100, accelerator when.not.merchants {"demo-mart"}, caps[1].when.categories {INSURANCE}, exclusions[1].excludesFrom {EARN}, one notModelled
- rejectsInvalidJson (factor 0), rejectsUnknownCapReference (accelerators[0].cap = "no-such-cap", message contains it), rejectsDuplicateKeys (caps[0].key = "base"), rejectsConditionOnLinkedCap (caps[0].when = {"categories": ["dining"]}), rejectsPercentOnPointsCard (accelerators[0].earn = {"type": "percent", "percent": 10}), rejectsFractionalPointsLimit (caps[0].limit = 2500.5): all throw InvalidRuleSetException
BaseEarnTest (empty state; BigDecimal with isEqualByComparingTo):
- shopping1500Earns40: gold, 40, POINTS; cash 8.00, flights 20.00
- belowOneBlockEarnsZero: gold Rs 149 gives 0
- flooredPerTransaction: gold Rs 299 gives 4
- paiseAreFlooredNotRounded: gold Rs 1499.99 gives 36
- cycleTotalRounding: cashback, cycleEligibleSpend 150, Rs 99 groceries gives 1
- percentBaseEarn: percentBack Rs 2,000 shopping gives 2000, CASHBACK, valueByRedemption exactly {cashback: 20.00}
- percentFloorsToWholePaise: percentBack Rs 1,234.56 shopping gives 1234
- belowMinimumTransactionEarnsZero: percentBack Rs 99 shopping gives 0; only step "base", delta 0, description names the Rs 100 minimum
- exactlyMinimumTransactionEarns: percentBack Rs 100 shopping gives 100
- nonPositiveAmountThrows: Rs 0 and Rs -10
Run ./gradlew :engine:test --tests '*RuleSetParserTest' --tests '*BaseEarnTest': show FAIL, implement, then 18 PASS. Then ./gradlew :engine:test: all pass.

Do not change any expected number in a test. If you believe one is wrong, stop and explain why.

Decisions: append to docs/decisions/F1-rewards-engine.md, decision-log entry format (Jackson polymorphism setup, BigDecimal division scale, where cross-field checks live, exception type).

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: feat(engine): parse rule sets and calculate base earn
```

---

## Task 7: Conditions, accelerators and exclusions

```text
You are working in the PointProof repo. The rewards engine in core-api/engine (package com.pointproof.engine) parses rule sets and calculates base earn, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 7" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 7 only.

Behaviour to add:
1. Condition.matches(purchase): every field present must match (AND); empty fields match everything; if "any" is non-empty, at least one leaf must match; if "not" is set, it must not match; minAmount is inclusive; merchants compare exactly.
2. Earn exclusion first: the first exclusion (list order) whose excludesFrom has EARN and whose when matches. Then earned 0, appliedRuleKeys exactly [its key], one explanation step with its key and delta 0, cap counters and cycleEligibleSpend unchanged.
3. A purchase below earn.minTxnAmount earns nothing: skip accelerators (and, from Task 8, caps).
4. Accelerators: for each matching one, Multiplier bonus = floor(base x (factor - 1)); Percent bonus = floor(amount x percent) - base (always per transaction). Ignore bonuses <= 0. Choose the largest bonus (ties: first in list). Step with its key and bonus; appliedRuleKeys = [base, key].

Tests first.
ConditionTest (hand-built Conditions):
- emptyFieldsMatchEverything: only international = false matches domestic, not international
- fieldsAreAnded: categories {DINING} + channels {OFFLINE} does not match an ONLINE dining purchase
- anyNeedsOneLeaf: any [{categories {DINING}}, {merchants {"demo-mart"}}] matches groceries at demo-mart, not groceries at demo-merchant
- notExcludes: categories {GROCERIES}, not {merchants {"demo-mart"}} matches groceries at demo-merchant, not at demo-mart
- minAmountIsInclusive: minAmount 500 matches Rs 500, not Rs 499.99
AcceleratorAndExclusionTest (empty state):
- dining1500OnGoldEarns200: 200; appliedRuleKeys exactly base, dining-5x; step dining-5x delta 160
- unmentionedCategoryGetsBaseOnly: travel Rs 1,500 on gold gives 40
- merchantAccelerator: gold Rs 1,500 shopping at demo-style gives 400; appliedRuleKeys base, partner-10x
- largestBonusWinsAcrossCategoryAndMerchant: gold Rs 1,500 dining at demo-mart gives 400; no dining-5x
- highestFactorWins: gold JSON plus accelerator dining-3x ([dining], factor 3, no cap); dining Rs 1,500 gives 200, no dining-3x
- percentAccelerator: percentBack Rs 2,000 dining gives 20000; steps base 2000 and everyday-10pct 18000
- excludedMerchantFallsBackToBase: percentBack Rs 2,000 groceries at demo-mart gives 2000; appliedRuleKeys ["base"]
- fuelIsExcluded: gold Rs 2,000 fuel gives 0; only step no-fuel delta 0; appliedRuleKeys ["no-fuel"]
- exclusionBeatsAccelerator: gold JSON with dining added to no-fuel; dining Rs 1,500 gives 0
- internationalIsExcludedFromEarn: percentBack international(SHOPPING, "5000") gives 0; appliedRuleKeys ["no-international"]
- excludedSpendLeavesStateUnchanged: gold fuel Rs 2,000 with a non-empty state; newState equals input
Run ./gradlew :engine:test --tests '*ConditionTest' --tests '*AcceleratorAndExclusionTest': show FAIL, implement, 16 PASS. Then ./gradlew :engine:test: all pass.

Hard rules: BigDecimal for money, long for units, floor fractions, no Spring, no clock. Do not change any expected number; if one looks wrong, stop and explain.

Decisions: append to docs/decisions/F1-rewards-engine.md (where matching lives, tie-breaking, how test JSON is modified), decision-log entry format.

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: feat(engine): match conditions, apply accelerators and exclusions
```

---

## Task 8: Caps

```text
You are working in the PointProof repo. The rewards engine in core-api/engine handles conditions, base earn, accelerators and exclusions, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 8" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 8 only.

Cap rules (fixed order):
1. First the cap named by the CHOSEN accelerator (if any). Then, in list order, every cap no accelerator names whose "when" matches the purchase (no "when" = global). Caps named by an accelerator that was not chosen are skipped.
2. limitUnits = rules.toUnits(limit) (rupees x 100 on cashback cards); headroom = max(0, limitUnits - state.capUsed(key)). Never negative.
3. BONUS_ONLY clips the bonus; TOTAL clips base + bonus, removing bonus before base.
4. Add the units counted under the cap to newState capUsed[key]. If used was already above the limit, it stays unchanged.
5. A cap is in capsHit only if it removed units; each clipping cap adds a step with a negative delta.

Tests first, in CapTest (state with capUsed only):
- belowCapUnclipped: gold dining Rs 1,500, dining-cap used 2,340 gives 200; capsHit empty; newState.capUsed("dining-cap") == 2500
- partlyClipped: used 2,400 gives 140; capsHit ["dining-cap"]
- exactlyAtCap: used 2,500 gives 40; capsHit ["dining-cap"]
- aboveCapNeverNegative: used 2,600 gives 40; capUsed stays 2600
- unchosenAcceleratorCapUntouched: gold Rs 1,500 dining at demo-mart; partner-cap 360, dining-cap 0
- totalCapOnCashback: cashback, online-cap used 1,450, Rs 2,000 online_shopping gives 50; capsHit ["online-cap"]
- globalCapClipsBaseOnlyPurchase: cashback, monthly-cap used 4,990, Rs 2,000 groceries gives 10; capsHit ["monthly-cap"]
- globalCapAppliesAfterCategoryCap: cashback, online-cap 0, monthly-cap 4,960, Rs 2,000 online_shopping gives 40; capsHit ["monthly-cap"]
- rupeeCapBonusOnlyLeavesBase: percentBack, everyday-cap used 95,000, Rs 2,000 dining gives 7000; capsHit ["everyday-cap"]; capUsed 100000
- fullRupeeCapPaysBaseRate: everyday-cap used 100,000, Rs 2,000 dining gives 2000
- scopedCapWithoutAccelerator: percentBack, insurance-cap used 15,000, Rs 30,000 insurance gives 5000; capsHit ["insurance-cap"]; capUsed 20000
- scopedCapIgnoresOtherCategories: insurance-cap used 20,000, Rs 30,000 shopping gives 30000; capsHit empty
Run ./gradlew :engine:test --tests '*CapTest': show FAIL, implement, 12 PASS. Then ./gradlew :engine:test: all pass.

Note on demo-cashback: earn uses floor_on_cycle_total, so with an empty cycle, Rs 2,000 gives base 20 and online 5x gives bonus 80 (total 100) before caps.

Hard rules: units never negative, BigDecimal for money, long for units, no Spring, no clock. Do not change any expected number; if one looks wrong, stop and explain your arithmetic.

Decisions: append to docs/decisions/F1-rewards-engine.md (cap state updates, ordering, the above-limit case, unit conversion), decision-log entry format.

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: feat(engine): apply linked, scoped and global caps
```

---

## Task 9: Milestones, explanations and state

```text
You are working in the PointProof repo. The rewards engine in core-api/engine handles conditions, base earn, accelerators, exclusions and caps, with tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, "Task 9" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md, and the "Rewards engine" section of docs/design/solution-design.md. Work on Task 9 only.

Milestone rules (after caps):
- If an exclusion with MILESTONES in excludesFrom matches, no milestone counter changes; if that exclusion did not also exclude earn, add its key to appliedRuleKeys and a step with delta 0.
- Otherwise every purchase counts, including purchases excluded from earn only and purchases below the minimum transaction amount.
- For each milestone in list order: a CARD_SETUP_WINDOW milestone is skipped unless state.cardOpenedOn is set and cardOpenedOn <= date < cardOpenedOn + windowDays. before = milestoneSpent(key); newState milestoneSpend[key] = before + amount; reached when before < threshold <= before + amount.
- A reached milestone goes into milestonesReached with a step for its key. Bonus adds toUnits(amount) to earned (never capped) as the step's delta; Voucher and Benefit have delta 0 and their description.
- newState is always a new object; the input state is never modified.

Tests first, in MilestoneAndStateTest.
Gold:
- crossingMilestonePaysOnce: annual-5l spent 499,000, Rs 1,500 shopping gives 10,040; step annual-5l delta 10,000
- afterMilestoneNoBonus: spent 500,500 gives 40
- exactlyReachingThresholdPays: spent 498,500 gives 10,040
- excludedSpendDoesNotCountTowardsMilestone: spent 499,000, Rs 2,000 fuel gives 0; milestoneSpent("annual-5l") stays 499000
- emiEarnsButSkipsMilestones: spent 499,000, Rs 15,000 emi gives 400; no milestonesReached; counter stays 499000; appliedRuleKeys has base and emi-no-milestones
- voucherMilestoneAddsNoPoints: quarter-1-5l spent 149,000, Rs 1,500 shopping gives 40; milestonesReached [quarter-1-5l, Voucher(1500, "Demo Travel voucher")]
- welcomeInsideWindow: cardOpenedOn 2027-01-01, welcome spent 49,000, Rs 1,500 shopping gives 40; welcome reached with a Benefit
- welcomeWindowEndIsExclusive: cardOpenedOn 2026-10-17 gives no welcome and counter stays 49000; cardOpenedOn 2026-10-18 gives welcome
- welcomeWithoutOpenDateIsSkipped: cardOpenedOn null; no welcome, counter unchanged
- explanationKeysExistInRuleSet: dining Rs 1,500, dining-cap used 2,400; every step key exists in the rule set and deltas sum to earned
- inputStateIsNotModified
Percent-back:
- voucherOnCashbackCard: quarter-1l spent 99,000, Rs 1,500 dining gives 15000; quarter-1l reached with Voucher(1000, "Demo Shop voucher")
- bonusMilestoneInRupees: annual-3l spent 299,000, Rs 2,000 groceries at demo-mart gives 52000
- belowMinimumStillCountsTowardsMilestones: Rs 99 dining gives 0; milestoneSpent("quarter-1l") == 99
- earnOnlyExclusionStillCountsTowardsMilestones: international(SHOPPING, "5000") gives 0; milestoneSpent("quarter-1l") == 5000
Run ./gradlew :engine:test --tests '*MilestoneAndStateTest': show FAIL, implement, 15 PASS. Then ./gradlew :engine:test: all pass.

Hard rules: BigDecimal for money, long for units, no Spring, no clock, immutable state. Do not change any expected number; if one looks wrong, stop and explain.

Decisions: append to docs/decisions/F1-rewards-engine.md (state immutability approach, milestone placement, window boundary), decision-log entry format.

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: feat(engine): add milestones with bonus, voucher and benefit rewards
```

---

## Task 10: Engine invariants (property tests) and wrap-up

```text
You are working in the PointProof repo. The rewards engine in core-api/engine is feature complete for F1 (conditions, base earn, accelerators, exclusions, caps, milestones), with unit tests passing.

Read first, and follow them: CLAUDE.md, .claude/skills/decision-log/SKILL.md, and "Task 10" in docs/superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md. Work on Task 10 only.

Goal: jqwik property tests prove the engine's invariants over random inputs.

Write core-api/engine/src/test/java/com/pointproof/engine/EngineInvariantsTest.java with generators for:
- card: gold(), cashback() or percentBack()
- any Category; merchant demo-merchant, demo-mart or demo-style; any Channel; international or not
- amount between Rs 0.01 and Rs 10,00,000 with two decimal places (BigDecimal, not double)
- state: cap usage between 0 and 2x each cap's limit in units, milestone spend between 0 and Rs 10,00,000, random cycleEligibleSpend, cardOpenedOn null or a date between 2026-07-01 and 2027-01-15
Properties:
- earnedIsNeverNegative
- earnExcludedPurchasesEarnOnlyMilestoneBonuses: when an EARN exclusion matches, earned equals the sum of Bonus units in milestonesReached
- capCountersNeverGrowPastLimit: if capUsed was <= the limit before, it is <= after; if above, unchanged
- explanationDeltasSumToEarned
- milestoneExcludedPurchasesNeverMoveMilestoneCounters

Run ./gradlew :engine:test --tests '*EngineInvariantsTest'. If a property fails, jqwik prints a shrunk counter-example: fix the ENGINE, never weaken the property, and add that example as a plain unit test in the matching test class. Explain each fix to me.

Then:
1. Run everything: cd core-api && ./gradlew test, and cd ai-service && uv run pytest -q. All must pass. Show me.
2. Update docs/plan/roadmap.md: mark F0 and F1 Done and F2 Next. Update the Commands block in CLAUDE.md if any command changed.
3. Draft the PR description for the whole branch: summary, how to run, the full "## Design decisions" list from docs/decisions/F0-foundations.md and F1-rewards-engine.md (one line each, D<n> title: chosen), and "Open assumptions" at the top. Do not push or open the PR yourself unless I say so.

Decisions: append to docs/decisions/F1-rewards-engine.md, decision-log entry format.

Challenges: append any problem you hit (something broke, a confusing failure, data that did not fit, conflicting sources) to docs/challenges/F1-rewards-engine.md, in the format from docs/challenges/README.md, continuing the numbering. If there were none, say "No challenges" in the report. Never invent one.

When done: stop. Report, "Open assumptions" first, then challenges, decision list last. Suggested commit: test(engine): add property tests for engine invariants
```
