# F4 Card pages with citations: decisions

Written while building F4 on 2026-12-17 (stacked on the F2 branch). Every decision below was made by Claude and is open for Vinayak's review.

## Conventions followed

- `core-api` owns the tables (migration `V2__card_pages.sql`); the web app reads through HTTP only.
- Rules are shown exactly as published. The page computes no reward, not even an example (CLAUDE.md "The LLM never produces a reward number", pointproof-ui "The UI never does reward arithmetic").
- Ledger tokens only; proof mark on every rule; screenshots in `docs/screenshots/f4/`.

### D1. One public "card page" endpoint returns the card, its catalogue facts and the published rules together

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** `GET /api/v1/cards/{slug}` returns `{card, published}`; `published` is null when nothing is verified. `GET /api/v1/cards?q=` lists the catalogue. The F2 endpoint `/api/v1/cards/{slug}/rules` stays unchanged except that each source now carries `fetched_at`.
- **Why:** the page needs four facts (card, version, last checked, rules with sources) and a card without rules must still render "Rules not yet verified". One call with a nullable part does that without treating "not verified" as an error.
- **Alternatives considered:**
  1. Reuse `/rules` and treat 404 as "not verified". Not chosen: a 404 cannot tell "unknown card" from "known card, no rules", and the page would need a second call for the card name.
  2. A GraphQL-style field selector. Not chosen: one consumer, one shape; it adds a dependency for nothing.
- **Trade-off accepted:** two public endpoints overlap (`/{slug}` and `/{slug}/rules`).
- **Revisit if:** the chat agent (F6) needs only the rules; it can keep using `/rules`.
- **Assumptions to confirm:** none.

### D2. "Last checked" comes from a new `refresh.finished_at`, counting only refreshes that read the documents successfully

- **Area:** database
- **Decided by:** Claude (for review)
- **Decision:** `V2` adds `refresh.finished_at`, set when a refresh ends as `unchanged`, `done` or `failed`. The page shows the latest `finished_at` of `unchanged` or `done` refreshes. Existing finished rows are back-filled with `requested_at`.
- **Why:** "last checked" means "we read the bank's documents and they matched or produced a new draft". A failed fetch is not a check. The request time is not the check time either (a refresh can wait in the queue).
- **Alternatives considered:**
  1. Use the latest `source_document.fetched_at`. Not chosen: an unchanged document is not stored again (hash dedupe, F2), so the date would stop moving even though we checked.
  2. Use `requested_at`. Not chosen: it records when someone asked, not when the check happened.
- **Trade-off accepted:** back-filled rows use the request time, slightly early.
- **Revisit if:** refreshes become scheduled (F9 radar); the same column serves it.
- **Assumptions to confirm:** none.

### D3. A report is a `user_report` review item on the published rule set

- **Area:** database, backend
- **Decided by:** Claude (for review)
- **Decision:** `POST /api/v1/cards/{slug}/reports {rule_key, note}` inserts a `review_item` (issue `user_report`, detail = note) on the card's published rule set. The CHECK constraint gains `user_report`; `review_item` gains `created_at` and a partial index on open reports.
- **Why:** the roadmap's acceptance criterion names this table, and reviewers already work from review items. The report stays tied to the exact version the reader saw.
- **Alternatives considered:**
  1. A separate `user_report` table. Not chosen: a second queue for the same people, and the rule-key link to a version would be duplicated.
  2. Email the report to the admin. Not chosen: needs an email provider (payment and input from Vinayak) and leaves no record.
- **Trade-off accepted:** review items on a published rule set no longer mean "blocks publishing"; publish checks only drafts, so this is safe, and the admin lists reports on their own page.
- **Revisit if:** reports need replies to the reader (needs accounts, F3).
- **Assumptions to confirm:** none.

### D4. A report is checked before it is counted: card exists, rules published, rule key in that version, note 1 to 500 characters

- **Area:** backend
- **Decided by:** Claude (for review)
- **Decision:** validation runs first, then the rate limit, then the insert. Unknown card or no published rules: 404. Unknown rule key or bad note: 400.
- **Why:** a junk request should not use up a reader's allowance, and a report on a rule that does not exist is useless to the reviewer.
- **Alternatives considered:**
  1. Rate limit first (cheapest check first). Not chosen: a typo would cost a real reader one of their five reports.
  2. Accept any rule key. Not chosen: reviewers would get reports they cannot map to a rule.
- **Trade-off accepted:** an attacker can send unlimited invalid requests; they write nothing, and request-level limits belong to the reverse proxy at deploy time.
- **Revisit if:** invalid requests show up in logs in volume.
- **Assumptions to confirm:** none.

### D5. Rate limit with Redis fixed windows: 5 per visitor per hour, 200 per day in total

- **Area:** backend, infra
- **Decided by:** Claude (for review)
- **Decision:** `ReportRateLimiter` does `INCR` on `report:client:{hash}:{hour}` and `report:all:{day}` with an expiry of the window plus 5 minutes, and answers 429 once a count passes its limit. The visitor's address is stored only as the first 16 bytes of its SHA-256, in hex. Limits are config (`pointproof.reports.*`).
- **Why:** Redis is already running (F2 jobs), counters expire by themselves, and a fixed window is two commands. The daily cap protects the review queue from a flood from many addresses.
- **Alternatives considered:**
  1. A sliding window or token bucket (Lua script). Not chosen: smoother, but the burst a fixed window allows (10 reports across an hour boundary) is harmless here.
  2. Count in Postgres (`created_at` per client). Not chosen: needs the client address stored in a table, which is personal data kept longer than needed.
  3. A library such as Bucket4j. Not chosen: a dependency for two counters.
- **Trade-off accepted:** the counter goes up even when the request is then refused for the limit; the window resets it.
- **Revisit if:** the daily total is reached in normal use.
- **Assumptions to confirm:** 5 per hour and 200 per day are guesses for a beta; change them in `application.yml`.

### D6. A web token lets core-api trust the visitor address the web app forwards

- **Area:** backend, security
- **Decided by:** Claude (for review)
- **Decision:** a third static token, `WEB_API_TOKEN`, gives `ROLE_WEB`. `ClientAddress.of(request)` uses the `X-Client-Ip` header (at most 64 characters) only when the caller has `ROLE_WEB`; otherwise it uses the TCP peer address. The web token cannot reach `/admin/**` (403).
- **Why:** reports arrive through the Next.js server, so the TCP peer is always the web server and every reader would share one allowance. Anyone can send `X-Client-Ip`, so it is trusted only from a caller who proves it is our web app.
- **Alternatives considered:**
  1. Trust `X-Forwarded-For` from anyone. Not chosen: any client could pick a new address per request and skip the limit.
  2. Spring's `ForwardedHeaderFilter` with a trusted-proxy list. Not chosen: the web app is not a network proxy in front of core-api, and IP lists change between laptop, Docker and the server.
  3. Reuse the admin token in the web app's public pages. Not chosen: a leak from public code would open the admin.
- **Trade-off accepted:** one more secret to set (`WEB_API_TOKEN` in `.env`).
- **Revisit if:** F3 adds user sessions; signed-in users can be limited by account instead.
- **Assumptions to confirm:** none.

### D7. Resolving a report records the outcome and never edits the rules

- **Area:** backend, frontend
- **Decided by:** Claude (for review)
- **Decision:** `POST /admin/reports/{id}/resolve {reviewer, outcome: accepted|dismissed, note?}` sets the item to `approved` or `rejected` and writes a `resolve_report` review event. The admin page says "Accepting a report does not change the rules. Fix them by refreshing the card and reviewing the new draft."
- **Why:** published rule sets are immutable versions (CLAUDE.md). A fix goes through the same path as every rule: fetch, extract, review, golden examples, publish.
- **Alternatives considered:**
  1. "Accept and edit" in place. Not chosen: it would change a published version and skip the golden examples.
  2. Accept starts a refresh automatically. Not chosen: a refresh can cost LLM money (extraction); a person should decide.
- **Trade-off accepted:** accepting is two steps for the admin.
- **Revisit if:** most accepted reports need a refresh anyway; add a "refresh card" button next to Accept.
- **Assumptions to confirm:** none.

### D8. Catalogue search: every word must appear in "issuer name", escaped LIKE, at most 5 words and 100 rows

- **Area:** database, backend
- **Decided by:** Claude (for review)
- **Decision:** `lower(issuer || ' ' || name) LIKE '%word%' ESCAPE '\'` per word, ANDed; `%`, `_` and `\` in input are escaped. Published cards come first, then issuer and name.
- **Why:** the catalogue is at most a few dozen cards (30 at launch). This finds "hdfc regalia" and "regalia hdfc" alike with no index.
- **Alternatives considered:**
  1. Postgres full-text search (`tsvector`). Not chosen: stemming does nothing for card names, and it needs a column and index.
  2. `pg_trgm` similarity for typos. Not chosen: an extension to install for 30 rows.
  3. Filter in the browser. Not chosen: the page must work without JavaScript and for search engines.
- **Trade-off accepted:** no typo tolerance ("regalea" finds nothing).
- **Revisit if:** the catalogue passes a few hundred cards.
- **Assumptions to confirm:** none.

### D9. The proof sheet is a native `<dialog>` that becomes a bottom sheet on phones

- **Area:** frontend
- **Decided by:** Claude (for review)
- **Decision:** each rule summary is a button with the dotted proof underline; it opens `RuleLedger`'s `<dialog>` with `showModal()`. The sheet shows every stored quote in Plex Serif italic, the document host as a link, "as read on {date}", the rule version, and "Report a problem".
- **Why:** `showModal()` gives focus trapping, Escape to close and an inert page behind it for free, which a hand-made overlay gets wrong easily.
- **Alternatives considered:**
  1. A dialog library (Radix, Headless UI). Not chosen: a dependency for one component the platform already provides.
  2. Show quotes inline under each rule. Not chosen: the page becomes a wall of italic text, and the skill asks for proof on demand.
- **Trade-off accepted:** the quote is not in the initial HTML a crawler sees as visible text; it is in the page data, and the rule summaries are visible.
- **Revisit if:** search traffic needs quotes in the visible HTML; render them in a `<details>` instead.
- **Assumptions to confirm:** none.

### D10. An unknown card is a "soft 404": the not-found page with `noindex`, status 200

- **Area:** frontend
- **Decided by:** Claude (for review)
- **Decision:** the page calls `notFound()` after the lookup; with Cache Components the static shell has already been sent with status 200, so the visitor sees the 404 page and the HTML carries `<meta name="robots" content="noindex">`. See challenge C1.
- **Why:** card pages must render through Suspense under `cacheComponents: true` (uncached data outside Suspense fails the build).
- **Alternatives considered:**
  1. Look the card up in `proxy.ts` before rendering and return a real 404. Not chosen: an extra core-api call on every card page view.
  2. Turn off Cache Components. Not chosen: it is the project-wide setting since F2 and gives the static shell.
- **Trade-off accepted:** status 200 for unknown slugs; search engines honour `noindex`.
- **Revisit if:** Next.js allows setting the status from inside a streamed segment, or search console reports soft 404s.
- **Assumptions to confirm:** none.
