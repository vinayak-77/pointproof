# F8 Notifications tab: how it works

F8 is the one place PointProof tells a user something at launch: a table of notifications in core-api, an inbox in the web app with an unread count in the navigation, and a first sender (milestones reached by recorded spends). Decisions: [`docs/decisions/F8-notifications.md`](../decisions/F8-notifications.md). Challenges: [`docs/challenges/F8-notifications.md`](../challenges/F8-notifications.md).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Store | F8-S1 | `V5__notifications.sql`, `notification/NotificationService` |
| B. Inbox API | F8-S2 | `notification/NotificationController` |
| C. Inbox UI and count | F8-S2 | `web/src/app/(app)/notifications/**`, `(app)/layout.tsx`, `components/app-shell.tsx`, `lib/notifications.ts` |
| D. First sender | (F9 to F12 come later) | `recommend/MilestoneAlerts`, `recommend/SpendHistory` |

## Big picture

```mermaid
flowchart LR
  S[Recorded spend<br/>POST /api/v1/me/spends] --> M[MilestoneAlerts<br/>replay + engine]
  M -->|milestone reached| N[NotificationService.notify<br/>ON CONFLICT dedupe DO NOTHING]
  J[Later: radar, expiry,<br/>renewal, statements] -.-> N
  N --> T[(notification)]
  T --> A[GET /api/v1/me/notifications<br/>20 a page, newest first]
  T --> C[GET .../unread-count]
  A --> I[/notifications page/]
  C --> L[Nav: Notifications 3]
  I --> D[/notifications/id/]
  D -->|in the browser| R[POST .../id/read]
  I -->|button| RA[POST .../read-all]
```

## A. Store

```java
return jdbc.sql("""
        INSERT INTO notification (user_id, type, title, body, link, dedupe_key)
        VALUES (:u, :t, :title, :body, :link, :key) ON CONFLICT (user_id, dedupe_key) DO NOTHING""")
        ...update() == 1;
```

A second call with the same key for the same user adds nothing and returns false. Titles are cut to 120 characters and bodies to 1,000. A link must be a path inside the app ("/cards/demo-bank-gold"); "https://...", "//host" and "/\host" are refused in Java and by a CHECK in the table.

## B. Inbox API (all under ROLE_USER, all scoped by user id)

| Call | Does |
| --- | --- |
| `GET /api/v1/me/notifications?page=N` | 20 items newest first, `has_more`, `unread` |
| `GET /api/v1/me/notifications/unread-count` | `{unread}` |
| `GET /api/v1/me/notifications/{id}` | one item, no side effect; another user's is 404 |
| `POST /api/v1/me/notifications/{id}/read` | sets `read_at` once (the first time is kept) |
| `POST /api/v1/me/notifications/read-all` | `{marked}` |

## C. Inbox UI and count

The app layout renders `<UnreadCount>` in a Suspense boundary and passes it to `AppShell`, which shows it after "Notifications" (top bar) and "Alerts" (phone bar): a visible "3" in the accent colour and ", 3 unread" for screen readers. The list page reads `?page=`, shows "New" in words on unread items, and has "Mark all as read". The detail page shows type, time, title, body and an "Open" button for the link, and a client component marks it read after it is shown. Both mark actions revalidate the whole app layout so the count updates.

## D. First sender

When a spend is recorded, `MilestoneAlerts.afterSpend` loads the card's published rules, replays the spends before the new one (`PeriodStates`, from F5), evaluates the new spend, and sends one notification per milestone the engine says was reached. The dedupe key includes the period start (`milestone:12:quarter-1-5l:2027-01-01`), so the next quarter can alert again but the same quarter never twice.

## Worked example (from `NotificationIT`)

Asha holds a card with the schema example's rules (₹1,50,000 in a calendar quarter gives a ₹1,500 Demo Travel voucher). She records ₹1,00,000 (no alert), then ₹60,000: the engine reports `quarter-1-5l` reached and she gets "Demo Bank Milestone: milestone reached / Your recorded spends on Demo Bank Milestone reached ₹1,50,000 this quarter. The card's terms give Demo Travel voucher worth ₹1,500." with a link to the card page. A further ₹10,000 adds nothing. Ravi's inbox stays empty.

## How it is tested

- `NotificationIT` (5): dedupe per user, links refused, paging and privacy with two users, mark one and all read, the milestone sender.
- `AccountDeletionIT` still passes with notifications in the purge.
- Web: `notifications.test.ts` (2) and `e2e/notifications.spec.ts` (3): count in the nav, newest first, opening marks read, mark all, empty state, paging, another user's item not found. Screenshots in `docs/screenshots/f8/`.

## Questions to be ready for

- How do you make sure a job never alerts twice? (Unique key in the database, insert-or-nothing: D1.)
- Why does opening, not fetching, mark read? (Prefetch and server renders must be side-effect free: D3.)
- How will email or push fit? (A delivery table per channel reading the same rows.)
- Why did the build break on the first dynamic route? (URL hooks are request data under prerendering: C1.)
