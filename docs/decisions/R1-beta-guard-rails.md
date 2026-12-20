# R1 Private beta: guard rails and feedback, decisions

Written 2026-12-20, stacked on F9 (PR #23). Covers R1-S2 (guard rails) and R1-S3 (feedback). R1-S1 (deploy) is not
built: it needs a paid server and a domain, which are Vinayak's choice. The uptime check in S3 also waits for the
server. Nothing here costs money. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **Invite-only is off by default (D1).** Set `INVITE_ONLY=true` on the beta server; local development needs no
   invite. Add testers at `/admin/invites`.
2. **The monthly stop is $10 for all model calls together (D3)**, `LLM_MONTHLY_CAP_USD`, counted per UTC calendar
   month, on top of each feature's all-time cap. Chat (F6) will share it.
3. **Limits:** best-card questions 120 per user per hour, statement uploads 10 per user per day, feedback 10 per user
   or visitor per day and 300 a day in all (D2). Sign-in and report limits from F3 and F4 are unchanged.
4. **Deploy waits for you (R1-S1):** pick a VM provider and a domain; then the Dockerfiles, Compose file, Caddy,
   deploy workflow and nightly encrypted backup are the next PR.

## Conventions followed

- Limits reuse the F3 `FixedWindowLimiter` (Redis, subject hashed).
- The refusal for an address that is not invited is the same whether or not it has an account.
- Feedback stores the page path only, never the query string.

### D1. Invite list in Postgres, checked at every sign-in step and at refresh

- **Area:** backend, database
- **Decision:** `invite(email)` table managed at `/admin/invites`. With `pointproof.beta.invite-only=true`,
  `AccountService` refuses `email/start` (before any code is sent), `email/verify` and Google sign-in with 403, and
  ends a session at its next refresh if the address was removed.
- **Why:** testers come and go during the beta; the admin can change the list without a redeploy, and a removed tester
  loses access within one access-token lifetime.
- **Alternatives considered:**
  1. An environment variable with the addresses. Not chosen: every change needs a restart, and the list sits in a
     config file.
  2. Invite codes to type in. Not chosen: codes get forwarded; the email itself is already proved by the sign-in code.
- **Revisit if:** the beta opens up; then turn invite-only off and keep the table for history.

### D2. Per-user fixed windows on the costly signed-in endpoints

- **Area:** backend
- **Decision:** `UserLimits` caps `POST /api/v1/me/recommend` (120 an hour) and statement uploads (10 a day) per user;
  feedback is capped per user or visitor (10 a day) and for everyone (300 a day).
- **Why:** these are the endpoints that do engine work, store files or store free text. The numbers are far above
  honest use, so only scripts hit them.
- **Alternatives considered:**
  1. A rate limit at the reverse proxy (Caddy). Not chosen: it sees addresses, not users, and there is no proxy yet.
  2. Sliding windows or token buckets. Not chosen: fixed windows already exist and are tested; precision does not
     matter at these numbers.
- **Revisit if:** testers report 429s in normal use.

### D3. Monthly model spend stop as a wrapper around the live client, summed from `llm_call`

- **Area:** AI, backend
- **Decision:** in live mode every client from `client_for` is wrapped in `CappedClient`. Before each call it asks
  core-api for this UTC month's spend (`GET /internal/llm-calls/month`, all purposes) and refuses with a
  `PermanentError` if spend plus the call's worst case would pass `LLM_MONTHLY_CAP_USD` ($10).
- **Why:** one check no feature can forget, and every feature already turns a `PermanentError` into a safe outcome
  (extraction job fails with the reason, statements say "not supported yet", change labels stay unlabelled).
  `llm_call` is already the record of every call, so the total cannot drift from it.
- **Alternatives considered:**
  1. A Redis counter (roadmap). Not chosen: a second source of truth that can drift from `llm_call` after a Redis
     restart; one indexed SUM a call is cheap at our volume.
  2. Only the Anthropic console's spend limit. Not chosen: it stops calls with errors we would not handle, and it
     is the last line, not the first. Keep it set as well.
- **Revisit if:** chat makes hundreds of calls a day; then cache the month total for a minute.

### D4. Feedback page instead of a pop-up, link in every page's footer

- **Area:** frontend
- **Decision:** "Send feedback" in the public footer and the app footer opens `/feedback?from=<path>`, a plain form.
  Signed-in users' messages carry their account; visitors' go through the web token with their address for limits.
  `/admin/feedback` lists open messages with "Mark as read".
- **Why:** works without JavaScript tricks on every page, keeps the page it came from, and is easy to test.
- **Alternatives considered:**
  1. A floating button with a sheet. Not chosen: covers content on phones, and is the template look the UI skill
     rules out.
  2. A mailto link. Not chosen: exposes an address and loses the page and the account.
- **Revisit if:** testers say they do not find it.
