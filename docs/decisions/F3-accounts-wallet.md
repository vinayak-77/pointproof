# F3 Accounts, web app and wallet: decisions

Written while building F3 on 2026-12-17 (stacked on F4, which is stacked on F2). Every decision was made by Claude and is open for Vinayak's review. The roadmap's open question "email codes vs Google-only sign-in" is answered by building both behind config (D4, D5); Vinayak still chooses which one to switch on.

## Conventions followed

- `core-api` owns the tables (`V3__accounts_wallet.sql`); the web app talks HTTP only.
- No passwords and no card numbers are stored anywhere. Only hashes of codes and refresh tokens are kept.
- Ledger tokens only; screenshots in `docs/screenshots/f3/`; Lighthouse mobile result in `docs/screenshots/f3/lighthouse-wallet-mobile.json`.

### D1. The Next.js server is the only client of the sign-in API (backend-for-frontend)

- **Area:** backend, frontend, security
- **Decided by:** Claude (for review)
- **Decision:** `/api/v1/auth/**` requires the web token (`ROLE_WEB`). The browser talks only to Next.js; server actions call core-api and store both tokens in httpOnly cookies (`pp_access`, `pp_refresh`, `SameSite=Lax`, `Secure` in production). Pages call `/api/v1/me/**` from the server with the access token as a bearer.
- **Why:** tokens never reach page JavaScript, so an XSS bug cannot steal them; core-api needs no CORS and no cookie handling; it stays a plain bearer-token API that a future mobile app can also use.
- **Alternatives considered:**
  1. Browser calls core-api directly with cookies set by core-api. Not chosen: needs CORS with credentials and a shared parent domain, and CSRF protection on core-api.
  2. Tokens in `localStorage`. Not chosen: readable by any script on the page.
  3. NextAuth/Auth.js sessions in Next.js. Not chosen: users and sessions would live in the web app, while CLAUDE.md says core-api owns the data.
- **Trade-off accepted:** every signed-in page makes a server-to-server hop.
- **Revisit if:** the native apps arrive; they call the same endpoints with their own web-token equivalent.
- **Assumptions to confirm:** none.

### D2. Access tokens are HS256 JWTs signed by core-api, 15 minutes

- **Area:** backend, security
- **Decided by:** Claude (for review)
- **Decision:** `AccessTokens` signs `{iss: pointproof-core, aud: pointproof-web, sub: user id, exp, iat, jti}` with `JWT_SECRET` through Spring Security's Nimbus encoder, and `TokenAuthFilter` accepts any other bearer that decodes as ROLE_USER with the user id as principal. A blank or short secret is replaced by a random one at start-up with a warning.
- **Why:** core-api is the only service that issues and checks them, so a shared secret is enough; Nimbus is already in Spring Security (no hand-written crypto).
- **Alternatives considered:**
  1. RS256 with a key pair. Not chosen: worth it only when other services verify tokens without the secret.
  2. Opaque session ids looked up in Postgres on each request. Not chosen: a database read per call; JWTs carry the id and expiry.
  3. Fail start-up without `JWT_SECRET`. Not chosen: it would break the F2 admin for anyone who has not set it yet; the warning is loud instead.
- **Trade-off accepted:** a soft-deleted user's access token stays valid until it expires; every `/me` endpoint therefore checks the account is active (`AccountService.me`).
- **Revisit if:** a second service needs to verify user tokens.
- **Assumptions to confirm:** 15-minute access and 30-day refresh lifetimes.

### D3. Refresh tokens are opaque, hashed, rotated, with reuse detection and a 30-second race grace

- **Area:** backend, database, security
- **Decided by:** Claude (for review)
- **Decision:** a refresh token is 32 random bytes (base64url); only its SHA-256 is stored in `refresh_token` with a `family_id` per sign-in. `/auth/refresh` marks the token used and issues the next one in the family. A used token presented again within 30 seconds gets 409 and changes nothing; after that it revokes the whole family (401). Sign-out revokes the family; account deletion revokes all.
- **Why:** rotation limits a stolen token's life; reuse detection ends the session for both thief and user. The grace exists because a browser loads several routes at once (prefetches), and they can all try to refresh with the same cookie (challenge C1).
- **Alternatives considered:**
  1. Long-lived non-rotating refresh tokens. Not chosen: a stolen token works for 30 days unnoticed.
  2. Revoke the family on any reuse, no grace. Not chosen: it signed users out during normal page loads in the e2e test.
  3. Serialise refreshes in the browser. Not chosen: the server cannot see other in-flight requests of a browser, and prefetches happen outside our code.
- **Trade-off accepted:** a thief who replays within 30 seconds of the user's refresh gets 409, not the family revoked; they still get no token.
- **Revisit if:** logs show 409s that are not paired with a successful refresh.
- **Assumptions to confirm:** none.

### D4. Google sign-in verifies Google's ID token in core-api and is off until GOOGLE_CLIENT_ID is set

- **Area:** backend, frontend, security
- **Decided by:** Claude (for review)
- **Decision:** the web page loads Google Identity Services only when `GOOGLE_CLIENT_ID` is set; the credential goes through a server action to `POST /api/v1/auth/google`. `GoogleIdTokens` checks the RS256 signature against Google's JWKS, issuer `accounts.google.com`, audience = our client id, expiry, and `email_verified = true`. Same email = same account as the email code.
- **Why:** core-api decides who a user is; verifying the ID token there means the web app can never assert an email on its own. Building it now costs nothing; switching it on needs only Vinayak's client id.
- **Alternatives considered:**
  1. Full OAuth code flow with a client secret. Not chosen: needs a secret and a redirect handler for no extra benefit when only the email is needed.
  2. Google only (no email codes). Not chosen yet: needs an email provider either way for nothing, but leaves out users without Google; the choice stays with Vinayak.
- **Trade-off accepted:** the Google button cannot be tested end to end here; the verifier is tested with a local RSA key and tokens that fail each check.
- **Revisit if:** Vinayak decides Google-only; then the email code path can be switched off.
- **Assumptions to confirm:** create an OAuth "Web application" client in Google Cloud console with the site's origin; put its id in `.env`.

### D5. Email codes: 6 digits, 10 minutes, 5 attempts, HMAC-stored, newest code only, rate limited

- **Area:** backend, database, security
- **Decided by:** Claude (for review)
- **Decision:** `EmailCodes.start` retires older unused codes, stores `HMAC-SHA256(secret, email:code)`, and sends via `EmailSender`. Limits: 5 codes per address per hour, 20 per visitor address per hour (Redis `FixedWindowLimiter`, hashed keys). `verify` checks only the newest code; a wrong one increments `attempts` and says how many are left; at 5 it answers 429. The development `LoggingEmailSender` writes the code to the log.
- **Why:** 6 digits with 5 attempts gives a 1 in 200,000 guess chance per code; the per-address limit stops someone flooding an inbox; HMAC means a database leak does not reveal live codes.
- **Alternatives considered:**
  1. Magic links. Not chosen: opening a link on a different device from the one signing in is a common failure on phones; a code works across devices.
  2. Plain SHA-256 of the code. Not chosen: a 6-digit space is brute-forced instantly without a secret key.
  3. Send through a provider now (Resend, SES). Not chosen: needs an account and possibly payment; Vinayak decides (the interface is ready).
- **Trade-off accepted:** in production, a real `EmailSender` bean is required before email sign-in works for anyone but the developer.
- **Revisit if:** a provider is chosen; add its bean and keep the logger for dev.
- **Assumptions to confirm:** which email provider, if email codes go live.

### D6. A soft-deleted account cannot sign in again until it is purged

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** while `deleted_at` is set, email start, verify and Google sign-in answer 409 with the date it will be removed. After the daily purge the address starts fresh.
- **Why:** the user asked for deletion; silently reviving the old account would bring their data back. Creating a second row is impossible with the unique email.
- **Alternatives considered:**
  1. Restore the account on sign-in. Not chosen: deletion should mean deletion; restoring is a separate feature if anyone wants it.
  2. Purge immediately on delete. Not chosen: the roadmap asks for soft delete then hard delete after 7 days, which also allows recovery from a mistaken support request later.
- **Trade-off accepted:** up to 8 days before the same email can sign up again.
- **Revisit if:** users ask to undo deletion.
- **Assumptions to confirm:** none.

### D7. The Next.js proxy refreshes the session before a page renders

- **Area:** frontend
- **Decided by:** Claude (for review)
- **Decision:** `src/proxy.ts` runs on app routes (`/wallet`, `/ask`, `/statements`, `/notifications`, `/account`). With a valid access token (over a minute left, read from `exp` without verifying) it passes. Otherwise it refreshes with the refresh cookie, writes the new tokens on both the request (so this render uses them) and the response; on 409 it passes through; on failure it clears cookies and redirects to `/signin?next=`.
- **Why:** server components cannot set cookies; the proxy is the one place that can read and rewrite them before rendering.
- **Alternatives considered:**
  1. Refresh in each page on a 401. Not chosen: pages cannot set cookies, so the new token would be lost.
  2. A client-side timer that calls a refresh route. Not chosen: fails after the phone sleeps, and adds JavaScript.
- **Trade-off accepted:** one extra request to core-api when the access token is near expiry.
- **Revisit if:** proxy latency shows up in Lighthouse.
- **Assumptions to confirm:** none.

### D8. Wallet: scoped by user id in every query, 20 cards at most, nickname rejects card numbers

- **Area:** backend, database
- **Decided by:** Claude (for review)
- **Decision:** every wallet SQL has `WHERE user_id = :user` from the token, so another user's card is "not found" (404), never "forbidden". `PUT /api/v1/me/wallet/{id}` replaces all settings: nickname ≤ 40 characters and no run of 12 to 19 digits once spaces, dots and dashes are removed; statement day 1 to 31; anniversary month and year together (year 1990 to this year); preferred redemption from that card's published redemption types. A user may hold 20 cards.
- **Why:** 404 does not confirm that an id exists; scoping in SQL is harder to forget than a check after loading. 12 to 19 digits is the length of every payment card number, so "ending 1234" still works.
- **Alternatives considered:**
  1. Row-level security in Postgres. Not chosen: correct but needs a per-request database role or setting; SQL scoping plus a two-user test is enough at this size.
  2. Luhn check on the nickname. Not chosen: a number that fails Luhn is still something we must not store.
  3. PATCH with only the fields sent. Not chosen: the form always sends every field, and "null clears it" is simpler to reason about.
- **Trade-off accepted:** preferred redemption is empty until the card's rules are published.
- **Revisit if:** we add shared wallets (family accounts).
- **Assumptions to confirm:** 20 cards per user.

### D9. Account purge is a daily job that logs counts, not emails

- **Area:** backend, database
- **Decided by:** Claude (for review)
- **Decision:** `AccountPurge.purgeDue` (scheduled 03:30 IST, off in tests) deletes, per due account, wallet cards, refresh tokens, email codes and the user row, and writes `account_deletion_log(user_id, requested_at, purged_at, rows_deleted)`.
- **Why:** the roadmap asks to "log the deletion"; logging the email would keep the personal data we were asked to remove.
- **Alternatives considered:**
  1. `ON DELETE CASCADE` alone. Not chosen: email codes are keyed by email, not user id, and the log needs counts.
  2. A Redis-queued job per account. Not chosen: one small daily SQL batch; the queue adds nothing.
- **Trade-off accepted:** each later feature must add its tables to the purge (F7 also removes stored statement files).
- **Revisit if:** F7 adds statements.
- **Assumptions to confirm:** none.

### D10. App shell: top bar on wide screens, bottom bar on phones, "Alerts" as the short label

- **Area:** frontend
- **Decided by:** Claude (for review)
- **Decision:** the five sections from the roadmap (Wallet, Ask, Statements, Cards, Notifications) are links in the header at 640 px and wider and in a fixed bottom bar on phones. At 360 px "Notifications" did not fit a fifth of the width, so the bottom bar says "Alerts". Ask, Statements and Notifications say what they will do and "Not available yet." until their features land. The web manifest starts at `/wallet` with accent-coloured icons.
- **Why:** the bottom bar is in thumb reach at a checkout counter; hiding unbuilt sections would change the navigation later.
- **Alternatives considered:**
  1. A hamburger menu. Not chosen: hides the main sections behind a tap.
  2. Icons in the bottom bar. Not chosen: the UI skill forbids decorative icons, and words are clearer.
- **Trade-off accepted:** the manifest and icon use hex colours (the browser reads them outside CSS); they match the paper and accent tokens.
- **Revisit if:** a sixth section is added.
- **Assumptions to confirm:** none.
