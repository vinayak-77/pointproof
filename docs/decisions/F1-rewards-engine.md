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
