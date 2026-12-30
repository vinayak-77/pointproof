# F3 Accounts, web app and wallet: how it works

- **Covers:** F3-S1 sign-in, F3-S2 web app shell, F3-S3 wallet, F3-S4 delete my account (built 2026-12-17).
- **Code:** `core-api/app/src/main/java/com/pointproof/core/{account,wallet,security}/`, `support/FixedWindowLimiter.java`, migration `V3__accounts_wallet.sql`; `web/src/proxy.ts`, `web/src/lib/{session,jwt,wallet}.ts`, `web/src/app/signin/`, `web/src/app/(app)/`, `web/src/components/app-shell.tsx`, `web/src/app/manifest.ts`.
- **Plan:** [roadmap F3](../plan/roadmap.md). **Decisions:** [F3 D1 to D10](../decisions/F3-accounts-wallet.md). **Challenges:** [F3 C1, C2](../challenges/F3-accounts-wallet.md).

## Bundles

| Bundle | Question it answers |
| --- | --- |
| A. Accounts and tokens in core-api | Who is this user, and how do we know on every request? |
| B. Sign-in methods | How does someone prove their email without a password? |
| C. Sessions in the web app | Where do the tokens live, and how do they stay fresh? |
| D. Wallet | Which cards does the user hold, and how are their details kept safe and separate? |
| E. Delete my account | How does a user leave, and when is their data really gone? |

## Big picture

```mermaid
sequenceDiagram
  participant B as Browser
  participant N as Next.js server (proxy, pages, server actions)
  participant C as core-api
  participant DB as Postgres
  participant R as Redis
  B->>N: email (server action sendCode)
  N->>C: POST /api/v1/auth/email/start (web token)
  C->>R: limits per address and per visitor
  C->>DB: email_code (HMAC of code)
  C-->>B: code by email (dev: in the log)
  B->>N: code (server action checkCode)
  N->>C: POST /api/v1/auth/email/verify
  C->>DB: app_user upsert, refresh_token (SHA-256)
  C-->>N: access JWT + refresh token
  N-->>B: httpOnly cookies pp_access, pp_refresh; redirect /wallet
  B->>N: GET /wallet (cookies)
  N->>N: proxy: access near expiry? refresh
  N->>C: GET /api/v1/me/wallet (Bearer access JWT)
  C->>DB: wallet_card WHERE user_id = token's user
```

## A. Accounts and tokens in core-api

**Tables (V3):**

| Table | Holds | Notes |
| --- | --- | --- |
| `app_user` | id, email (lower case, unique), created, last sign-in, `deleted_at` | no password column |
| `email_code` | email, `code_hash` (HMAC), expires, attempts, used | newest unused row counts |
| `refresh_token` | user, `family_id`, `token_hash` (SHA-256), expires, used, revoked | one family per sign-in |
| `wallet_card` | user, card, nickname, statement day, anniversary month/year, preferred redemption | unique (user, card), CHECKs on ranges |
| `account_deletion_log` | user id, requested, purged, row counts (JSON) | no email |

**Access tokens (D2).** `AccessTokens.issue` builds claims and signs them with Nimbus:

```java
JwtClaimsSet claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE))
        .subject(Long.toString(userId)).issuedAt(now).expiresAt(expires).id(UUID.randomUUID().toString())
        .build();
```

`userId(token)` decodes with the same key and validators for time (30 s skew), issuer and audience; anything wrong gives empty.

**Who is calling.** `TokenAuthFilter` first compares the bearer with the three static tokens (admin, service, web). Anything else is tried as a user access token; a valid one becomes `ROLE_USER` with the user id as principal, read by `CurrentUser.id()`. `SecurityConfig`:

| Path | Needs |
| --- | --- |
| `/api/v1/auth/**` | web token (ROLE_WEB) |
| `/api/v1/me`, `/api/v1/me/**` | user access token (ROLE_USER) |
| `/api/v1/cards/**` | nobody (public) |
| `/admin/**`, `/internal/**` | admin, service tokens (F2) |

**Refresh rotation (D3).** `RefreshTokens.rotate`:

1. Find the row by SHA-256 of the token, `FOR UPDATE`. None or revoked: 401.
2. Already used: within 30 s, 409 (a parallel request won the race); later, revoke the whole family and 401 (copied token).
3. Expired: 401.
4. Mark used, insert the next token in the same family, return it.

`@Transactional(noRollbackFor = ApiException.class)` keeps the revocation committed even though the request answers 401 (C2).

## B. Sign-in methods

**Email code (D5).** `AccountService.startEmail` normalises the address (trim, lower case, simple format check), refuses an account pending deletion (409, D6), then `EmailCodes.start`:

- Redis limits: 5 per address per hour, 20 per visitor address per hour (`FixedWindowLimiter`, keys hold SHA-256 of the subject).
- Retire older unused codes, insert `HMAC(secret, "email:code")` with a 10-minute expiry, send through `EmailSender`.

`EmailCodes.verify` takes the newest unused code `FOR UPDATE`: expired → 400; 5 or more attempts → 429; wrong → attempts + 1 and "N attempts left"; right → mark used. Then `users.signIn(email)` upserts the account and a new refresh family starts.

**Google (D4).** Only when `GOOGLE_CLIENT_ID` is set. The sign-in page loads Google Identity Services, which hands the browser an ID token; the server action posts it to `/api/v1/auth/google`. `GoogleIdTokens.verifiedEmail` accepts it only with a valid RS256 signature from Google's keys, issuer `accounts.google.com`, our client id in `aud`, not expired, and `email_verified: true`. The email then goes through the same `users.signIn`, so one person with both methods has one account.

## C. Sessions in the web app

- **Cookies (D1).** `saveSession` sets `pp_access` and `pp_refresh`: httpOnly, `SameSite=Lax`, `Secure` in production, expiring with the tokens. Page JavaScript never sees them.
- **Server calls.** `userCore()` reads `pp_access` and calls `/api/v1/me/**` with it; no cookie or a 401 redirects to `/signin?next=…`. `authCore()` calls the sign-in endpoints with the web token. `safeNext()` only allows local paths after sign-in (no open redirect).
- **Refresh in the proxy (D7).** For app routes, `src/proxy.ts`:

```ts
if (access && !accessExpiresWithin(access, 60)) return NextResponse.next();
if (!refresh) return toSignIn(request);
// POST /api/v1/auth/refresh … 409 → pass through; error → clear cookies, sign in
request.cookies.set(ACCESS, s.access_token);   // this render sees the new token
const out = NextResponse.next({ request });
out.cookies.set(ACCESS, s.access_token, { ...base, expires: new Date(s.access_expires_at) });
```

`accessExpiresWithin` reads `exp` from the token's middle part without checking the signature; it only decides when to refresh, and core-api checks every token anyway.

- **App shell (D10).** `(app)/layout.tsx` wraps Wallet, Ask, Statements, Notifications and Account in `AppShell`: header links on wide screens, a bottom bar on phones. `manifest.ts` and the icons make it installable. Lighthouse mobile on `/wallet`: performance 98, accessibility 100, best practices 100 (mocked core-api; `docs/screenshots/f3/lighthouse-wallet-mobile.json`).

## D. Wallet (D8)

| Endpoint | Does |
| --- | --- |
| `GET /api/v1/me/wallet` | the user's cards with card info, published version and redemption options |
| `POST /api/v1/me/wallet {card_slug}` | add (404 unknown or inactive card, 409 already held, 400 past 20) |
| `PUT /api/v1/me/wallet/{id}` | replace settings; every problem listed in `details` |
| `DELETE /api/v1/me/wallet/{id}` | remove |

Every SQL statement includes `w.user_id = :user`, so another user's id is simply not found. `redemptionOptions` comes from the card's published rule set (`rules.redemption[].type`), so the preferred redemption can only be one the bank offers. The card number check:

```java
static boolean looksLikeCardNumber(String text) {
    return CARD_NUMBER.matcher(text.replaceAll("[\\s.\\-]", "")).find();   // \d{12,19}
}
```

Web: `/wallet` shows the count, then each card as a card object (85.6:54, issuer in small caps) with a settings line ("Statement on the 12th. Card year from Mar 2024. Redeem as statement credit.") and an edit form. `/wallet/add` searches the public catalogue and marks cards already held.

## E. Delete my account

`DELETE /api/v1/me` sets `deleted_at` and revokes every refresh token; from that moment `/me` endpoints answer 401 and sign-in for that email answers 409 (D6). `AccountPurge.purgeDue`, daily at 03:30 IST, removes accounts deleted more than 7 days ago and logs row counts (D9). The account page asks twice ("Delete my account", then "Yes, delete everything") and lands on `/signin?deleted=1`.

## Worked example (from `AuthIT`, `WalletIT`, `AccountDeletionIT`)

1. Start with `" Asha@Example.com "`: normalised to `asha@example.com`, 202. The stored `code_hash` does not contain the 6-digit code.
2. Verify with the code: 200 with `access_token`, `refresh_token`, `user.email = asha@example.com`. `GET /api/v1/me` with the access token returns the same id. The same code again: 400.
3. Refresh with token R1: 200 and R2. R1 again at once: 409. Move R1's `used_at` back a minute and present it: 401, and R2 now fails too (family revoked).
4. Asha adds `demo-bank-gold`: 201 with `published_version 1` and `redemption_options ["statement_credit"]`. Ravi lists his wallet: empty; Ravi's `PUT` and `DELETE` on Asha's id: 404.
5. Asha sets nickname `"4111-1111-1111-1111"`: 400 "this looks like a card number". `"ending 1234"`: 200.
6. Asha deletes her account: `/me` 401, refresh 401, sign-in 409. At 6 days the purge removes nothing; at 7 days and a minute it removes her row, wallet and codes, logs `{"wallet_card": 1, …, "app_user": 1}`, and her address can start again.

## How it is tested

| Test | What it pins down |
| --- | --- |
| `AuthIT` (8) | code sign-in and same account; 5 wrong codes lock; expiry and newest-code-only; per-address limit and bad address; web token required, user token required; Google accepts only verified email, our client, Google issuer, unexpired; rotation, race 409, reuse revokes family; sign-out |
| `WalletIT` (4) | add once with redemption options; two-user isolation; settings validation and card-number refusal; remove |
| `AccountDeletionIT` (1) | soft delete signs out, blocks sign-in, purge after 7 days only, log without email, fresh start after |
| `web/src/lib/session.test.ts`, `wallet.test.ts` | safe next path; token expiry read; ordinals and settings line |
| `e2e/wallet.spec.ts` (5) | wrong code message; empty wallet, add, card-number refusal, save settings; proxy refresh; sign out and delete; manifest |

Run: `cd core-api && ./gradlew test` (190 tests), `cd web && npm test && npm run build && npm run e2e` (14 unit, 16 browser tests).

## Questions to be ready for

1. **Why keep tokens out of JavaScript?** httpOnly cookies set by our own server mean an injected script cannot read them; core-api stays a bearer API (D1).
2. **What does refresh rotation buy you?** A copied refresh token is detected the first time both copies are used; the whole sign-in is ended (D3).
3. **Why the 30-second grace?** Browsers prefetch several pages at once with the same cookie; without it, normal browsing signed people out (C1).
4. **How do you stop brute-forcing a 6-digit code?** 5 attempts per code, 5 codes per address per hour, HMAC storage, codes expire in 10 minutes (D5).
5. **How do you prove one user cannot see another's wallet?** Every query is scoped by the token's user id and `WalletIT` uses two users on every path (D8).
6. **What happens to data on deletion?** Immediate sign-out and lockout, hard delete after 7 days by a daily job, logged by id and counts only (D6, D9).

## Local revision

The desktop shell now uses a sidebar. Mobile navigation retains text labels. The sign-in transaction serializes requests per email, and V12 permits only one pending row per address.

See the [decisions](../decisions/F3-local-quality.md) and [verification notes](../challenges/F3-local-quality.md).
