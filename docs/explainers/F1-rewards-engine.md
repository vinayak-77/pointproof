# F1 Rewards engine: how it works

**Covers:** Tasks 5 to 10 of the [F0 and F1 plan](../superpowers/plans/2026-12-11-f0-f1-foundations-and-engine.md).
**Code:** `schema/` and `core-api/engine/`. **Decisions:** [F1 decision log](../decisions/F1-rewards-engine.md) (D1 to D46). **Problems hit:** [F1 challenges](../challenges/F1-rewards-engine.md).
**F0 (Tasks 1 to 4)** is explained in the Claude Doc "PointProof: Docker and FastAPI setup explained".

The six tasks are grouped into four bundles, in the order data flows through them:

| Bundle | Tasks | Question it answers |
| --- | --- | --- |
| [1. The rulebook](#bundle-1-the-rulebook-schema-and-fixtures) | 5 | How do we write down any card's reward rules? |
| [2. From JSON to Java](#bundle-2-from-json-to-java-model-and-parser) | 6 | How does a rule file become safe Java objects? |
| [3. The calculation pipeline](#bundle-3-the-calculation-pipeline) | 6, 7, 8, 9 | Given a purchase, how many points or rupees, and why? |
| [4. Proving it](#bundle-4-proving-it-tests-and-invariants) | 5 to 10 | How do we know every number is right? |

---

## The big picture

PointProof's one rule: **the LLM never produces a reward number.** Every point or rupee a user sees comes from `RewardsEngine.evaluate`, a pure Java function with no database, no clock and no network. Later features (chat, best card, statements, advisor) all call this one function.

```mermaid
flowchart LR
    A[Bank T&C pages] -->|F2: LLM extracts, person reviews| B[Rule set JSON]
    B -->|validated against| S[schema/reward-rules.schema.json]
    B --> P[RuleSetParser]
    P --> R[RuleSet - Java records]
    U[Purchase: category, merchant, amount, date, channel, international] --> E
    ST[PeriodState: cap counters, milestone spend, cycle spend, card open date] --> E
    R --> E[RewardsEngine.evaluate]
    E --> O[RewardResult: earned, value, explanation, new state]
    O -->|newState feeds the next purchase| ST
```

Three inputs go in, one result comes out. The result includes a **new** state, which the caller passes in with the next purchase, so caps and milestones carry over correctly when replaying a month of spends.

---

## Bundle 1: The rulebook (schema and fixtures)

**Task 5.** Files: `schema/reward-rules.schema.json`, `schema/examples/*.json`, `RewardRulesSchemaTest.java`, `Fixtures.java`.

### Why a schema at all

Two services read the same rules: Python (`ai-service`) writes them from bank documents in F2, and Java (`core-api`) calculates with them. A JSON Schema is the contract both sides validate against, so a rule file that Python accepts is exactly one that Java accepts.

### Why it is generic

Checking a first draft against HDFC Regalia Gold and HSBC Live+ found 8 kinds of rule it could not express ([check](../superpowers/specs/2026-12-13-schema-real-card-check.md), challenge C1). Instead of adding fields per card, the schema is built on one observation: **a bank can only write rules about what a transaction tells it** (amount, merchant, category, date, channel, domestic or international) and totals over time, and can only pay points, cashback, vouchers or benefits. So every card is composed from four blocks (D1):

| Block | JSON | Example |
| --- | --- | --- |
| Condition | `when` | `{"categories": ["dining"], "not": {"merchants": ["demo-mart"]}}` |
| Earn | `earn`, `accelerators` | 4 points per ₹150; 5x on dining; 10% on groceries |
| Cap | `caps` | 2,500 bonus points per statement cycle |
| Milestone | `milestones` | ₹1,500 voucher on ₹1.5 lakh in a quarter |

Plus `exclusions` (which reuse `when`), `redemption`, `fees`, `points_validity_months`, and `not_modelled` for clauses the blocks cannot express (never calculated).

### How the schema file is built

- **JSON Schema 2020-12**, and `additionalProperties: false` on every object (D9). A misspelt or invented field from the LLM is rejected, never silently ignored.
- **Conditions** (D2, D13): each field is defined once in `$defs` (`condition_categories`, `condition_merchants`, …). `condition_leaf` has the five fields; `condition` has the same five plus `any` (list of leaves) and `not` (one leaf). Because a leaf has no `any` or `not` and is closed, nesting deeper than one level is rejected automatically.
- **Variants** (D15): base earn, accelerator earn and milestone reward each use `oneOf` over closed objects with a `type` const, for example `{"type": "multiplier", "factor": 5}` or `{"type": "percent", "percent": 10}`.
- **Conditional rules** (D14): `if reward_unit = points then redemption is required`; `if period = card_setup_window then window_days is required, else it is forbidden`.
- **What the schema cannot check** (D17): cross-references, such as "this cap key exists". JSON Schema validates values one at a time, so these checks live in the parser (Bundle 2).

### The three fictional cards

Real card terms never go into tests (CLAUDE.md). Each fixture exercises different blocks:

| Card | Unit | What it exercises |
| --- | --- | --- |
| `demo-bank-gold` | points | 4 per ₹150 floored per purchase; category accelerator (dining 5x) and merchant accelerator (10x at `demo-style`, `demo-mart`) with linked caps; EMI excluded from milestones only; bonus, voucher and welcome-window milestones |
| `demo-cashback` | points | 1 per ₹100 floored on the **cycle total**; a `total` cap and a **global** cap |
| `demo-percent-back` | cashback (₹) | 1% base with a ₹100 minimum; 10% accelerator with a merchant carve-out (`not`); a rupee cap; a category-scoped cap with no accelerator; international excluded from earn only; a `not_modelled` entry |

---

## Bundle 2: From JSON to Java (model and parser)

**Task 6.** Files: the records in `core-api/engine/src/main/java/com/pointproof/engine/`, `RuleSetParser.java`, `InvalidRuleSetException.java`.

### The model

Everything is an immutable Java **record** (fields fixed at construction; lists and maps copied with `List.copyOf` / `Map.copyOf`).

| Concept | Java type |
| --- | --- |
| A card's rules | `RuleSet(schemaVersion, card, version, rewardUnit, earn, accelerators, caps, exclusions, milestones, redemption, fees, pointsValidityMonths, notModelled)` |
| Base rate | `Earn(key, EarnRate rate, Rounding rounding, BigDecimal minTxnAmount)` |
| Rates | `sealed interface EarnRate permits PointsPerAmount, Percent`; `sealed interface Boost permits Multiplier, Percent` |
| Bonus rate | `Accelerator(key, Condition when, Boost boost, String capKey)` |
| Limit | `Cap(key, BigDecimal limit, Period period, CapScope appliesTo, Condition when)` |
| Exclusion | `Exclusion(key, Condition when, Set<ExclusionScope> excludesFrom)` (empty means both) |
| Milestone | `Milestone(key, spendThreshold, period, windowDays, MilestoneReward reward)`; `sealed MilestoneReward permits Bonus, Voucher, Benefit` |
| Input | `Purchase(category, merchantNorm, amount, date, channel, international)` |
| Counters | `PeriodState(capUsed, milestoneSpend, cycleEligibleSpend, cardOpenedOn)` |
| Output | `RewardResult(earned, unit, valueByRedemption, appliedRuleKeys, capsHit, milestonesReached, explanation, newState)` |

**Why sealed interfaces:** `Percent` implements both `EarnRate` and `Boost`. With `sealed`, a `switch` over a rate must handle every case or it does not compile, so adding a new rate type later forces every calculation to deal with it.

```java
// RewardsEngine.unitsFor: the compiler checks both cases are handled
return switch (rate) {
    case PointsPerAmount p -> Math.multiplyExact(
            spend.divideToIntegralValue(p.perAmount()).longValueExact(), (long) p.points());
    case Percent p -> spend.multiply(p.percent()).setScale(0, RoundingMode.FLOOR).longValueExact();
};
```

### Units (D4, D26)

The engine counts **whole units**: points on a points card, **paise** on a cashback card. `RuleSet.toUnits` converts limits and bonuses written in the card's unit (₹1,000 → 100,000 paise, floored so a limit is never rounded up). One integer unit lets caps, explanations and property tests share the same maths for both kinds of card.

### The parser: three gates

```mermaid
flowchart TD
    J[JSON string] --> G1{1. Valid JSON?}
    G1 -- no --> X[InvalidRuleSetException with every error]
    G1 -- yes --> G2{2. Matches the schema? networknt}
    G2 -- no --> X
    G2 -- yes --> M[Jackson maps the tree to RuleSet]
    M --> G3{3. Cross-field checks}
    G3 -- no --> X
    G3 -- yes --> R[RuleSet]
```

1. **JSON syntax** (Jackson `readTree`).
2. **Schema** (networknt json-schema-validator). The schema file is copied into the engine jar from `schema/` at build time (`processResources` in `engine/build.gradle.kts`, D25), so there is one source of truth and no copy to drift.
3. **Cross-field checks** (D23) on the mapped model: unique keys; every accelerator `cap` exists and has no `when`; percent rates only on cashback cards, `points_per_amount` only on points cards; whole numbers for points limits and bonuses. Each error names the offending key, and **all** errors are reported at once, which the F2 review screen needs.

**Mapping choices** (D19 to D21): snake_case naming; case-insensitive enums (`"dining"` → `Category.DINING`); decimals read as `BigDecimal` (never `double`); unknown properties fail. Nested variants (`accelerator.earn`, `milestone.reward`) use Jackson's `@JsonTypeInfo(property = "type")`. Base `earn` is flat in JSON (`type`, `points` and `rounding` side by side), so `Earn.fromJson` is a `@JsonCreator` that builds the right `EarnRate` from `type`.

---

## Bundle 3: The calculation pipeline

**Tasks 6 to 9.** File: `RewardsEngine.java` (one public method, `evaluate`) and `Condition.java`.

### The order, and why it is fixed

```mermaid
flowchart TD
    S([evaluate rules, purchase, state]) --> V{amount > 0?}
    V -- no --> IAE[IllegalArgumentException]
    V -- yes --> X1{Earn exclusion matches?}
    X1 -- yes --> Z[earned = 0, step names the exclusion]
    X1 -- no --> MIN{Below min_txn_amount?}
    MIN -- yes --> Z2[earned = 0, step says below minimum]
    MIN -- no --> B[Base earn]
    B --> A[Choose accelerator: largest bonus]
    A --> C[Caps: linked, then scoped and global]
    C --> M
    Z --> M
    Z2 --> M
    M{Milestone exclusion matches?} -- yes --> OUT
    M -- no --> MS[Add spend to each milestone; pay any crossed]
    MS --> OUT([RewardResult + new PeriodState])
```

A fixed order makes the explanation read like a receipt, and makes results reproducible: the same inputs always give the same steps.

### Step by step, with the code

**1. Exclusions** (Task 7). `firstExclusion(rules, purchase, EARN)` returns the first exclusion, in list order, whose scope includes earn and whose `when` matches. If found, nothing is earned and cap counters and cycle spend do not move.

**2. Conditions** (Task 7, D29, D30). `Condition.matches` is one boolean expression:

```java
return isIn(purchase.category(), categories)
        && isIn(purchase.merchantNorm(), merchants)
        && isIn(purchase.channel(), channels)
        && (international == null || international == purchase.international())
        && (minAmount == null || purchase.amount().compareTo(minAmount) >= 0)
        && (any.isEmpty() || any.stream().anyMatch(leaf -> leaf.matches(purchase)))
        && (not == null || !not.matches(purchase));
```

An empty field means "no constraint". A purchase with an unknown merchant (null) never matches a merchant list, so an uncategorised merchant never wrongly gets a bonus.

**3. Minimum transaction** (D11). Below `min_txn_amount`, nothing at all is earned (no base, no accelerator, no cap counted), but the spend still counts towards milestones.

**4. Base earn** (Task 6, D22). `baseUnits` handles both rounding modes:

- `floor_per_txn`: floor each purchase on its own. ₹1,499.99 at 4 per ₹150 → floor(9.99) × 4 = **36**.
- `floor_on_cycle_total`: units on (cycle + amount) minus units on cycle. With ₹150 already spent at 1 per ₹100, ₹99 → floor(2.49) − floor(1.5) = **1**. This is how cards that round on the statement total behave.

Floors use exact BigDecimal operations (`divideToIntegralValue`, `setScale(0, FLOOR)`), so no division scale is ever guessed.

**5. Accelerators** (Task 7, D3, D31). For each accelerator whose `when` matches, compute its bonus and keep the largest (ties: first in list):

- Multiplier: `bonus = floor(base × (factor − 1))`. 5x on a 40-point base gives a bonus of 160.
- Percent: `bonus = floor(amount × percent) − base`. 10% of ₹2,000 = 20,000 paise; minus the 1% base of 2,000 gives a bonus of 18,000.

**6. Caps** (Task 8, D34 to D38). `capsInOrder` builds the list: first the chosen accelerator's linked cap, then every cap that no accelerator links, if its `when` matches (no `when` = global). Each cap clips what the previous one let through:

```java
long headroom = Math.max(0, limit - used);        // never negative, even if used > limit
switch (cap.appliesTo()) {
    case BONUS_ONLY -> clip the bonus to headroom; the base rate continues after the cap is full
    case TOTAL      -> clip base + bonus to headroom, removing bonus before base
}
```

The counter grows by what the cap let through, never shrinks, and stays put if it was already over its limit. A cap that removed units goes in `capsHit` with a negative explanation step.

**7. Milestones** (Task 9, D39 to D43). Unless a milestone exclusion matches, the amount is added to each milestone's counter. A milestone pays when `before < threshold ≤ before + amount`, so exactly once. A `card_setup_window` milestone counts only from the card open date (inclusive) to open date + `window_days` (exclusive), and never when the open date is unknown. A `Bonus` adds units (never capped); a `Voucher` or `Benefit` is reported in `milestonesReached` with a zero delta.

**8. Value and result.** Points cards: rupee value per redemption option (`earned × value_per_point`, 2 decimals). Cashback cards: one entry, `cashback = earned / 100`. The input `state` is never modified; a new `PeriodState` is built from local copies (D40).

### Worked example 1: Demo Bank Gold, ₹1,500 dining, with 2,400 of the 2,500 dining cap used

| Step | Rule | Delta | Running total |
| --- | --- | --- | --- |
| Base | `base`: 4 per ₹150, floor(1500 / 150) × 4 | +40 | 40 |
| Accelerator | `dining-5x`: 40 × (5 − 1) | +160 | 200 |
| Cap | `dining-cap`: bonus only, headroom 2,500 − 2,400 = 100, so 60 removed | −60 | **140** |
| Milestones | `annual-5l` and `quarter-1-5l` counters +₹1,500; `welcome` skipped (no open date) | 0 | 140 |

Result: `earned = 140`, value `cash ₹28.00`, `flights ₹70.00`, `capsHit = [dining-cap]`, `newState.capUsed("dining-cap") = 2500`. The deltas add up to the result, which a property test checks for every input.

### Worked example 2: Demo Percent Back, ₹2,000 dining, ₹950 of the ₹1,000 everyday cap used

| Step | Rule | Delta (paise) | Running total |
| --- | --- | --- | --- |
| Base | `base`: 1% of ₹2,000 | +2,000 | 2,000 |
| Accelerator | `everyday-10pct`: 20,000 − 2,000 | +18,000 | 20,000 |
| Cap | `everyday-cap`: bonus only, headroom 100,000 − 95,000 = 5,000, so 13,000 removed | −13,000 | **7,000** |

Result: **₹70.00** cashback. Once the cap is full, the same purchase still earns the 1% base, ₹20.00, because the cap is `bonus_only`.

---

## Bundle 4: Proving it (tests and invariants)

**Tasks 5 to 10.** Folder: `core-api/engine/src/test/java/com/pointproof/engine/`.

### Test-driven, task by task

Every task wrote failing tests first, then the code. The expected numbers were worked out by hand in the plan and checked by an independent script before any code existed, and the prompts forbid changing them.

| Test class | Task | What it pins down |
| --- | --- | --- |
| `RewardRulesSchemaTest` | 5 | 3 valid fixtures; 8 kinds of broken file rejected (factor 0, missing key, unknown category or field, empty condition, nested `any`, window without days, points card without redemption) |
| `RuleSetParserTest` | 6 | Both rich fixtures parse to the right records; each cross-field check fails with the key named |
| `BaseEarnTest` | 6 | Floors (₹149 → 0, ₹299 → 4, ₹1,499.99 → 36), cycle rounding, percent paise, minimum transaction, amount ≤ 0 |
| `ConditionTest` | 7 | AND, `any`, `not`, inclusive `min_amount`, empty fields |
| `AcceleratorAndExclusionTest` | 7 | Category and merchant accelerators, largest bonus wins, merchant carve-out falls back to base, exclusions beat accelerators |
| `CapTest` | 8 | Below, partly, exactly at and above cap; total vs bonus-only; global and scoped caps; rupee caps |
| `MilestoneAndStateTest` | 9 | Crossing exactly once, vouchers and benefits, EMI skipped, window boundary, input state unchanged |
| `EngineInvariantsTest` | 10 | Properties over random inputs (below) |

**Test helpers** (`Fixtures.java`): `gold()`, `cashback()` and `percentBack()` parse the real fixture files; `parseModified(file, change)` edits a fixture's JSON tree and runs it through the parser, so a variant (for example an extra `dining-3x` accelerator) is still schema-checked (D33).

### Property tests (Task 10, jqwik)

Unit tests check examples someone thought of. Property tests check rules that must hold for **any** input. jqwik generates 1,000 random scenarios per property (D46): any of the three cards, any category, merchant, channel and amount from ₹0.01 to ₹10 lakh, and a state with cap counters from 0 to **twice** each limit, so counters that start over their limit are tested too.

| Property | Why it matters |
| --- | --- |
| `earnedIsNeverNegative` | Over-full caps must never produce negative points |
| `earnExcludedPurchasesEarnOnlyMilestoneBonuses` | An excluded spend earns nothing, except a milestone it legitimately crosses |
| `capCountersNeverGrowPastLimit` | Counters stay within the limit (and never fall) |
| `explanationDeltasSumToEarned` | The proof shown to users always adds up to the number shown |
| `milestoneExcludedPurchasesNeverMoveMilestoneCounters` | EMI and similar spends never push a milestone |

If a property fails, jqwik **shrinks** the input to the smallest failing case. That case is then added as a plain unit test, and the engine is fixed, never the property.

### How to run

```
docker compose -f infra/docker-compose.yml up -d     # needed by :app's Testcontainers test (see challenge C5)
cd core-api && ./gradlew :engine:test                # engine only, no Docker needed
cd core-api && ./gradlew test                        # everything
```

---

## Questions to be ready for

- **Why not let the LLM calculate rewards?** It can't be audited, it varies between runs, and it can't show a step-by-step proof. The LLM only extracts rules, and a person reviews them.
- **Why a generic schema instead of fields per card?** Two real cards broke the first design in 8 ways. A vocabulary built on what a transaction can tell a bank covers new cards as data, not code (C1, D1).
- **Why paise as `long` instead of `BigDecimal` everywhere?** Banks floor to whole units anyway. Integer units make caps, invariants and explanations exact and simple, while money inputs stay `BigDecimal` (D4).
- **How do you know caps never overpay?** The headroom is `max(0, limit − used)`, and a property test runs 1,000 random states, including counters already over the limit.
- **Why is the engine stateless?** Callers can replay a whole statement month by threading `newState` through, and the same code then serves best card, missed rewards and the advisor.
