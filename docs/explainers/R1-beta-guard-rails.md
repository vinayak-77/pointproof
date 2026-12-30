# R1 Private beta guard rails and feedback: how it works

Built 2026-12-20. Decisions: [`R1-beta-guard-rails.md`](../decisions/R1-beta-guard-rails.md). Screenshots:
`docs/screenshots/r1/`. Deploy (R1-S1) is not built yet.

## Bundles

| Bundle | Story | Where |
| --- | --- | --- |
| A. Invite-only sign-in | R1-S2 | `core-api/.../beta/Invites.java`, `AccountService`, `web/src/app/admin/invites` |
| B. Usage limits | R1-S2 | `beta/UserLimits.java`, `RecommendController`, `StatementController` |
| C. Monthly model stop | R1-S2 | `ai-service/app/llm/cap.py`, `GET /internal/llm-calls/month` |
| D. Feedback | R1-S3 | `beta/Feedback.java`, `web/src/app/feedback`, `web/src/app/admin/feedback` |

```mermaid
flowchart LR
  U[Browser] -->|start sign-in| A[AccountService]
  A -->|invite-only on?| I{invited?}
  I -- no --> X[403 invite-only]
  I -- yes --> C[send code]
  U -->|ask best card| R[RecommendController] --> L[UserLimits 120/h] --> E[engine]
  W[ai-service feature] --> K[CappedClient] -->|month spend + worst case <= $10?| M[(llm_call SUM)]
  K -- yes --> API[Claude API]
  K -- no --> P[PermanentError: feature degrades]
```

## A. Invite-only sign-in

`Invites.check(email)` throws 403 "PointProof is invite-only for now." when `pointproof.beta.invite-only` is true and
the normalised address is not in `invite`. It runs first in `startEmail` (so no email is sent), in `verifyEmail` and
in `google`. `refresh` checks `invited(user.email())` and, if not, revokes every refresh token of the user and answers
401, so the web app signs them out. Admin endpoints: `GET /admin/invites` (with the `invite_only` flag),
`POST /admin/invites {email, invited_by, note}` (normalised, upsert), `DELETE /admin/invites/{email}`. Account
deletion removes the user's invite and feedback.

## B. Usage limits

`UserLimits.recommend(userId)` and `statementUpload(userId)` call `FixedWindowLimiter.hit(name, "user:"+id, window,
limit, message)`: a Redis counter per hashed subject per window, 429 past the limit.

## C. Monthly model stop

```python
async def check(self, request):
    spent = await self._core.llm_month_usd()          # GET /internal/llm-calls/month
    worst = to_usd(worst_case_micros(prices, prompt_chars(request), request["max_tokens"]))
    if spent + worst > self._cap_usd:
        raise PermanentError("monthly LLM cap reached ... (LLM_MONTHLY_CAP_USD)")
```

`CappedClient` exposes `messages.create`, `beta.messages.create` and `beta.messages.stream` and runs `check` before
each. `client_for(settings, purpose, cap)` wraps only live clients; mock clients cost nothing and are not wrapped. The
SQL sums `cost_usd_micros` since the start of the UTC month across all purposes.

## D. Feedback

`POST /api/v1/me/feedback` (signed in) and `POST /api/v1/feedback` (web token, visitor's address from
`X-Client-Ip`) both go to `Feedback.create`: strip the query string, check the path pattern and 1 to 2,000
characters, apply the per-subject and global daily limits, insert. `GET /admin/feedback?status=` and
`POST /admin/feedback/{id}/close`. The web `FeedbackLink` reads the current path (inside `Suspense`) and links to
`/feedback?from=...`; the server action uses the user's session if there is one, else the public call.

## Worked example (from `BetaIT` and `InviteOnlyIT`)

- Invite-only on, `stranger@example.com` asks for a code: 403, and the captured mail has no code for it. After
  `POST /admin/invites {"email": " Asha@Example.com "}`, `asha@example.com` gets a code and signs in.
- Ravi signs in, the admin removes his invite, his refresh gets 401 and his tokens are revoked.
- With a limit of 3 an hour, Asha's 4th best-card question gets 429; Ravi's first still works.
- `llm_call` has $0.15 + $0.002 this month and $0.999 forty days ago: the month total is 152,000 micros over 2 calls.

## How it is tested

- core-api: `InviteOnlyIT` (2), `BetaIT` (4).
- ai-service: `tests/test_monthly_cap.py` (3).
- web: `e2e/beta.spec.ts` (3), 20 screenshots.

## Interview questions

1. Why check the invite before sending the code? (No email to strangers, and the answer is the same for everyone.)
2. Why wrap the client rather than add a check to each feature? (A new feature cannot forget it.)
3. Why sum `llm_call` instead of keeping a Redis counter? (One source of truth that survives restarts.)
4. What happens to a running statement parse when the cap is hit? (It raises `PermanentError`, the user sees "not
   supported yet", and nothing is spent.)

## Local revision

A second gate now blocks hosted clients and paid extraction evaluations by default. Leave ALLOW_PAID_MODELS=false and use mock or local inference.

See the [decisions](../decisions/F3-local-quality.md) and [verification notes](../challenges/F3-local-quality.md).
