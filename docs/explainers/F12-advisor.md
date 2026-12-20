# F12 New card advisor and keep, downgrade or cancel verdict: how it works

F12 answers the two most expensive card questions from the user's own spending: "which card should I get?" and "should I keep this card before its fee hits?". It builds a yearly spending profile, replays a projected year through the engine on every card, subtracts fees, and ranks. Decisions: [`docs/decisions/F12-advisor.md`](../decisions/F12-advisor.md). Challenges: [`docs/challenges/F12-advisor.md`](../challenges/F12-advisor.md).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Spending profile | F12-S1 | `V7__spend_profile.sql`, `plan/ProfileService`, `AdvisorController` (`/api/v1/me/profile`) |
| B. A card's year | F12-S2, S3 | `plan/YearPlanner`, `plan/Simulator.fresh`, `WalletRules.catalogue` |
| C. Advisor | F12-S2 | `plan/AdvisorService` (`GET /api/v1/me/advisor`) |
| D. Verdict and notification | F12-S3 | `plan/VerdictService` (`GET /api/v1/me/wallet/{id}/verdict`, `sendDue`), `TargetScheduler` |
| E. Web | F12-S1 to S3 | `web/src/app/(app)/advisor/*`, `web/src/app/(app)/wallet/[id]/verdict/page.tsx`, `lib/advisor.ts` |

## Big picture

```mermaid
flowchart LR
  Q[(spend_profile<br/>questionnaire)] --> P[ProfileService.profile]
  S[(spend, last 365 days)] -->|scaled x 12 / months| P
  P --> Y[purchases: 12 a year per category<br/>on the 10th]
  Y --> YP[YearPlanner.year<br/>engine replay, fee, waiver]
  C[WalletRules.catalogue<br/>every published card] --> YP
  YP --> A[AdvisorService: rank by net,<br/>gain over best held]
  W[WalletRules.load: wallet cards] --> V[VerdictService.compute]
  YP --> V
  V --> K[keep / downgrade / cancel, reason, sources]
  J[TargetScheduler 09:15 IST] --> SD[VerdictService.sendDue] --> N[(notification RENEWAL_VERDICT)]
```

## A. Spending profile

- Table `spend_profile(user_id PK, dining, groceries, online_shopping, travel, fuel, other numeric(12,2) >= 0, updated_at)`; removed by `AccountPurge` before the user row.
- `GET /api/v1/me/profile` returns `Profile(source, months_covered, lines, yearly_total, questionnaire)`; `source` is `questionnaire`, `spends` or `none`. Lines are biggest yearly first, then by name.
- Questionnaire wins when saved (`PUT`, validated 0 to 1,00,00,000 a month, two decimals). `DELETE` removes it so spends are used again.
- From spends: `sum(amount)` by category and channel for the last 365 days; one line per category with the channel that had the most spend; scaled by `12 / monthsCovered` (floored to paise). `monthsCovered = ceil((days since first spend + 1) / 30.4375)`, clamped to 1..12.
- Channels: online for online shopping and travel, offline for the rest (the questionnaire does not ask).

```java
public static List<Purchase> purchases(List<Line> lines, LocalDate today) {
    LocalDate first = today.withDayOfMonth(1).plusMonths(1);
    for (int month = 0; month < 12; month++) {
        LocalDate on = first.plusMonths(month).withDayOfMonth(10);
        for (Line l : lines) { ... out.add(new Purchase(category, null, l.monthly(), on, channel, false)); }
    }
}
```

## B. A card's year

`YearPlanner.year(card, purchases)` runs `Simulator.fresh` (an empty period state, card years starting with the projection) and returns `CardYear(card, rewards, annualFee, feeWaived, net, ruleKeys)`:

- `rewards` = sum of `Simulator.rupees` for each purchase (units under the cash-like value key, floored to paise, plus vouchers reached).
- `feeWaived` when the purchases that `countsTowardsMilestones` add up to at least `fees.waiver_spend` (F11 D2).
- `net` = rewards minus the fee unless waived.
- `ruleKeys` = every rule the year used (earn, accelerators, caps hit, milestones reached, the fee rule), used to cite sources.

## C. Advisor

`AdvisorService.advise(userId)`:

1. Empty profile: no cards, message "Record a few spends or fill in the questionnaire to compare cards."
2. Every catalogue card gets a `CardYear` on the same projected year; sorted by net (high first), then name.
3. The best held card is the first in that order whose card id is in the wallet; each option's `gain_over_best_held = net - bestHeld.net` (null when no wallet card is valued).
4. `summary` is one of three sentences (no card held, best already held, or "X is worth ₹A a year after fees, ₹B more than Y, your best card now").

## D. Verdict and notification

`VerdictService.compute(card, walletCards, profile, today, anniversary)`:

1. For each profile category, its year alone is replayed on every wallet card; the category belongs to the highest earner. Categories that belong to this card are its `share`.
2. Keep: `YearPlanner.year(card, shareYear)`.
3. Downgrade: every catalogue card of the same issuer with a lower annual fee, on the share; the best net (null if none).
4. Cancel: for each share category, the best other wallet card's rewards on it; added up, fee 0. Detail names the cards it moves to, or says the spending would earn nothing.
5. Winner = highest net (keep wins ties); `reason` says how much more than the runner-up. `sources` are the card's published quotes for the rules the keep year used.

`sendDue(today)` sends `RENEWAL_VERDICT` from 45 days before the next anniversary (1st of the anniversary month after today) for cards with a fee and users with a profile; dedupe key `verdict:{walletCard}:{anniversaryYear}`, so it is sent once per card per year however often the job runs.

Errors: a wallet card of another user is `404 wallet card`; a held card without published rules is `400 this card's rules are not verified yet`.

## E. Web

- `/advisor` (signed in): hero is the best card's net a year, then "Your spending" (yearly and monthly per category, total, where it came from), the questionnaire form (`ProfileForm`, `onSubmit` so a refused value stays typed), and the ranked ledger. Net losses show "costs you ₹1,223.20" in `loss`.
- `/wallet/[id]/verdict`: hero is the winning choice's net; rows keep, downgrade, cancel in a fixed order, the winner on `accent-soft` with "· Best"; then the bank's quotes and the disclaimer.
- `lib/advisor.ts` only words core's figures (`feeLine`, `gainLine`, `sourceWords`, `choices`); it never adds or subtracts.

## Worked example (from `AdvisorIT`)

Questionnaire: ₹20,000 a month of dining, ₹5,000 of other. Wallet: Demo Bank Gold and Demo Cashback.

- Dining on Gold: 133 full ₹150 blocks x 4 = 532 base points a month, plus 4x bonus 2,128 (under the 2,500 cycle cap) = 2,660 a month, 31,920 a year, x 0.20 = ₹6,384. On Cashback: 200 points a month = ₹2,400. Dining is Gold's share.
- Other on Gold earns ₹316.80 a year, on Cashback ₹600, so it is Cashback's.
- Keep: ₹6,384 minus the ₹2,500 fee (₹2,40,000 is below the ₹3,00,000 waiver) = ₹3,884.
- Downgrade: Demo Percent Back (same issuer, fee ₹999): 1% + 9% on dining, the bonus capped at ₹1,000 a month = ₹1,200 a month = ₹14,400, fee waived at ₹2,00,000.
- Cancel: dining on Cashback = ₹2,400.
- Verdict: "Downgrade to Demo Percent Back: worth ₹14,400.00 a year on the same spending, ₹10,516.00 more than keeping it."

## How it is tested

- `ProfileServiceTest` (3): questionnaire lines and order, months covered, the projected year's dates and channels.
- `AdvisorIT` (6): empty profile; profile from spends, validation, questionnaire and clearing; ranking with hand-checked figures and the summary; the verdict above; the notification sent once; privacy and 401.
- Web: `lib/advisor.test.ts` (3); Playwright `e2e/advisor.spec.ts` (2) against the mock core; screenshots in `docs/screenshots/f12` (advisor-empty, questionnaire, advisor, verdict at 360 and 1280, light and dark).

## Interview questions

- Why replay twelve monthly purchases instead of one yearly purchase? (Monthly caps and quarterly milestones.)
- Why value held cards with the cash-like redemption in the advisor? (Same ruler for every card.)
- How does the verdict avoid sending the same notification twice? (Dedupe key per card per anniversary year.)
- Why is "cancel" a positive value and not a loss? (So the three rows compare directly; the loss is the gap the reason states.)
- Where could the per-category split be wrong? (When caps shared across categories change which card wins.)
