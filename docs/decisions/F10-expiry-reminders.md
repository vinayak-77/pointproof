# F10 Points expiry reminders: decisions

Written while building F10 on 2026-12-17, stacked on F8 (it sends through F8's notification store). Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **A lot added late gets only the nearest reminder (D3).** A lot added with 20 days left gets the 30-day reminder now and the 7-day one later, never the 60-day one.
2. **Reminders go out at 09:00 India time (D4).**
3. **The wallet shows the preferred redemption's value, else the best (D5);** the reminder lists up to three values, best first.

## Conventions followed

- `core-api` owns the table (`V6__points_lots.sql`); account deletion removes lots (purge and `ON DELETE CASCADE`).
- Every rupee comes from a new engine function, `RewardsEngine.valuePoints`, with unit tests; the browser prints core's numbers.
- No paid service, no new setting.

### D1. One row per lot, entered by the user

- **Area:** database, backend
- **Decision:** `points_lot (user_id, wallet_card_id, points, expires_on)`, at most 20 per card, points 1 to 10 crore, expiry from today to 10 years ahead. Endpoints `GET/POST /api/v1/me/points` and `DELETE /api/v1/me/points/{id}`. A card whose published rules earn cashback is refused; a card without published rules is accepted but not valued.
- **Why:** bank statements list several expiry dates for one card; a single balance per card would merge them and remind too late for the oldest.
- **Alternatives considered:**
  1. One balance and one date per wallet card. Not chosen: wrong for cards with rolling expiry.
  2. Work the lots out from recorded spends and `points_validity_months`. Not chosen: recorded spends are not the bank's ledger, and redemptions are unknown; a wrong expiry date is worse than none.
- **Revisit if:** F7 statement parsing reads balances and expiry dates from statements.

### D2. Valuing points is an engine function

- **Area:** engine, backend
- **Decision:** `RewardsEngine.valuePoints(rules, points)` returns `PointsValue(redemptionKey, type, rupees, maxPointsPerMonth)` for each redemption, best first, with the same half-up rounding to paise as earned points. It refuses cashback cards and negative balances.
- **Why:** CLAUDE.md: every rupee comes from the engine with unit tests. Reusing the earn valuation keeps one rounding rule.
- **Alternatives considered:**
  1. Multiply in `PointsService`. Not chosen: a second place doing reward arithmetic outside the engine.
  2. Let the web app multiply by `value_per_point`. Not chosen: the UI never does reward arithmetic.
- **Revisit if:** redemptions get tiers (value per point that changes with the amount).

### D3. The nearest threshold reached, once per lot and threshold

- **Area:** backend
- **Decision:** each run takes lots expiring within 60 days and sends the reminder for the smallest threshold (7, 30, 60) that the days left have reached, with dedupe key `expiry:{lot}:{threshold}`.
- **Why:** a job that misses a day (deploy, outage) still sends; a late-added lot is not flooded with three reminders at once; F8's unique key makes repeated or parallel runs harmless.
- **Alternatives considered:**
  1. Send only when days left equals exactly 60, 30 or 7. Not chosen: one missed run loses the reminder.
  2. Send every threshold already passed. Not chosen: a lot added 5 days out would get three alerts in one morning.

### D4. A plain daily @Scheduled job, no ShedLock

- **Area:** backend, infra
- **Decision:** `ExpiryScheduler` runs `ExpiryReminders.sendDue(today)` at 09:00 Asia/Kolkata, switched off in tests like the account purge.
- **Why:** the roadmap named ShedLock, but the notification dedupe key already makes two copies of the job send nothing twice, and there is one core-api instance at launch. No new table or dependency.
- **Alternatives considered:**
  1. ShedLock with a JDBC lock table. Not chosen yet: it prevents duplicate work, not duplicate alerts, which the key already does.
  2. Run it from the Redis job queue. Not chosen: the work is one query and a few inserts.
- **Revisit if:** core-api runs as more than one instance and the job gets slow enough that doubled work matters.

### D5. Wallet shows one value per lot; the value links to the card's terms

- **Area:** frontend
- **Decision:** under each wallet card, "Points and expiry" ledger rows: points and "Expire in 45 days, on 29 Jan 2027" left (caution colour inside 30 days), the preferred redemption's value (else the best) right, with the proof underline linking to the card page where the redemption clause is quoted. An "Add points" form (points, expiry date) uses `onSubmit` so a refused entry keeps what was typed.
- **Why:** the wallet stays one screen; the card page already holds the proof sheet for the redemption rule.
- **Alternatives considered:**
  1. A separate points page. Not chosen: the roadmap flow starts "on a wallet card".
  2. Show every redemption's value per lot. Not chosen: crowds the 360px layout; the reminder lists them.

### D6. A cashback card shows no points section

- **Area:** backend, frontend
- **Decision:** each wallet card carries `earns_points`, read from the published rules' `reward_unit`. The wallet hides
  "Points and expiry" when it is false and no points are stored. A card without verified rules still shows it.
- **Why:** walking the app with real cards, Live+ offered "Add points" and then refused them, with a field name on screen.
- **Alternatives considered:**
  1. Only a clearer refusal. Not chosen: a form that can never succeed should not be there.
  2. Decide in the web app from the redemption options. Not chosen: C1 shows only `reward_unit` says what a card earns.
