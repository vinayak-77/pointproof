# F12 New card advisor and keep, downgrade or cancel verdict: decisions

Written while building F12 on 2026-12-20, stacked on F11. F12 needs a yearly spending profile; F7 statements are not built yet, so the profile comes from spends recorded by hand or from a six-question questionnaire. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **A saved questionnaire wins over recorded spends (D2).** Once filled in, the advisor and verdicts use it until the user picks "Use my recorded spends instead".
2. **Every card is valued as if newly opened, with its cash-like redemption (D4).** Joining fees, welcome offers and first-year benefits are not counted, and the page says so.
3. **A category belongs to the wallet card that earns most on it alone (D5).** The verdict for a card uses only those categories ("its share").
4. **Cancel = what the share earns on the next best wallet cards, with no new fee (D6).** The verdict is the highest net of keep, downgrade and cancel; ties go to keep.
5. **The renewal notification goes out from 45 days before the anniversary, at 09:15 India time (D7),** only for cards with an annual fee and only when the user has a profile.

## Conventions followed

- Every rupee comes from the engine replay (`Simulator.fresh` through `YearPlanner`); the browser prints core's figures, including the gain over the best card held.
- One new table (`spend_profile`), deleted with the account (`AccountPurge`).
- No paid service, no new setting.

### D1. A projected year is twelve monthly purchases per category

- **Area:** backend
- **Decision:** `ProfileService.purchases` turns each profile line into twelve purchases of its monthly amount, on the 10th of each of the next twelve months, with the line's channel. `YearPlanner.year(card, purchases)` replays them through the engine from a fresh state (`Simulator.fresh`).
- **Why:** monthly purchases exercise monthly and statement caps, quarterly milestones and the card-year milestone the way real spending does, while staying deterministic and testable by hand.
- **Alternatives considered:**
  1. One purchase per category for the whole year. Not chosen: a single ₹2,40,000 purchase would hit monthly caps once instead of twelve times and overstate nothing but understate badly.
  2. Replay the user's actual recorded spends shifted a year forward. Not chosen: with a few weeks of data it misses most months; the scaled profile fixes that.
- **Revisit if:** F7 statements give a full year of real spends (then replaying them is better).

### D2. Profile source: questionnaire, else the last 12 months of spends scaled to a year

- **Area:** backend, database
- **Decision:** table `spend_profile` (one row per user, six monthly amounts). When present, it is the profile. Otherwise spends of the last 365 days are summed by category (the most used channel kept), and scaled by 12 / months covered, where months covered = days since the first spend / 30.4375, rounded up, from 1 to 12.
- **Why:** the questionnaire is what the user says is usual, so it should not be overridden by a few recorded spends; scaling lets someone with one month of spends get an answer.
- **Alternatives considered:**
  1. Blend the two. Not chosen: hard to explain on screen.
  2. Always prefer spends when there are any. Not chosen: a user who records one meal would lose their answers.
- **Revisit if:** statements arrive (F7) and give a full year; then spends could win when they cover 12 months.

### D3. Questionnaire validation: 0 to ₹1,00,00,000 a month, paise allowed

- **Area:** backend
- **Decision:** each field may be empty (0) or 0 to 1,00,00,000 with at most two decimals; problems come back as `400 this spending is not valid` with one line per field.
- **Why:** the same style as other F3 to F11 forms; the cap stops overflow and nonsense.
- **Alternatives considered:**
  1. Whole rupees only. Not chosen: no reason to refuse ₹2,500.50.
  2. No upper limit. Not chosen: numeric(12,2) would overflow on a typo.

### D4. Every card valued the same way, as newly opened

- **Area:** backend
- **Decision:** `WalletRules.catalogue()` loads every card with a published rule set as a `LoadedCard` without wallet settings (no anniversary, no preferred redemption), so the cash-like redemption is used and card years start with the projection. Held cards are valued the same way in the advisor.
- **Why:** a ranking only means something if every card is measured with the same ruler. Using the user's preferred redemption on held cards only would favour them.
- **Alternatives considered:**
  1. Use wallet settings for held cards. Not chosen: unfair comparison.
  2. Use each card's best redemption (flights 0.50 on Gold). Not chosen: not every user can redeem for flights; cash-like is the honest floor.
- **Revisit if:** users ask to see a "best redemption" column.

### D5. A card's share = categories it earns most on alone

- **Area:** backend
- **Decision:** for each profile category, its year is replayed on every wallet card separately; the category belongs to the card with the highest rewards. The verdict uses only that card's categories.
- **Why:** a person uses each card where it earns most, so a card's value is what it earns on that spending, not on everything.
- **Alternatives considered:**
  1. The whole profile on the card. Not chosen: overvalues a card used for one thing.
  2. Optimise the split with caps across cards jointly. Not chosen: much more compute and hard to explain; per category is close enough at this size.
- **Revisit if:** caps make the per-category split clearly wrong for a real wallet.

### D6. Keep, downgrade and cancel as three nets; the highest wins

- **Area:** backend
- **Decision:** keep = this card on its share, minus its fee unless the share meets the waiver. Downgrade = the best net among catalogue cards of the same issuer with a lower annual fee, on the same share (null when none). Cancel = the share's rewards on the next best wallet card for each category, with no fee (already paid). The verdict is the highest net, ties to keep; the reason says by how much it beats the runner-up.
- **Why:** three comparable rupee figures, all from the engine, make the choice visible; the roadmap's "value lost" is the gap between keep and cancel, which the reason states.
- **Alternatives considered:**
  1. Show only the winner. Not chosen: the roadmap asks for all three and the user should see the trade-off.
  2. Cancel as a negative "value lost" figure. Not chosen: mixing a loss figure with two values makes the rows incomparable.
- **Revisit if:** issuers allow product changes only to certain cards (then the downgrade list needs data, not just "same issuer, lower fee").

### D7. Renewal verdict notification, once a year, inside the 09:15 job

- **Area:** backend
- **Decision:** `VerdictService.sendDue(today)` runs from F11's `TargetScheduler` (09:15 Asia/Kolkata). For cards with an anniversary month and a fee above 0, from 45 days before the next anniversary (the 1st of that month), it sends `RENEWAL_VERDICT` linking to `/wallet/{id}/verdict`, deduped by `verdict:{walletCard}:{anniversaryYear}`.
- **Why:** the dedupe key makes reruns and restarts safe without ShedLock (F10 D4); one more job time would add nothing.
- **Alternatives considered:**
  1. A separate scheduler. Not chosen: same cadence, more code.
  2. Send on the anniversary. Not chosen: too late to act before the fee.

### D8. Web: an advisor page and a verdict page, linked from the wallet

- **Area:** frontend
- **Decision:** `/advisor` (hero = best card's net a year; your spending as ledger rows; questionnaire form; every verified card as ranked ledger rows, the winner on `accent-soft`, net losses in `loss` with "costs you") and `/wallet/[id]/verdict` (hero = the winning choice's net; keep, downgrade, cancel always in that order; bank quotes in serif italic; disclaimer). The wallet header gets "Compare cards"; each verified wallet card gets "Keep, downgrade or cancel this card?". `/advisor` is a signed-in route in the proxy.
- **Why:** the main nav already has five items, the most a phone bottom bar fits; both pages are decisions about wallet cards.
- **Alternatives considered:**
  1. A sixth nav item. Not chosen: crowds the bottom bar at 360px.
  2. Put the advisor on the public Cards tab (roadmap flow). Not chosen: the answer needs sign-in and the user's spending; Cards stays public.
- **Revisit if:** the advisor becomes a main reason people open the app.
