# F11 Milestone and fee waiver tracker: how it works

F11 shows, for each wallet card, how far the user is from every milestone and from the annual fee waiver, by when, what reaching it pays, and whether putting the rest of their usual spending on this card beats their next best card. A daily job nudges them when a target is within reach. Decisions: [`docs/decisions/F11-targets.md`](../decisions/F11-targets.md). Challenges: [`docs/challenges/F11-targets.md`](../challenges/F11-targets.md).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Shared simulator | F11-S1, S2 (used again by F12, F7, F9) | `plan/LoadedCard`, `plan/WalletRules`, `plan/Simulator`, `recommend/PeriodStates` (results per spend) |
| B. Progress | F11-S1 | `engine/RewardsEngine.countsTowardsMilestones`, `plan/TargetService`, `plan/TargetController` |
| C. Worth it? | F11-S2 | `plan/SpendMix`, `TargetService.worth` |
| D. Nudges | F11-S3 | `plan/TargetNudges`, `plan/TargetScheduler` |
| E. Wallet UI | F11-S1, S2 | `web/src/app/(app)/wallet/Targets.tsx`, `lib/targets.ts`, `page.tsx`, `WalletItem.tsx` |

## Big picture

```mermaid
flowchart LR
  W[GET /api/v1/me/targets] --> L[WalletRules.load<br/>wallet cards + published rules]
  L --> T[TargetService.forCard]
  S[(spend)] --> R[Simulator.stateAt<br/>replay recorded spends]
  R --> T
  T -->|milestone counters, waiver spend| P[Target: spent, remaining, percent, deadline]
  M[SpendMix: last 90 days] --> X[split remaining, counting categories only]
  X --> H[Simulator.afterRecorded on this card]
  X --> O[Simulator.afterRecorded on each other card]
  H --> V[Worth: here + fee saved - best other]
  O --> V
  P --> UI[Wallet: bars and sentence]
  V --> UI
  J[TargetScheduler 09:15 IST] --> N[TargetNudges.due] --> I[(notification)]
```

## A. Shared simulator

- `WalletRules.load(userId)` returns `LoadedCard`s (wallet card settings plus parsed published rules) and an `Unvalued` list for cards without usable rules.
- `LoadedCard.redemption()` is the user's preferred redemption type, else the cash-like one (`RecommendService.pickRedemption`); `valueKey()` is that redemption's key or `cashback`.
- `Simulator.stateAt(card, day)` replays recorded spends (last 400 days) to `day`.
- `Simulator.afterRecorded(card, day, extra)` replays recorded spends, then `extra`, and returns the engine result for each extra purchase and their total value.
- `Simulator.rupees(card, result)` = value of the units earned under `valueKey`, floored to paise, plus the stated value of every voucher milestone reached.

```java
BigDecimal value = result.valueByRedemption().getOrDefault(card.valueKey(), BigDecimal.ZERO)
        .setScale(2, RoundingMode.FLOOR);
for (MilestoneReached m : result.milestonesReached()) {
    if (m.reward() instanceof Voucher v) {
        value = value.add(v.value());
    }
}
```

## B. Progress

For each milestone in the published rules:

- Label: threshold plus period words ("₹1,50,000 this quarter"); reward words from `MilestoneAlerts.reward` ("Demo Travel voucher worth ₹1,500", "10,000 bonus points"); `reward_value` from the engine (bonus points via `valuePoints` under the card's redemption, vouchers as stated, benefits null).
- Period: `PeriodWindows.start(period, today)` to `periodEnd` (the last day before the next period starts). A setup window runs from the open date for `window_days`; once over, it is not listed.
- Spent: the engine's milestone counter after the replay, so excluded purchases never count.
- Blocked: card-year and setup-window targets without an anniversary show "Set your card anniversary to track this."

Fee waiver: when `fees.waiver_spend` and a fee above zero exist. Spent = this card year's recorded spends where `countsTowardsMilestones` is true. Reward: "the next annual fee of ₹2,500 waived", value = the fee.

Every target carries `threshold`, `spent`, `remaining`, `percent` (floored, 100 when reached), `reached`, `period_start`, `deadline`, `days_left`.

## C. Worth it?

1. `SpendMix.of(user, today)`: totals per category over the last 90 days across all wallet cards, with the most used channel, biggest first.
2. Keep categories that count towards this card's milestones (engine check on a probe purchase).
3. `SpendMix.split(mix, remaining, today)`: whole rupees in proportion; the biggest category takes the rounding remainder, so parts add up exactly.
4. Run on this card after its recorded spends; add the annual fee if the waiver is reached.
5. Run on each other wallet card after theirs; keep the best total.
6. `difference = here + fee saved - best other`, and the sentence: "more than", "less than" or "the same as".

## D. Nudges

`TargetNudges.due(t)` (pure, unit-tested): "near" if `percent >= 80` and `days_left >= 14`; "30d" if `days_left <= 30` and the comparison is positive. `sendFor(user)` sends each due one as `MILESTONE` with key `target:{walletCard}:{key}:{periodStart}:{kind}`. Title: "Demo Bank Gold: ₹20,000 more to reach a milestone" or "...: 25 days left for the fee waiver". Body: "You have spent ₹1,30,000 of ₹1,50,000 on Demo Bank Gold (₹1,50,000 this quarter). ₹20,000 more by 31 Dec 2026 gets Demo Travel voucher worth ₹1,500." plus the comparison sentence when there is one.

## E. Wallet UI

`page.tsx` fetches wallet, points and targets together and passes each card its targets. `Targets.tsx` draws ledger rows: label and reward left; remaining (or spent once reached) right with the dotted proof underline linking to the card page; an 8 px `progressbar` (accent, or caution within 30 days of the deadline); "₹1,00,000 of ₹1,50,000" and "16 days left, until 31 Dec 2026"; the comparison sentence. `lib/targets.ts` holds `deadlineWords`, `deadlineNear` and `ordered` (blocked last).

## Worked example (from `TargetsIT`)

Demo Bank Gold (4 points per full ₹150, dining 5x with the bonus capped at 2,500 points a cycle, 0.20 a point as statement credit, ₹1,50,000 a quarter pays a ₹1,500 voucher, fee ₹2,500 waived at ₹3,00,000 a card year, EMI does not count towards milestones, fuel counts for nothing). Anniversary set to this month last year.

1. Asha records ₹1,00,000 dining, ₹20,000 EMI and ₹5,000 fuel.
2. Quarter: spent ₹1,00,000, remaining ₹50,000, 66%. Waiver: spent ₹1,00,000 (EMI and fuel left out), remaining ₹2,00,000.
3. With only Gold: ₹50,000 of dining earns 1,332 points (bonus cap used up) = ₹266.40, plus the voucher: "₹50,000 of your usual spending on this card earns ₹1,766.40."
4. She adds Demo Cashback (1 point per ₹100 at ₹1): ₹50,000 = ₹500.00. "Moving ₹50,000 of your usual spending here earns ₹1,266.40 more than Demo Cashback."
5. Waiver: ₹2,00,000 on Gold = 5,332 points (₹1,066.40) + voucher ₹1,500 + fee ₹2,500 against ₹2,000 on Cashback: "...₹3,066.40 more than Demo Cashback, counting the ₹2,500 fee waived."

## How it is tested

| Test | What it pins down |
| --- | --- |
| `MilestoneCountingTest` (3, engine) | ordinary spend counts; milestones-only and full exclusions do not |
| `TargetRulesTest` (3) | period ends (quarter, card year, statement cycle); whole-rupee split; when nudges are due |
| `TargetsIT` (4, Postgres) | blocked targets without anniversary; progress and both comparisons above; nudges once per period; privacy and unverified cards |
| `lib/targets.test.ts` (3) | deadline words, caution rule, ordering |
| `e2e/targets.spec.ts` (2) | bar, link, deadline and sentence; setting the anniversary unlocks card-year targets |

Screenshots: `docs/screenshots/f11/` (no anniversary and with anniversary, 360 and 1280, light and dark).

## Interview questions

1. Why replay spends instead of storing progress? (Deletes and rule changes are always reflected; the tracker uses the same counters that pay the milestone.)
2. How do you avoid the UI doing reward arithmetic for a progress bar? (Core sends `percent`.)
3. Why split by the usual mix, and why only counting categories? (Accelerated categories are what make a card worth chasing; counting-only guarantees the simulated spend reaches the target.)
4. How are duplicate nudges prevented without a distributed lock? (Unique dedupe key per card, target, period and kind.)
