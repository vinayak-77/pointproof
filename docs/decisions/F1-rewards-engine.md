# F1 Rewards engine: decisions

D1 to D12 record the reward rule schema design (schema v2), agreed in the project thread on 2026-12-13 after checking two real cards ([check](../superpowers/specs/2026-12-13-schema-real-card-check.md)). Tasks 5 to 10 append their own entries from D13.

## Conventions followed

- JSON Schema 2020-12, snake_case keys, `additionalProperties: false`, a `key` on every rule object: as in the original Task 5 plan.
- BigDecimal rupees for money, whole numbers for points, floor for fractions: CLAUDE.md "Coding standards" and the plan's Global Constraints.
- Fictional cards and merchants only in fixtures: CLAUDE.md "Do not invent card rules from memory".

### D1. Compose every card from four generic building blocks

- **Area:** schema
- **Decided by:** Vinayak, 2026-12-13
- **Decision:** A rule set is built from conditions, earn (base and accelerators), caps and milestones. A new card is new data. A new kind of block is a planned `schema_version` change.
- **Why:** The first schema failed on 8 kinds of rule from just two real cards (merchant bonuses, percent cashback, category caps, quarters, vouchers and others). Adding a field per finding would repeat with every new card. Banks can only write rules about what a transaction tells them (amount, merchant, category, date, channel, domestic or international) and totals over time, and can only pay points, cashback, vouchers or benefits, so a fixed vocabulary over those facts covers them.
- **Alternatives considered:**
  1. Keep the card-shaped schema and add the 8 missing fields. Not chosen: each new card would bring new fields, engine branches and migrations of stored rule sets.
  2. A general expression language (JSON Logic or CEL) for rules. Not chosen: the engine could no longer explain a result step by step for the proof sheet, the LLM extracts a small fixed shape much more reliably than formulas, and an arbitrary expression cannot be sanity-checked before a reviewer sees it.
  3. Let the LLM work out the reward from the terms text. Not chosen: it breaks the rule that the LLM never produces a reward number.
- **Trade-off accepted:** a clause outside the vocabulary is not calculated until the vocabulary grows.
- **Revisit if:** several cards in the catalogue need the same `not_modelled` mechanic.
- **Assumptions to confirm:** none.

### D2. Conditions use transaction facts only, with one level of `any` and `not`

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** A condition has `categories`, `merchants`, `channels`, `international` and `min_amount`, ANDed, plus optional `any` (list of leaves) and `not` (one leaf). Leaves cannot nest.
- **Why:** It covers every clause in both cards, including Live+'s "excluding Amazon, Flipkart and Myntra" (`not`). The same block is reused by accelerators, caps and exclusions, so the LLM, the validator and the engine learn it once.
- **Alternatives considered:**
  1. Unlimited nesting of `all`, `any` and `not`. Not chosen: no clause seen needs it, and deep trees are where structured extraction makes silent mistakes.
  2. A flat list of fields with no `any` or `not`. Not chosen: merchant carve-outs would need one accelerator per remaining category-merchant combination, which reviewers cannot check against the quote.
- **Trade-off accepted:** a rare rule needing two levels must be split into two rules.
- **Revisit if:** extraction meets a real clause that needs nesting.
- **Assumptions to confirm:** none.

### D3. When accelerators overlap, the largest bonus wins

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** Of the accelerators whose condition matches, the engine applies only the one with the largest bonus (ties: first in list). No `stacking` field for now.
- **Why:** Neither card stacks bonuses, the original plan already used "highest factor wins", and one winner keeps the explanation short.
- **Alternatives considered:**
  1. A `stacking` field per accelerator (`replace_base` or `add_to_base`), as floated in the thread. Not chosen: no checked card needs it, and it adds a branch to every test. It can be added later as an optional field without breaking stored rule sets.
  2. Sum every matching accelerator. Not chosen: it would overpay on Regalia Gold, where a 5X merchant can also be in a capped category.
- **Trade-off accepted:** a future card that does stack bonuses needs the optional field.
- **Revisit if:** a catalogue card states that bonuses combine.
- **Assumptions to confirm:** none.

### D4. Cashback is a reward unit, and the engine counts paise as whole units

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** `reward_unit` is `points` or `cashback`. Cashback cards use `percent` earn and write limits and bonuses in rupees. The engine counts in `long` units (points, or paise), and converts rupee limits with `toUnits`.
- **Why:** Live+ pays "10%" capped at "INR1,200", which reads naturally only in rupees. Counting paise as whole numbers lets caps, explanations and property tests use the same integer maths for both kinds of card.
- **Alternatives considered:**
  1. Model cashback as points worth ₹0.01 each. Not chosen: reviewers would see a ₹1,200 cap written as 120,000 points, and the proof sheet would need to hide that.
  2. Keep cashback as BigDecimal rupees through the engine. Not chosen: it needs a second set of cap and explanation maths, and banks still floor to whole paise.
- **Trade-off accepted:** the result's `earned` must be read with its `unit`.
- **Revisit if:** a card pays fractional points.
- **Assumptions to confirm:** none.

### D5. Caps are linked to an accelerator, scoped by their own condition, or global

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** A cap named by an accelerator applies only when that accelerator is chosen and must not have its own `when`. Any other cap applies to spend its `when` matches, or to all earning spend if it has none.
- **Why:** Regalia Gold has all three: the 5X cap (linked, bonus only), the grocery cap (a category with no bonus) and the 50,000 per cycle limit (global).
- **Alternatives considered:**
  1. Only condition-scoped caps, no linking. Not chosen: the 5X cap would repeat the accelerator's merchant list, and the two copies can drift apart when a rule set is corrected.
  2. Only linked and global caps (the original plan). Not chosen: it cannot express the grocery cap.
- **Trade-off accepted:** the parser has to check that linked caps have no condition.
- **Revisit if:** a card caps the same accelerator twice over different periods.
- **Assumptions to confirm:** none.

### D6. Exclusions say whether they remove spend from earn, milestones or both

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** `excludes_from: ["earn", "milestones"]`, absent meaning both.
- **Why:** "EMI transactions are not included in milestone spends" (EMI still earns), and Live+ stops earning on international spends without saying they leave milestones.
- **Alternatives considered:**
  1. An `ignore` condition on each milestone. Not chosen: the EMI rule applies to all milestones, so it would be copied onto each one.
  2. A separate `milestone_exclusions` list. Not chosen: two lists with the same shape, and reviewers would have to check both.
- **Trade-off accepted:** an exclusion for one milestone only is not expressible.
- **Revisit if:** a card excludes spend from one milestone but not another.
- **Assumptions to confirm:** none.

### D7. Milestone rewards are a bonus, a voucher or a benefit

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** `reward` is `{type: bonus, amount}`, `{type: voucher, value, description}` or `{type: benefit, description}`. Only a bonus changes `earned`; all reached milestones are listed in `milestonesReached`.
- **Why:** Regalia Gold's milestones pay flight vouchers, shopping vouchers and memberships. F11 (milestone tracker) and F12 (keep or cancel verdict) need to show them.
- **Alternatives considered:**
  1. Convert vouchers to an equivalent number of points. Not chosen: the engine would be inventing a valuation the bank never stated.
  2. A free-text reward only. Not chosen: F12 needs the voucher's rupee value to compare cards.
- **Trade-off accepted:** benefits have no rupee value in comparisons.
- **Revisit if:** F12 needs to value benefits.
- **Assumptions to confirm:** none.

### D8. Reset periods are labels; only the card setup window is checked by the engine

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** Periods are `statement_cycle`, `calendar_month`, `calendar_quarter` and `card_year` (the caller resets state at each boundary), plus `card_setup_window` with `window_days`, which the engine checks against `PeriodState.cardOpenedOn`. The window end is exclusive, and an unknown open date never pays.
- **Why:** The engine must not read the clock or know statement dates, so resets stay with callers. A setup window is the one period that depends on the purchase date, so callers cannot apply it by resetting.
- **Alternatives considered:**
  1. Engine computes all period boundaries from dates. Not chosen: it needs each user's statement date and card year start, which belong to F3 and F11.
  2. Callers filter setup-window spend before calling. Not chosen: every caller (best card, replays, advisor) would repeat the logic.
- **Trade-off accepted:** callers must pass the card open date for welcome milestones to work.
- **Revisit if:** another period depends on the purchase date.
- **Assumptions to confirm:** none.

### D9. Strict validation, a schema version and a `not_modelled` escape hatch

- **Area:** schema
- **Decided by:** Vinayak, 2026-12-13 (Claude's recommendation)
- **Decision:** `additionalProperties: false` everywhere, `schema_version: 2`, and `not_modelled: [{key, quote, reason}]` for clauses the blocks cannot express.
- **Why:** An invented or misspelt field from extraction is rejected, not silently ignored. Unsupported clauses are kept with their quote and shown as "not calculated", so a new card never breaks and nothing is guessed.
- **Alternatives considered:**
  1. Allow unknown fields for forward compatibility. Not chosen: an LLM typo such as `facter` would pass validation and the multiplier would be lost.
  2. Reject any card with an unsupported clause. Not chosen: most cards have at least one portal offer, so few cards could be published.
- **Trade-off accepted:** every schema change needs a version bump and a parser update.
- **Revisit if:** extraction often fails validation on harmless extra fields.
- **Assumptions to confirm:** none.

### D10. Add a third fictional fixture and extend Demo Bank Gold, keeping every earlier expected value

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** New `demo-percent-back` (cashback, percent rates, merchant carve-out, scoped cap, international exclusion, minimum transaction, voucher and bonus milestones, a `not_modelled` entry). `demo-bank-gold` gains a merchant accelerator, an EMI milestone exclusion, voucher and welcome milestones, a redemption limit and points validity. `demo-cashback` only changes shape.
- **Why:** Every block must be exercised by a test, and the hand-worked values in the plan (40, 200, 140, 10,040 and others) stay valid.
- **Alternatives considered:**
  1. Turn `demo-cashback` into the percent card. Not chosen: it would change the agreed cycle-rounding and cap test values.
  2. Use real cards as fixtures. Not chosen: CLAUDE.md forbids card rules from memory, and real terms change.
- **Trade-off accepted:** three fixtures to keep in step with the schema.
- **Revisit if:** fixtures become hard to read; split by block.
- **Assumptions to confirm:** none.

### D11. Below the minimum transaction amount, nothing is earned but milestones still count

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** `earn.min_txn_amount` stops base, accelerators and caps for smaller purchases. They still count towards milestones and are not added to the cycle total.
- **Why:** The Regalia Gold milestone T&C says "Minimum transaction value to be eligible for offer or reward points is Rs. 150"; milestones are defined on net retail spends, which small purchases are part of.
- **Alternatives considered:**
  1. Exclude small purchases from milestones too. Not chosen: no document says so.
  2. Apply the minimum to base earn only. Not chosen: accelerators would then pay on purchases the bank says earn no points.
- **Trade-off accepted:** a card that also leaves small spends out of milestones needs an exclusion with `min_amount`, which the schema can already express.
- **Revisit if:** F2 review finds a card wording that contradicts this.
- **Assumptions to confirm:** small purchases count towards milestones on Regalia Gold.

### D12. Widen the category list to the categories real terms name

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** Add `food_delivery`, `property_management`, `money_transfer`, `tolls`, `healthcare`, `charity`, `jewellery`, `gambling` and `business_services` to the original 17.
- **Why:** Live+ accelerates food delivery separately, and Regalia Gold excludes property management; card terms commonly name the rest in exclusions.
- **Alternatives considered:**
  1. Keep 17 categories and map the rest to `other`. Not chosen: an exclusion on `other` would remove unrelated spend.
  2. Use raw MCC codes. Not chosen: users and the chat agent think in categories; MCC can be added to conditions later as one new field.
- **Trade-off accepted:** the merchant categoriser (F2) has more labels to choose from.
- **Revisit if:** categorisation accuracy drops in the F2 evals.
- **Assumptions to confirm:** none.

### D13. Condition fields are defined once in `$defs` and referenced by both `condition` and `condition_leaf`

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** Each condition field has its own definition (`condition_categories`, `condition_merchants`, `condition_channels`, `condition_international`, `condition_min_amount`). `condition_leaf` lists the five fields; `condition` lists the same five plus `any: [condition_leaf]` and `not: condition_leaf`. Both are closed objects with `minProperties: 1`. One-level nesting follows from the leaf having no `any` or `not`.
- **Why:** Each field's rules (enum, `minItems`, `uniqueItems`, key pattern) live in one place, so a leaf and a top-level condition cannot drift apart. `additionalProperties: false` alone then rejects nested `any`, which the `nestedAnyIsRejected` test checks.
- **Alternatives considered:**
  1. `condition` as `allOf: [condition_leaf]` plus `any`/`not`, with `unevaluatedProperties: false`. Not chosen: `condition_leaf` is itself closed, so it would reject `any`. The leaf would need a third open "fields" definition, and Pydantic code generators in ai-service handle `unevaluatedProperties` poorly.
  2. Write the five field schemas inline in both objects. Not chosen: two copies of the category list and array rules, which can drift when a field changes.
  3. A single recursive `condition`, with a `maxDepth`-style check in the parser. Not chosen: JSON Schema has no depth keyword, so the schema alone would accept nesting that the engine rejects, and Python structured outputs would allow it.
- **Trade-off accepted:** a new condition field must be added to both `condition` and `condition_leaf` (one line each).
- **Revisit if:** the condition gains a third level (a `schema_version` change under D2).
- **Assumptions to confirm:** none.

### D14. Conditional requirements use `if`/`then`, and `window_days` is forbidden outside the setup window

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** At the top level, `if reward_unit = points then required: [redemption]`. On a milestone, `if period = card_setup_window then required: [window_days] else not required: [window_days]`. Both `if` blocks also list the tested field under `required`, so a document without it does not pass the `if` without being checked.
- **Why:** These requirements depend on a field's value, which only `if`/`then` expresses directly. The `else` branch is stricter than the plan table (`window_days?`): `window_days` on a `card_year` milestone means nothing, and per D9 a stray field from extraction should be rejected, not silently ignored.
- **Alternatives considered:**
  1. Two milestone shapes under `oneOf` (setup-window and reset-period). Not chosen: the key, threshold and reward would be written twice, and a mistake gives a generic `oneOf` error instead of "window_days is required".
  2. `dependentRequired`. Not chosen: it reacts to whether a field is present, not to its value, so it cannot say "required when period is card_setup_window".
  3. Leave `window_days` optional and check it in the parser only. Not chosen: ai-service validates extraction output against the schema before storing (CLAUDE.md), so the check would be missing on the Python side.
- **Trade-off accepted:** a reviewer who changes a milestone from `card_setup_window` to `card_year` must also delete `window_days`.
- **Revisit if:** another period needs a parameter (for example a rolling window of N days).
- **Assumptions to confirm:** forbidding `window_days` on reset-period milestones is acceptable (the plan only says it is required for `card_setup_window`).

### D15. Earn, accelerator earn and milestone reward variants are closed `oneOf` branches with a `type` const

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** Each variant is its own closed object (`additionalProperties: false`) whose `type` is a `const`, combined with `oneOf`: `earn_points_per_amount` and `earn_percent` for base earn, multiplier and percent for accelerator earn, and bonus, voucher and benefit for rewards.
- **Why:** It follows the plan's "`oneOf` on `type`". Each branch lists exactly its own fields, so `percent` on a `points_per_amount` earn or `factor` on a percent accelerator is rejected. Pydantic generators map it directly to a discriminated union.
- **Alternatives considered:**
  1. An `if`/`then` chain keyed on `type` over one open shape. Not chosen: closing each variant then needs `unevaluatedProperties`, which is harder for ai-service's code generation, although its error messages would be clearer.
  2. The OpenAPI `discriminator` keyword. Not chosen: it is not part of JSON Schema 2020-12, and networknt ignores it unless a non-default option is turned on.
- **Trade-off accepted:** an invalid earn reports one generic `oneOf` error at `/earn` instead of the exact field (checked: `earn.bonus` and a missing `earn.key` both report only `oneOf`). The parser and the review UI must give the precise message.
- **Revisit if:** extraction retries need precise validation messages to send back to the model.
- **Assumptions to confirm:** none.

### D16. `card` uses the same key pattern as rule keys

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** `card` refers to `$defs/key` (`^[a-z0-9][a-z0-9-]*$`), as do merchant keys and `cap` references.
- **Why:** `card` is the catalogue identifier used to look up `rule_set`. The plan only says "string", but an extracted display name such as "Demo Bank Gold" would otherwise pass and fail to match the catalogue.
- **Alternatives considered:**
  1. Any string. Not chosen: the mismatch above would only show up later, as a rule set no card points to.
  2. A separate, stricter card pattern (for example `issuer-product`). Not chosen: no naming rule for card keys has been agreed yet (it belongs to the catalogue in F2).
- **Trade-off accepted:** card keys cannot contain capitals or underscores.
- **Revisit if:** F2 defines a card key format.
- **Assumptions to confirm:** card keys are lower-case slugs, like the fixtures.

### D17. Cross-references between rules are checked by the parser, not the schema

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** These checks go to the parser in Task 6: a linked cap has no `when`; an accelerator's `cap` names an existing cap; keys are unique within a rule set. The `caps` description says so.
- **Why:** JSON Schema validates each value on its own and cannot compare one value with another elsewhere in the document.
- **Alternatives considered:**
  1. Restructure so that a linked cap is nested inside its accelerator. Not chosen: D5 keeps caps in one list with a `key` that `rule_source` cites, and nesting would give the rules two different places to live.
  2. A custom networknt keyword. Not chosen: the Python side would not know it, so the shared schema would mean different things in the two services.
- **Trade-off accepted:** a schema-valid document can still be rejected by the parser; ai-service must call core-api's validation before it treats extraction as done.
- **Revisit if:** ai-service needs these checks before calling core-api (then mirror them in Python).
- **Assumptions to confirm:** none.

### D18. Free-text fields have `minLength: 1`, and `international: false` means domestic only

- **Area:** schema
- **Decided by:** Claude (for review)
- **Decision:** The `description` of a voucher or benefit has `minLength: 1`, like `quote` and `reason`. The condition field `international` is documented as `true` matching international purchases only and `false` matching domestic purchases only.
- **Why:** An empty description would show a reward with no name in F11 and F12. For `international`, the plan gives only `boolean`, and `false` needs a meaning that is written down before the engine (Task 7) implements it.
- **Alternatives considered:**
  1. Plain strings. Not chosen: an empty string from extraction would pass validation.
  2. `false` meaning "no constraint". Not chosen: the field would then do nothing; leaving it out already means no constraint.
- **Trade-off accepted:** none significant.
- **Revisit if:** a card needs "domestic or international" spelt out (leave the field out instead).
- **Assumptions to confirm:** `international: false` matches domestic purchases only.

### D19. Map JSON straight onto the engine records, with type-based polymorphism where the JSON nests and a creator where it is flat

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** The engine records carry Jackson annotations. `Boost` and `MilestoneReward` use `@JsonTypeInfo(use = NAME, property = "type")` with `@JsonSubTypes`, so `Percent` is registered under `percent` for both `EarnRate` and `Boost`. `Earn` has a `@JsonCreator` factory that reads the flat JSON (`key`, `type`, `points`, `per_amount`, `percent`, `rounding`, `min_txn_amount`) and builds the `EarnRate`. `Accelerator.boost` is read from `earn` and `capKey` from `cap` through `@JsonProperty`.
- **Why:** In JSON the base rate's fields sit beside `key` and `rounding`, but the plan's `Earn(key, rate, rounding, minTxnAmount)` nests them. Jackson cannot combine `@JsonUnwrapped` with polymorphic types. One small creator keeps a single model and no copying layer.
- **Alternatives considered:**
  1. A separate set of DTO records that mirror the JSON, converted into the engine records. Not chosen: it doubles every record (about 15), and each new schema field would need edits in two places plus the converter, which is the drift D9 is meant to catch.
  2. A custom `JsonDeserializer` for `EarnRate` that reads its parent node. Not chosen: it is more code than the creator, and Jackson 3 changed the deserializer API, so it is the part most likely to break on upgrades.
  3. Change the schema to nest the rate (`earn: {key, rate: {type, ...}, rounding}`). Not chosen: the schema and fixtures were agreed and merged in Task 5, and a shape change now needs a `schema_version` bump for no user-facing gain.
- **Trade-off accepted:** the engine module depends on Jackson annotations, which it already needed for parsing.
- **Revisit if:** the engine is ever used without Jackson, or `Earn` gains more rate types (the switch grows).
- **Assumptions to confirm:** none.

### D20. Read lower snake case enum values with case-insensitive enum matching

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** The parser's mapper enables `MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS`, so `food_delivery` reads as `Category.FOOD_DELIVERY` and `card_setup_window` as `Period.CARD_SETUP_WINDOW`.
- **Why:** Every enum value in the schema is the Java constant in lower case, so no per-constant mapping is needed. Schema validation runs first and allows only the lower-case values, so the looser matching never accepts input the schema rejects.
- **Alternatives considered:**
  1. `@JsonProperty("food_delivery")` on each constant. Not chosen: 26 categories plus the other enums mean about 50 strings that must stay in step with the schema by hand.
  2. A `@JsonCreator`/`@JsonValue` pair per enum doing `toLowerCase`. Not chosen: the same code repeated in 8 enums, for what one mapper flag does.
- **Trade-off accepted:** the mapper alone, without the schema step, would also accept `DINING`; it is never used without the schema step.
- **Revisit if:** an enum value in the schema stops being its constant name in lower case.
- **Assumptions to confirm:** none.

### D21. The parser's mapper is strict and reads decimals as BigDecimal

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `USE_BIG_DECIMAL_FOR_FLOATS`, `FAIL_ON_UNKNOWN_PROPERTIES`, `FAIL_ON_NULL_FOR_PRIMITIVES` on; `ACCEPT_FLOAT_AS_INT` off; `currency` ignored explicitly on `RuleSet` (the schema fixes it to `INR`). The JSON is read once into a tree; the same tree is validated and then mapped.
- **Why:** `0.20` per point must stay exactly `0.20` (CLAUDE.md: never floats for money). A schema field that the model forgot fails loudly instead of being dropped. Validating and mapping the same tree means the checked document and the mapped one cannot differ.
- **Alternatives considered:**
  1. Jackson defaults. Not chosen: decimals in the tree would be `double` (so `2500.5` checks and `0.20` values go through binary floating point), and Jackson 3 ignores unknown properties by default.
  2. Let networknt parse the string and Jackson parse it again for mapping. Not chosen: two parses with possibly different number handling.
- **Trade-off accepted:** a new schema field fails parsing until the record gains it, which is intended (D9).
- **Revisit if:** never expected; this is the money rule.
- **Assumptions to confirm:** none.

### D22. Floors use exact BigDecimal operations, with no chosen division scale

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** Points blocks use `amount.divideToIntegralValue(perAmount)`; percent cashback uses `amount.multiply(percent).setScale(0, FLOOR)` (rupees × percent equals paise); points × blocks use `Math.multiplyExact`. Value per redemption is `earned × valuePerPoint` at scale 2, `HALF_UP`, as the plan says.
- **Why:** `divideToIntegralValue` gives the exact integer quotient, so no intermediate scale or rounding mode can push ₹1,499.99 / 150 from 9.99993 to 10. Multiplication is always exact in BigDecimal.
- **Alternatives considered:**
  1. `amount.divide(perAmount, 10, FLOOR)` then floor. Not chosen: the scale is arbitrary, and it is a second rounding step a reviewer has to reason about.
  2. `divide(perAmount, MathContext.DECIMAL128)`. Not chosen: it rounds `HALF_EVEN` at 34 digits before the floor, so the result is right only because the numbers are small.
  3. Convert to paise as `long` first and use integer division. Not chosen: `per_amount` and `percent` may have decimals (for example 1.5%), which integer maths cannot hold.
- **Trade-off accepted:** none significant.
- **Revisit if:** a card defines a rate that is not a finite decimal (none can be written in the schema).
- **Assumptions to confirm:** none.

### D23. Cross-field checks run in the parser, on the mapped model, after schema validation, and report every error

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `RuleSetParser.parse` validates against the schema; if that fails it throws the schema errors only. Otherwise it maps to `RuleSet` and runs four checks (unique keys, linked caps, rate type matches reward unit, whole points), collecting all failures before throwing.
- **Why:** The checks need a structurally valid document, so running them after the schema step avoids null checks everywhere. Typed records make them short. Reporting every error lets the F2 reviewer fix a rule set in one pass.
- **Alternatives considered:**
  1. Checks in `RuleSet`'s compact constructor. Not chosen: any test or later caller that builds a `RuleSet` in code (Tasks 7 to 10, replays) would have to satisfy all checks, and the errors could only be thrown one at a time.
  2. Checks on the `JsonNode` before mapping. Not chosen: they would walk untyped paths such as `get("accelerators").get(i).get("cap")`, which is longer and duplicates what the mapper already does.
  3. Run schema and cross-field checks together and report both lists. Not chosen: after a schema failure, cross-field checks report confusing knock-on errors on a broken document.
- **Trade-off accepted:** a `RuleSet` built in code skips the checks; only parsed rule sets are guaranteed valid.
- **Revisit if:** rule sets are built in code outside tests.
- **Assumptions to confirm:** none.

### D24. Invalid rule sets throw an unchecked `InvalidRuleSetException` with an error list; bad inputs to the engine throw `IllegalArgumentException`

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `InvalidRuleSetException extends RuntimeException` and exposes `errors()` as well as a joined message; each error names the offending key or JSON path. `evaluate` throws `IllegalArgumentException` for an amount ≤ 0, and `PeriodState` throws it for a negative `cycleEligibleSpend` (a null one becomes zero).
- **Why:** The plan asks for an unchecked exception. The list lets the review API (F2) return errors as structured data instead of splitting a message. Negative cycle spend would make the cycle-total floor give wrong deltas, so it is rejected where it enters.
- **Alternatives considered:**
  1. A checked exception. Not chosen: every caller (tests, Spring services) would have to catch or declare it, and Spring maps unchecked exceptions to HTTP errors more simply.
  2. Return a result type (`ParseResult` with errors or a `RuleSet`). Not chosen: Java has no built-in either type, and every happy-path caller would have to unwrap it.
- **Trade-off accepted:** callers must remember to catch it where a bad rule set is expected (the review endpoint).
- **Revisit if:** the review API needs error codes rather than messages.
- **Assumptions to confirm:** none.

### D25. The engine jar contains the schema, copied from `schema/` at build time

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `engine/build.gradle.kts` copies `../schema/reward-rules.schema.json` into the engine's resources at `com/pointproof/engine/` in `processResources`. `RuleSetParser` loads it from the classpath once per instance.
- **Why:** `schema/` stays the single source of truth (CLAUDE.md), with no committed copy, and the app (Task 11+) gets the schema inside the jar with no file paths to configure.
- **Alternatives considered:**
  1. Pass the schema path into the parser (system property or Spring config). Not chosen: every runtime (tests, app, Docker image) would need the path set, and a wrong path only fails at startup.
  2. A committed copy in `engine/src/main/resources`. Not chosen: two copies that can drift, which is what the single schema folder exists to prevent.
  3. Add the whole `schema/` folder as a resource directory. Not chosen: it would ship the example cards inside the production jar.
- **Trade-off accepted:** a Docker build of core-api must include `schema/` in its build context.
- **Revisit if:** the schema is published as its own artifact for both services.
- **Assumptions to confirm:** none.

### D26. `toUnits` floors cashback to whole paise and requires whole points

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** On a points card `toUnits` uses `longValueExact()` (the parser has already checked whole numbers). On a cashback card it moves the decimal point two places and floors, so a ₹1,000.505 limit becomes 100,050 paise.
- **Why:** The parser only checks whole numbers on points cards, so a cashback limit could in theory have fractional paise. Flooring means the engine never pays more than the bank's written limit or bonus.
- **Alternatives considered:**
  1. `HALF_UP` to the nearest paisa. Not chosen: it can round a limit up and overpay by a paisa, which breaks the "never exceeds a cap" invariant in Task 10.
  2. Throw on fractional paise, or add a parser check. Not chosen: the plan's check list does not include it, and no real terms write limits below a paisa; flooring is safe without adding a rule.
- **Trade-off accepted:** a limit with a fractional paisa is silently floored.
- **Revisit if:** extraction ever produces sub-paisa amounts (that would point to an extraction bug).
- **Assumptions to confirm:** flooring is acceptable instead of rejecting such a rule set.

### D27. `Condition.matches` is left to Task 7

- **Area:** scope
- **Decided by:** Claude (for review)
- **Decision:** Task 6 creates the `Condition` record and its parsing, but not `matches(Purchase)`, although the plan's interface list shows it.
- **Why:** Task 7 owns condition matching and its tests (`ConditionTest`). Writing it now would be untested code in this commit, against test-first.
- **Alternatives considered:**
  1. Implement `matches` now. Not chosen: no Task 6 test exercises it, so a bug could sit unnoticed until Task 7.
  2. A stub that throws `UnsupportedOperationException`. Not chosen: a public method that always throws is a trap for anyone reading the API.
- **Trade-off accepted:** the record does not yet match the plan's full interface.
- **Revisit if:** none; Task 7 adds it.
- **Assumptions to confirm:** none.

### D28. Base earn: `appliedRuleKeys` and the explanation text

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** The earn key goes into `appliedRuleKeys` when the purchase meets the minimum (even if it earns 0, as ₹149 on Demo Bank Gold does), and not when it is below the minimum. The explanation text is plain English with rupees written as `₹1500` (no digit grouping), for example "Base rate 4 points per ₹150 on ₹1500, floored per transaction: 40 points" and "Below the minimum transaction of ₹100, so no base earn".
- **Why:** The rule applied in the first case (the purchase was too small for a block); in the second it did not apply. The engine's text is for logs and tests; the number a user sees comes from `delta`, and presentation (grouping, Hindi after launch) belongs to the web app.
- **Alternatives considered:**
  1. Add the key only when units > 0. Not chosen: the proof sheet could not then cite the base rule for "₹149 earns 0".
  2. Indian digit grouping (`₹1,500`) in the engine. Not chosen: locale formatting is presentation, and the engine would need a locale it has no reason to know.
  3. Structured codes (`BELOW_MINIMUM` with parameters) instead of text. Not chosen: the plan's `ExplanationStep` has a description string; codes can be added later without removing it.
- **Trade-off accepted:** explanation text is not user-ready copy.
- **Revisit if:** F4 (chat) or the proof sheet needs localised steps.
- **Assumptions to confirm:** the earn key counts as applied for a purchase that meets the minimum but earns 0.

### D29. Condition matching lives on the `Condition` record

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `Condition.matches(Purchase)` is an instance method: each field is checked only when present (empty sets and nulls match everything), `any` needs one leaf, and `not` must not match. Leaves are `Condition`s too, so `any` and `not` reuse the same method; the schema stops nesting deeper than one level (D2, D13).
- **Why:** The plan's interface puts `matches` on `Condition`. Accelerators, caps (Task 8) and exclusions all call the same method, so the AND/`any`/`not` rules exist in one place, and `ConditionTest` can test it with hand-built conditions without a rule set.
- **Alternatives considered:**
  1. A separate `ConditionMatcher` class. Not chosen: a class with one static method and no state, which splits the data from its only behaviour and adds a file for reviewers to find.
  2. Private matching inside `RewardsEngine`. Not chosen: `ConditionTest` could then only test matching through full evaluations, so a matching bug and an earn bug would look the same.
- **Trade-off accepted:** the record has behaviour, not only data.
- **Revisit if:** matching needs context the purchase does not carry (for example a merchant catalogue lookup), which would justify a separate matcher.
- **Assumptions to confirm:** none.

### D30. A null purchase field never matches a non-empty condition field

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** In `matches`, a purchase whose `category`, `merchantNorm` or `channel` is null fails any condition that lists values for that field, and passes when the condition leaves it empty.
- **Why:** The condition's sets are immutable (`Set.copyOf`), and `contains(null)` on them throws `NullPointerException`. A statement line whose merchant is not yet in the catalogue (F2) has no `merchantNorm`, so without the guard every purchase at an unknown merchant would crash evaluation on any card with a merchant accelerator.
- **Alternatives considered:**
  1. Make `Purchase` reject null fields. Not chosen: an unknown merchant is normal in F2 and must still earn the base rate; rejecting it would stop evaluation entirely.
  2. Map a null merchant to a placeholder such as `unknown`. Not chosen: it is a made-up key that a rule set could accidentally name.
- **Trade-off accepted:** an unknown merchant never gets a merchant accelerator, even if the bank would pay one; it shows as base rate until the merchant is categorised.
- **Revisit if:** F2 decides how unknown merchants are represented.
- **Assumptions to confirm:** a null `merchantNorm` means "unknown merchant" and should earn as if no merchant rule matched. There is no dedicated test yet, because the task fixes the test count at 16; Task 10's property tests can cover it.

### D31. The accelerator with the largest bonus in units wins; ties go to the first in list order

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** For each matching accelerator the engine computes its bonus in units (multiplier: `floor(base × (factor − 1))`; percent: `floor(amount × percent) − base`), ignores bonuses ≤ 0, and keeps the largest. A later accelerator replaces the current choice only with a strictly larger bonus, so on a tie the first in list order wins. Sums use `Math.addExact` and `Math.subtractExact`.
- **Why:** It follows D3 and the plan. Comparing the computed bonus, not the factor, makes a multiplier and a percent accelerator comparable on the same purchase, and list order is what the reviewer sees in the rule set.
- **Alternatives considered:**
  1. Compare by factor or percent. Not chosen: a 5x multiplier and a 10% rate cannot be compared without the purchase amount and base rate, and on a points card a percent accelerator is not even allowed.
  2. On a tie, pick the last or the one with the most cap headroom. Not chosen: headroom belongs to Task 8 and would make the choice depend on state. The tie case is rare and "first in list" can be checked by eye.
- **Trade-off accepted:** with caps in Task 8, the largest bonus before capping may lose to a smaller uncapped one after capping; the plan picks before caps, as D3 does.
- **Revisit if:** Task 8 shows cases where choosing before caps underpays a real card.
- **Assumptions to confirm:** none.

### D32. An earn-excluded purchase returns its zero value per redemption and the input state unchanged

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** When an exclusion removes a purchase from earn, the result has `earned` 0, `appliedRuleKeys` with just the exclusion key, one zero step with text "Excluded from earn by rule no-fuel, so nothing is earned", `valueByRedemption` listing every redemption at 0.00 (or `cashback` 0.00), and `newState` that is the same object as the input state. Exclusions that remove spend only from milestones are skipped here.
- **Why:** The plan requires no change to caps or cycle spend. Listing each redemption at 0.00 keeps the result's shape the same for every purchase, so the best-card comparison can read `valueByRedemption` without checking whether it is empty.
- **Alternatives considered:**
  1. An empty `valueByRedemption`. Not chosen: callers ranking cards by value would need a special case for missing keys.
  2. Copy the state into a new `PeriodState`. Not chosen: equal either way, and returning the input makes "nothing changed" obvious.
- **Trade-off accepted:** milestone counters are not updated here yet; Task 9 adds them, still counting earn-excluded spend that milestones allow.
- **Revisit if:** Task 9 needs a different path for excluded spend.
- **Assumptions to confirm:** none.

### D33. Tests vary a rule set by editing the fixture's JSON tree and running it through the parser

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `Fixtures.parseModified(fileName, Consumer<ObjectNode>)` reads a fixture into a Jackson tree, applies the change and calls `RuleSetParser.parse`. `highestFactorWins` and `exclusionBeatsAccelerator` use it, and `RuleSetParserTest` now uses it in place of its own copy.
- **Why:** The modified rule set still goes through schema validation and the cross-field checks, so a test cannot rely on a rule set the product would reject. The change is one line in the test, next to the assertion it affects.
- **Alternatives considered:**
  1. Build `RuleSet` records by hand. Not chosen: about 15 constructor arguments per test, and it skips the parser's checks (D23).
  2. More fixture files (for example `demo-bank-gold-with-3x.json`). Not chosen: D10 already notes the cost of keeping fixtures in step, and a file per test variant hides the change from the reader.
  3. String replacement on the JSON text. Not chosen: it breaks silently when whitespace or key order in the fixture changes.
- **Trade-off accepted:** tests depend on the fixture's array order (for example `exclusions[0]` is `no-fuel`).
- **Revisit if:** fixture order changes often; then select by key instead of index.
- **Assumptions to confirm:** none.

### D34. Caps apply one after another in a fixed order, each to what the previous ones let through

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** The cap list for a purchase is: the chosen accelerator's linked cap, then, in list order, every cap no accelerator links to whose `when` matches (or has no `when`). Caps linked to an accelerator that was not chosen are left out. Each cap clips the base and bonus as they stand after the caps before it.
- **Why:** It is the plan's order and D5's scope rule. Clipping one after another means each counter records only units that were actually paid, so a category cap and a global cap stay consistent: in `globalCapAppliesAfterCategoryCap`, `online-cap` lets 100 through and `monthly-cap` then clips it to 40.
- **Alternatives considered:**
  1. Apply every cap to the unclipped amounts and pay the smallest result. Not chosen: each counter would then add units that a different cap removed, so caps would fill faster than the bank's own counting.
  2. Apply caps in plain list order, linked caps included. Not chosen: the result would depend on where a reviewer happened to put the linked cap in the list, which the bank's terms never say.
- **Trade-off accepted:** with two `TOTAL` caps, the second sees the first's clipped total, so the order matters. It is fixed and documented, not configurable.
- **Revisit if:** a card's terms say a global cap is counted before category caps.
- **Assumptions to confirm:** none.

### D35. A cap counter adds the units it let through, never goes down, and is only written when it changes

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `headroom = max(0, limitUnits − used)`. A `BONUS_ONLY` cap counts the bonus it kept; a `TOTAL` cap counts the base plus bonus it kept. The counter becomes `used + counted` (with `Math.addExact`) and is written only when `counted > 0`. A counter already above its limit therefore stays exactly as it was, and no zero entries are added to `newState`.
- **Why:** Plan review focus 3: a counter above its limit (data entered late, or a limit lowered in a new rule version) must give 0 headroom and never negative points. Counting kept units, not attempted ones, means `used` is what the bank has paid against the cap.
- **Alternatives considered:**
  1. Count the units attempted before clipping. Not chosen: the counter could run past the limit on every purchase, and after a limit is raised in a new version it would hide headroom the user really has.
  2. Clamp `used` down to the limit when it is above it. Not chosen: it would silently change the caller's record of past spend, which may be the correct figure under the old limit.
  3. Always write the cap's key, even when 0 is counted. Not chosen: a purchase that a cap does not affect would change `newState`, which makes "nothing changed" harder to check in replays.
- **Trade-off accepted:** callers must reset each counter at its period boundary (D8); the engine never does.
- **Revisit if:** F3 replays show counters drifting from bank statements.
- **Assumptions to confirm:** none.

### D36. A `TOTAL` cap removes bonus before base; the explanation shows the full bonus, then a negative cap step

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `TOTAL` clips `base + bonus` to headroom, taking units from the bonus first and then from the base. The accelerator's step keeps its unclipped bonus, and each cap that removed units adds a step with `−removed`, so the steps always add up to `earned`.
- **Why:** The plan says to remove bonus first, which keeps the base rate's explanation meaningful. Showing the full bonus and then the cut lets the proof sheet say "5x would give 160, the dining cap removed 60", which is what a user disputing a statement needs.
- **Alternatives considered:**
  1. Show the accelerator step with its bonus after capping. Not chosen: the cap would vanish from the explanation, and the user could not see why 5x paid less than 5x.
  2. Remove base and bonus in proportion. Not chosen: no checked card describes it, and proportional splits need rounding rules of their own.
- **Trade-off accepted:** an accelerator step can show more than the purchase finally earns from it.
- **Revisit if:** the proof sheet design in F4 prefers net figures.
- **Assumptions to confirm:** none.

### D37. Cap limits stay in the card's reward unit and are converted on each evaluation

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `Cap.limit` keeps the value as written (points, or rupees on a cashback card). The engine calls `rules.toUnits(cap.limit())` when it applies the cap (₹1,000 becomes 100,000 paise). All headroom maths is then in `long` units.
- **Why:** The stored limit matches the bank's quote in `rule_source` and what a reviewer reads ("₹1,000 a month"), and D26 keeps the conversion and its rounding in one method.
- **Alternatives considered:**
  1. Convert once at parse time and store `limitUnits` on `Cap`. Not chosen: it changes the plan's `Cap` record, and the reviewer-facing value would then be paise.
  2. Do headroom maths in BigDecimal rupees. Not chosen: D4 chose whole units so that caps, explanations and property tests share integer maths.
- **Trade-off accepted:** a tiny repeated conversion per cap per purchase.
- **Revisit if:** profiling of replays (F11) shows it matters.
- **Assumptions to confirm:** none.

### D38. Caps appear in `capsHit` and the explanation only when they removed units, never in `appliedRuleKeys`

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A cap that only counted units (room left) changes `newState` but adds nothing to `capsHit`, `appliedRuleKeys` or the explanation. A cap that removed units is in `capsHit` and has a step: "Cap dining-cap limits the bonus to 2500 points per statement cycle (2400 points already used): removed 60 points".
- **Why:** The plan puts a cap in `capsHit` only if it removed units. `appliedRuleKeys` lists the rules that set the amount (exclusion, or base and accelerator), and Task 7's tests expect exactly `base, dining-5x` for an uncapped dining purchase.
- **Alternatives considered:**
  1. Add every cap checked to `appliedRuleKeys`. Not chosen: it would break Task 7's agreed expectations, and the list would mix rules that changed the result with rules that only counted.
  2. Add a zero step for every cap checked. Not chosen: explanations would grow with every global cap, and the proof sheet would show "cap: removed 0" on most purchases.
- **Trade-off accepted:** the result does not say how much headroom is left; the caller can work it out from `newState` and the rule set (the best-card ranking needs it for ties).
- **Revisit if:** best card (F4) needs headroom in the result itself.
- **Assumptions to confirm:** none.

### D39. Milestones run last, for every purchase, from a single exit point in `evaluate` (supersedes D32 in part)

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `evaluate` no longer returns early for an earn exclusion. Every purchase goes through one of three earn paths (excluded, below the minimum, or base + accelerator + caps), then through milestones, then out through one `return`. Supersedes D32 only where D32 says an excluded purchase returns the input state object itself: `newState` is now always a new `PeriodState`, equal to the input when nothing changed (Task 7's `excludedSpendLeavesStateUnchanged` checks equality, so it still holds).
- **Why:** Spend excluded from earn only (Demo Percent Back's international rule) and spend below the minimum must still count towards milestones (plan review focus 8), so milestones must run after every earn path. The plan also requires `newState` to always be a new object.
- **Alternatives considered:**
  1. Keep the early return and repeat the milestone code inside the exclusion branch. Not chosen: two copies of the milestone rules, which Task 10's invariants would have to cover twice.
  2. A separate public `countMilestones` method that callers run after `evaluate`. Not chosen: every caller (best card, replays, advisor) would have to remember to call both, and the design says `evaluate` is the one function.
- **Trade-off accepted:** `evaluate` is longer; the earn paths and milestones are still split into helper methods.
- **Revisit if:** `evaluate` grows another stage; then split it into named stage methods.
- **Assumptions to confirm:** none.

### D40. State stays immutable: work on local copies, return a new `PeriodState`

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `evaluate` copies `capUsed` and `milestoneSpend` into local `HashMap`s, updates only those, and builds the result's `PeriodState` from them. The record's constructor makes immutable copies (`Map.copyOf`), so neither the input state nor the returned one can be changed later.
- **Why:** Replays carry `newState` forward purchase by purchase, and the best-card search runs `evaluate` on several cards with the same input state. If any call could change its input, those results would depend on call order.
- **Alternatives considered:**
  1. `with...` methods on `PeriodState` that return a new state per change (`withCapUsed(key, n)`). Not chosen: one purchase can touch several caps and milestones, so this would create a chain of intermediate objects and widen the public API for no caller need.
  2. A public mutable builder for `PeriodState`. Not chosen: callers could keep the builder and change state after the engine returned it.
- **Trade-off accepted:** two map copies per purchase.
- **Revisit if:** replay profiling (F11) shows the copies matter.
- **Assumptions to confirm:** none.

### D41. The card setup window is `[open date, open date + window_days)`, and an unknown date means the milestone is skipped

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A `CARD_SETUP_WINDOW` milestone counts a purchase only when `cardOpenedOn ≤ date < cardOpenedOn.plusDays(windowDays)`. When `cardOpenedOn` or the purchase date is null, the milestone is skipped: its counter does not change and it cannot be reached. Purchases dated before the open date do not count.
- **Why:** D8 and plan review focus 9: the end is exclusive, and an unknown open date never pays. "First 90 days" read as 90 calendar days from opening gives a window ending on day 89 (open date = day 0), which `plusDays` with an exclusive end computes without off-by-one arithmetic.
- **Alternatives considered:**
  1. An inclusive end (day 90 still counts). Not chosen: the agreed design (D8) is exclusive, and an inclusive end pays one extra day in every reading of "first 90 days".
  2. Count spend into the window counter even when the open date is unknown, and decide later. Not chosen: the counter would hold spend that may fall outside the window once the date is known, and it could not be separated again.
- **Trade-off accepted:** a user who has not entered their open date never sees welcome milestones progress; F11 must ask for the date.
- **Revisit if:** a card's terms count the window in statement cycles rather than days.
- **Assumptions to confirm:** "within 90 days of card issuance" means open date + 0 to 89 days. Real terms may say "card set-up date" or "issuance", which the F2 reviewer should map to `cardOpenedOn`.

### D42. A milestone-only exclusion is listed once, whether or not another rule already listed it

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** The first exclusion (list order) whose scope includes `MILESTONES` and whose `when` matches stops all milestone counting. Its key, with a zero step "Not counted towards milestones by rule emi-no-milestones", is added when it is not already in `appliedRuleKeys`.
- **Why:** For both fixtures this is the plan's rule ("add it if it did not also exclude earn"): an exclusion that removed earn was already listed by the earn path. Checking "already listed" also covers the case where an earlier earn-only exclusion removed earn and a different exclusion removes milestones; that second exclusion is then listed too, rather than silently missing from the proof sheet.
- **Alternatives considered:**
  1. The plan's literal test (scope contains `EARN` means skip). Not chosen: in the case above, the milestone exclusion that did the work would not appear anywhere in the result.
  2. List every matching exclusion. Not chosen: earn uses only the first match (Task 7), so listing others would explain rules that had no effect.
- **Trade-off accepted:** a key check over a short list.
- **Revisit if:** exclusions get their own `appliedRuleKeys` section.
- **Assumptions to confirm:** none.

### D43. Milestone rewards are added after caps and reported as steps, not as applied rules

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A reached milestone adds a `MilestoneReached` and an explanation step: "Milestone annual-5l reached at ₹500000 spend: bonus of 10000 points", or for a voucher "Demo Travel voucher worth ₹1500". A `Bonus` adds `toUnits(amount)` to `earned` after caps, and is neither clipped by caps nor counted in cap counters. Milestone keys are not added to `appliedRuleKeys`. Counters keep growing after a threshold is passed, and a threshold pays only on the purchase that crosses it.
- **Why:** The plan says bonuses are never capped. Caps in bank terms limit earn rates, and a milestone bonus is a separate reward. `milestonesReached` already lists milestones for F11, and D38 keeps `appliedRuleKeys` for the rules that set the earn amount.
- **Alternatives considered:**
  1. Let global caps clip milestone bonuses. Not chosen: it contradicts the plan, and Demo Bank Gold's 10,000 bonus would be lost on a card with a small global cap.
  2. Add reached milestone keys to `appliedRuleKeys`. Not chosen: the same fact would be in two lists, and a voucher would appear "applied" while adding nothing to `earned`.
- **Trade-off accepted:** a card whose terms do cap milestone bonuses needs a new schema field (a `schema_version` change under D1).
- **Revisit if:** real terms are found that cap milestone bonuses.
- **Assumptions to confirm:** none.

### D44. Property tests generate one scenario per card, so the state always uses that card's cap and milestone keys

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** A single `Scenario(rules, purchase, state)` arbitrary picks a card first, then uses `flatMap` to build a state from that card's caps (usage 0 to 2× each limit in units) and milestones (₹0 to ₹10,00,000 each), plus a random cycle spend and an open date from 2026-07-01 to 2027-01-15 (null a quarter of the time). Dates come from epoch-day longs; the purchase date is fixed at 2027-01-15, as in `Fixtures`.
- **Why:** A state generated without knowing the card would use keys the card does not have, so caps would always start empty and the "above the limit" and clipping paths would almost never run. A probe over 1,000 tries confirmed the branches are reached: 183 earn exclusions, 85 milestone exclusions, 87 clipped caps, 94 milestones reached (11 of them bonuses on earn-excluded purchases).
- **Alternatives considered:**
  1. Independent `@ForAll` parameters for card, purchase and state. Not chosen: the state cannot depend on the card, so most cases test nothing about caps.
  2. The `jqwik-time` module for dates. Not chosen: a new test dependency for one date range that two lines of `toEpochDay` cover.
  3. Random purchase dates as well. Not chosen: the task's generator list does not include them, and varying the open date over a range that straddles the 90-day window already covers both sides of its end.
- **Trade-off accepted:** the three fixture cards are the only rule sets tested; a random rule set generator would find more, but it is a project of its own.
- **Revisit if:** a new block (a `schema_version` change) adds engine paths the fixtures do not exercise.
- **Assumptions to confirm:** none.

### D45. Properties decide "excluded" from the rule set, not from the engine's output, and the cap property also checks that counters never fall

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `Scenario.excludedFrom(scope)` checks every exclusion's scope and `when` against the purchase itself. `capCountersNeverGrowPastLimit` asserts `before ≤ after ≤ limit` when a counter starts at or below its limit, and `after == before` when it starts above. The milestone property also asserts `milestonesReached` is empty.
- **Why:** Reading exclusion from the engine's `appliedRuleKeys` would make the property agree with whatever the engine did, including a bug that skipped the exclusion. The extra lower bound and the empty-milestones check cost one line each and catch a counter being reset or a bonus paid on excluded spend.
- **Alternatives considered:**
  1. Detect exclusion from `appliedRuleKeys`. Not chosen: circular, as above.
  2. Only the task's literal checks (`after ≤ limit`; counters unchanged). Not chosen: a counter wrongly reset to 0 would still pass.
- **Trade-off accepted:** the test repeats the matching rule "an exclusion applies when its scope and `when` match", which is short and is itself tested in `ConditionTest`.
- **Revisit if:** exclusions gain a priority or override rule.
- **Assumptions to confirm:** none.

### D46. Property tests run jqwik's defaults: 1,000 tries, random seed, failing seeds remembered locally

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** No `tries` or `seed` overrides. A failing seed is stored in `core-api/engine/.jqwik-database`, which `.gitignore` already excludes (F0 D23), so a failure is replayed first on the next local run.
- **Why:** 5,000 evaluations take about a second, so CI time is not an issue, and a different seed per run explores more inputs over time.
- **Alternatives considered:**
  1. A fixed seed. Not chosen: every run would test the same 1,000 cases, so CI would never find anything new.
  2. More tries (10,000). Not chosen: the branch probe shows each path is already hit dozens of times in 1,000; more tries mostly repeat them.
- **Trade-off accepted:** a CI failure can be random; jqwik prints the seed and the shrunk example, and the rule is to turn it into a unit test.
- **Revisit if:** CI shows a flaky property failure that cannot be reproduced from its seed.
- **Assumptions to confirm:** none.
