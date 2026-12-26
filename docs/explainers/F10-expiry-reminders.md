# F10 Points expiry reminders: how it works

F10 lets a user record the points they hold on a wallet card and when each lot expires, shows what the points are worth, and reminds them 60, 30 and 7 days before expiry through the F8 inbox. Decisions: [`docs/decisions/F10-expiry-reminders.md`](../decisions/F10-expiry-reminders.md). Challenges: [`docs/challenges/F10-expiry-reminders.md`](../challenges/F10-expiry-reminders.md).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Valuing points | F10-S1, S2 | `engine/RewardsEngine.valuePoints`, `engine/PointsValue` |
| B. Lots | F10-S1 | `V6__points_lots.sql`, `points/PointsService`, `points/PointsController` |
| C. Reminders | F10-S2 | `points/ExpiryReminders`, `points/ExpiryScheduler`, `points/Numbers` |
| D. Wallet UI | F10-S1 | `web/src/app/(app)/wallet/PointsLots.tsx`, `actions.ts`, `page.tsx`, `lib/points.ts` |

## Big picture

```mermaid
flowchart LR
  U[Wallet: Add points] -->|POST /api/v1/me/points| P[PointsService.add<br/>checks, own card, points unit]
  P --> T[(points_lot)]
  T --> G[GET /api/v1/me/points<br/>values from engine]
  G --> W[Wallet rows]
  S[ExpiryScheduler 09:00 IST] --> R[ExpiryReminders.sendDue]
  T --> R
  R -->|engine values + text| N[NotificationService.notify<br/>key expiry:lot:days]
  N --> I[(notification) -> inbox]
```

## A. Valuing points

`valuePoints(rules, points)` reuses the engine's private `value()` (points x `value_per_point`, half up to paise) and returns one `PointsValue` per redemption, sorted by rupees, highest first. `maxPointsPerMonth` is passed through so the reminder can say that not every point can be used at once.

## B. Lots

- `add` collects every problem: wallet card required; points 1 to 10,00,00,000; expiry from today (India time) to 10 years ahead. Then: the card must be the user's (404), a card whose published rules earn cashback is refused (400 "this card earns cashback, not points"), and a card holds at most 20 lots.
- `lot(row, today)` builds the answer: `days_left`, `expired`, `values` (each with `preferred` when it matches the wallet card's preferred redemption) or `unvalued` ("These points have expired." or "This card's rules are not verified yet, so PointProof cannot value these points.").
- Every query includes `user_id`; another user's lot is 404.

## C. Reminders

`sendDue(today)` selects lots expiring from today to today + 60 for accounts not pending deletion. For each it picks `threshold(daysLeft)`: the smallest of 7, 30, 60 not below the days left. It sends `EXPIRY` with link `/wallet` and key `expiry:{lot}:{threshold}`; an error on one lot is logged and the rest go on.

Text, from `ExpiryRemindersTest`:

- Title: "Demo Bank Gold: 12,000 points expire tomorrow" ("today", "tomorrow" or "in N days").
- Body: "12,000 points on Demo Bank Gold expire on 31 Jan 2027. Redeemed now they are worth ₹6,000.00 on the partner portal, or ₹2,400.00 as statement credit. The card allows at most 5,000 points a month on the partner portal."
- Without values the body ends with the `unvalued` sentence.

## D. Wallet UI

Under each card: "Points and expiry", ledger rows soonest first, points and expiry words left (caution colour within 30 days), value right with the dotted proof underline linking to `/cards/{slug}`, redemption words below, a Remove button per lot, and "Add points" opening a two-field form. Empty state: "Add your points balance and its expiry date to be reminded 60, 30 and 7 days before."

## Worked example (from `PointsIT`)

1. Asha holds "Demo Bank Points" (schema gold example: cash 0.20, flights 0.50 a point). She adds 12,000 points expiring in 45 days: 201 with flights ₹6,000.00 first, then statement credit ₹2,400.00.
2. She also adds 800 points expiring in 5 days and 900 in 90 days.
3. `sendDue(today)` sends 2: the 60-day reminder for the 12,000 ("expire in 45 days") and the 7-day one for the 800. The 90-day lot is too far. Running it again sends 0.
4. `sendDue(today + 20)`: the 12,000 lot has 25 days left, so its 30-day reminder goes out once; the 800 lot has expired. Ravi gets nothing.

## How it is tested

| Test | What it pins down |
| --- | --- |
| `PointsValueTest` (4, engine) | values per redemption best first; rounding; monthly limit passed through; cashback and negative refused |
| `ExpiryRemindersTest` (4) | thresholds; Indian grouping; title and body text; unvalued text |
| `PointsIT` (4) | storing and valuing; bad input, other user's card, cashback card, unverified card; reminders once per lot and threshold; privacy and remove |
| `points.test.ts` (3) | expiry words, 30-day caution, shown value |
| `e2e/points.spec.ts` (2) | add with value and days, soonest first; refused lot keeps input; remove |

Screenshots: `docs/screenshots/f10/` (points-none, points-form, points-lots, points-reminder at 360 and 1280, light and dark).

## Questions to be ready for

1. **Why not compute the value in the service?** All reward arithmetic lives in the engine with unit tests (D2).
2. **What if the job runs twice or misses a day?** The dedupe key stops repeats; the nearest-threshold rule catches up after a missed day (D3).
3. **Why no ShedLock?** It stops duplicate work, but duplicate alerts are already impossible; one instance at launch (D4).
4. **Why lots instead of one balance?** Banks expire points by the month they were earned (D1).
