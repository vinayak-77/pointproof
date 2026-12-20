# F11 Milestone and fee waiver tracker: decisions

Written while building F11 on 2026-12-20, stacked on F10. F11 needs only spends, which F5 already records by hand; statements (F7) will add more spends later without changing F11. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **The fee waiver counts the same spends as milestones (D2).** The schema has no waiver-only exclusion, so a purchase excluded from milestones (EMI on the demo card) does not count towards the waiver either.
2. **"Worth it?" splits the remaining amount like the last 90 days of spending, using only categories that count (D3),** and compares it with the single best other wallet card.
3. **Nudges run daily at 09:15 India time (D5),** after the 09:00 expiry reminders.

## Conventions followed

- No new table: progress is replayed from `spend` every time (as F5 does), so a deleted spend or a new rule version is reflected at once.
- Every rupee comes from the engine (`evaluate`, `valuePoints`, and a new `countsTowardsMilestones`); the browser prints core's numbers, including the bar's percentage.
- No paid service, no new setting.

### D1. One shared simulator for "run these purchases on this card"

- **Area:** backend
- **Decision:** a new package `core/plan` with `WalletRules` (wallet cards with their published, parsed rules), `Simulator` (replays recorded spends, then extra purchases, and adds up rupee values: the chosen redemption's value of units earned plus voucher values reached) and `SpendMix`. `PeriodStates.Replay` now also returns the engine's result for each replayed spend.
- **Why:** F11, F12, F7 and F9 all ask the same question ("what would these purchases earn on this card, with this period's caps and milestones?"). One implementation keeps one valuation rule: preferred redemption, else cash-like, floored to paise, exactly as the best-card answer.
- **Alternatives considered:**
  1. A separate loop in each feature. Not chosen: four copies of the valuation rule would drift.
  2. A new engine method that takes a list of purchases. Not chosen: period rollover (statement day, anniversary) is app knowledge in `PeriodWindows`; the engine stays clock-free.
- **Revisit if:** valuation needs to differ per feature (it should not).

### D2. Fee waiver spend = spend that counts towards milestones

- **Area:** engine, backend
- **Decision:** `RewardsEngine.countsTowardsMilestones(rules, purchase)` is true unless an exclusion with scope `milestones` (or both) matches. Waiver progress is the card year's recorded spends for which it is true.
- **Why:** banks usually exclude the same things (fuel, rent, wallet loads, EMI) from fee waivers and milestones, and the schema has no separate waiver exclusion.
- **Alternatives considered:**
  1. Count all spend. Not chosen: overstates progress on every card that excludes fuel or rent.
  2. Add `excludes_from: fee_waiver` to the schema now. Not chosen: a schema change needs re-extraction and review of every card; worth doing when a real card needs it.
- **Revisit if:** a real card's terms exclude something from the waiver but not from milestones.

### D3. "Worth it?" uses the usual spending mix and the best single other card

- **Area:** backend
- **Decision:** the remaining amount is split across the user's categories from the last 90 days (all wallet cards), in proportion, whole rupees, keeping only categories that count towards this card's milestones (so the amount really reaches the target). It is run on this card after its recorded spends (milestone vouchers and bonuses included, plus the annual fee saved for the waiver) and on each other wallet card after theirs; the best other total is compared. Text: "Moving ₹50,000 of your usual spending here earns ₹1,266.40 more than Demo Cashback." With no other card: "₹50,000 of your usual spending on this card earns ₹1,766.40." With no recorded spends: "Record a few spends to see whether this is worth it."
- **Why:** the roadmap asks for the user's usual categories; 90 days is long enough to be typical and short enough to be current. Comparing card totals is honest and simple to explain.
- **Alternatives considered:**
  1. Per purchase, the best other card for that category. Not chosen: harder to explain in one sentence and rarely different with two or three cards.
  2. Assume all the remaining spend is "other". Not chosen: ignores accelerated categories, which is exactly what makes a card worth chasing.
- **Revisit if:** users with many cards find the single-card comparison misleading.

### D4. Progress from replay, targets needing an anniversary are blocked

- **Area:** backend
- **Decision:** milestone progress is the engine's milestone counter after replaying recorded spends to today; deadlines are the last day of the period that contains today (`TargetService.periodEnd`). Card-year milestones and the fee waiver need the anniversary month; a setup-window milestone needs the anniversary year too. Without them the target is listed with "Set your card anniversary to track this." A setup window that has ended is not listed.
- **Why:** the same counters the engine uses to pay a milestone, so the tracker and the best-card answer can never disagree.
- **Alternatives considered:**
  1. Store running totals per target. Not chosen: needs migrations and repair when a spend is deleted or rules change.
  2. Assume a calendar card year when the anniversary is unknown. Not chosen: a wrong deadline is worse than asking.
- **Revisit if:** replay becomes slow (hundreds of spends per card).

### D5. Nudges: near the target, and a last call when still worth it

- **Area:** backend
- **Decision:** `TargetNudges.due(target)` returns "near" when at least 80% is spent and at least 14 days remain, and "30d" when 30 days or fewer remain and the comparison is positive. Each is a `MILESTONE` notification with key `target:{walletCard}:{target}:{periodStart}:{near|30d}`, linking to `/wallet`. `TargetScheduler` runs daily at 09:15 India time, off in tests.
- **Why:** follows F11-S3; the dedupe key makes repeated runs harmless (as in F10 D4), and including the period start re-arms the nudge each quarter or year.
- **Alternatives considered:**
  1. Nudge on every spend. Not chosen: noisy, and spends recorded in bulk from a statement would fire many at once.
  2. ShedLock. Not chosen: the dedupe key already prevents doubles (F10 D4).
- **Revisit if:** more than one core-api instance runs the jobs.

### D6. Wallet shows a bar per target, percentage from core

- **Area:** frontend
- **Decision:** a "Milestones and fee waiver" section under each wallet card: label and reward left, remaining (or spent, once reached) right with the proof underline linking to the card page, an 8 px bar (accent, caution within 30 days of the deadline), "₹1,00,000 of ₹1,50,000" and the days left, then the comparison sentence. Blocked targets come last. The bar is a `progressbar` with its value.
- **Why:** the remaining rupees are the decision figure; the bar shows progress at a glance without a second number to read. Core sends `percent` so the browser does no reward arithmetic.
- **Alternatives considered:**
  1. A separate Targets page. Not chosen: targets belong to a card; the wallet is where users look at cards.
  2. Rings or charts. Not chosen: decorative; a flat bar on a rule is the Ledger style.
- **Revisit if:** a wallet with many cards becomes too long (then collapse each card).
