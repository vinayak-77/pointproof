# F8 Notifications tab: decisions

Written while building F8 on 2026-12-17, stacked on F5 (it uses F5's spends for its first sender). Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **Milestone alerts come from spends the user records (D5),** not from statements; they will become more accurate when F7 imports statements.
2. **Opening a notification marks it read in the browser (D3),** not when the page is fetched.

## Conventions followed

- `core-api` owns the table (`V5__notifications.sql`); deleting an account removes its notifications (purge and `ON DELETE CASCADE`).
- No email or push at launch, as in the solution design: the inbox is the only channel.
- Ledger tokens only; screenshots in `docs/screenshots/f8/` (360 and 1280, light and dark, four states).

### D1. One table with a unique dedupe key per user

- **Area:** database, backend
- **Decision:** `notification (user_id, type, title, body, link, dedupe_key, created_at, read_at)` with `UNIQUE (user_id, dedupe_key)`. `NotificationService.notify` inserts with `ON CONFLICT DO NOTHING` and returns whether a row was added. Types are checked by the database: `DEVALUATION`, `EXPIRY`, `MILESTONE`, `RENEWAL_VERDICT`, `STATEMENT_READY`.
- **Why:** the database enforces "never alert twice" even when two scheduled jobs race; callers need no locking.
- **Alternatives considered:**
  1. Check for an existing key, then insert. Not chosen: two runs at once can both pass the check.
  2. A global unique key without the user. Not chosen: every sender would have to put the user id in the key.
- **Revisit if:** email or push is added; then a `delivery` table per channel hangs off this one.

### D2. Links must stay inside the app

- **Area:** security
- **Decision:** `link` must start with "/" and not "//" or "/\" (checked in the service and by a database CHECK). The web page renders it as a Next.js `Link`.
- **Why:** a notification body may one day carry text derived from a bank page; a link to another site would be an open redirect and a phishing path.
- **Alternatives considered:** allow any https URL (phishing risk); store a route name and parameters (more code for no gain yet).

### D3. Reading never marks read; the browser marks it after the page opens

- **Area:** backend, frontend
- **Decision:** `GET /api/v1/me/notifications/{id}` has no side effect. The detail page renders a small client component that calls `POST .../{id}/read` once it is shown; "Mark all as read" calls `POST .../read-all`. Both revalidate the app layout so the unread count updates.
- **Why:** Next.js prefetches and server renders must not change data; a GET that marks read would mark items the user never saw.
- **Alternatives considered:** mark read in the server render (prefetch problem); mark read when the list is shown (the count would always be zero after a glance).

### D4. Unread count in the navigation, streamed

- **Area:** frontend
- **Decision:** the app layout renders the count inside `<Suspense>` beside "Notifications" ("Alerts" on phones) in the accent colour, with "3 unread" for screen readers; it shows nothing if core is down. The list is newest first, 20 a page, with Newer and Older links; unread items say "New" in words and use a heavier title.
- **Why:** the count is one cheap query; streaming keeps the rest of the page from waiting on it. Words, not colour alone, mark unread items (skill rule).
- **Alternatives considered:** a bell icon with a red dot (decorative and colour-only, against the skill); polling from the browser (needless requests; the count refreshes on navigation and after marking).

### D5. The first sender: milestones reached by recorded spends

- **Area:** backend
- **Decision:** after a spend is recorded, `MilestoneAlerts` replays that card's earlier spends, evaluates the new one, and for each milestone the engine reports as reached sends a MILESTONE notification with key `milestone:{wallet card}:{milestone}:{period start}`. The text restates only the rule's own threshold and reward ("reached ₹1,50,000 this quarter ... Demo Travel voucher worth ₹1,500"). A failure here is logged and never fails the spend.
- **Why:** gives F8 a real producer now, at no cost, using the engine's own decision; the other types arrive with F7 and F9 to F12.
- **Alternatives considered:** a nightly job over all spends (more moving parts for the same answer); no sender until F9 (the inbox would only show test data).
