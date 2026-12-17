# F4 Card pages with citations: how it works

- **Covers:** F4-S1 public card page, F4-S2 report a problem (built 2026-12-17, stacked on the F2 branch).
- **Code:** `core-api/app/src/main/java/com/pointproof/core/{catalog,report,security}/`, migration `V2__card_pages.sql`; `web/src/app/cards/`, `web/src/app/admin/reports/`, `web/src/lib/{public,proof}.ts`.
- **Plan:** [roadmap F4](../plan/roadmap.md). **Decisions:** [F4 D1 to D10](../decisions/F4-card-pages.md). **Challenges:** [F4 C1 to C3](../challenges/F4-card-pages.md).

## Bundles

| Bundle | Question it answers |
| --- | --- |
| A. Catalogue and card page API | What can a visitor see about a card, and how fresh is it? |
| B. Public pages in Next.js | How does a visitor read a rule and check the bank's sentence behind it? |
| C. Report a problem | How does a visitor flag a wrong rule without flooding the reviewers? |
| D. Admin reports | What does a reviewer do with a report? |

## Big picture

A visitor opens `/cards`, picks a card, and sees each published rule in plain words. Tapping a rule opens the proof sheet with the exact sentence from the bank's document, the link, and the date it was read. If a rule looks wrong, the visitor reports it; a reviewer sees it in the admin. Nothing on these pages is calculated: the rules are shown as published.

```mermaid
flowchart LR
  V[Visitor browser] -->|GET /cards, /cards/slug| W[Next.js server]
  W -->|Bearer WEB_API_TOKEN| C[core-api public endpoints]
  C --> DB[(Postgres: card, rule_set, rule_source, source_document, refresh)]
  V -->|Report a problem: server action| W
  W -->|POST reports + X-Client-Ip| C
  C -->|INCR counters| R[(Redis)]
  C -->|review_item user_report| DB
  A[Admin browser] -->|/admin/reports, Basic auth| W
  W -->|Bearer ADMIN_API_TOKEN| C
```

## A. Catalogue and card page API

**Files:** `catalog/CatalogRepository.java`, `catalog/PublicCardController.java`, `card/RefreshRepository.java`, `V2__card_pages.sql`.

**Why:** the page needs the card, whether its rules are verified, the published version and date, when the documents were last checked, and every rule with its quote (D1).

**Endpoints**

| Endpoint | Returns |
| --- | --- |
| `GET /api/v1/cards?q=` | list of `CatalogCard {slug, name, issuer, network, variant, published_version, published_at, last_checked_at}`, published first |
| `GET /api/v1/cards/{slug}` | `{card, published}`; `published = {version, published_at, rules, sources[{rule_key, quote, url, fetched_at}]}` or null; 404 for an unknown or inactive card |
| `GET /api/v1/cards/{slug}/rules` | unchanged from F2, sources now include `fetched_at` |

All three are `permitAll` in `SecurityConfig` (they were already under `/api/v1/cards/**`).

**Last checked (D2).** `V2` adds `refresh.finished_at`. `RefreshRepository.updateStatus` sets it when a refresh ends:

```sql
finished_at = CASE WHEN :status IN ('unchanged','done','failed') THEN now() END
```

and `finishExtracting` sets `finished_at = now()`. The catalogue query takes the latest one that actually read the documents:

```sql
(SELECT max(f.finished_at) FROM refresh f
 WHERE f.card_id = c.id AND f.status IN ('unchanged', 'done')) AS last_checked_at
```

**Search (D8).** Each word (at most 5) adds `AND lower(c.issuer || ' ' || c.name) LIKE :wN ESCAPE '\'`, with `%`, `_` and `\` escaped by `escapeLike`, so "demo gold" matches "Demo Bank Gold" and a `%` typed by a visitor matches only a literal `%`.

## B. Public pages in Next.js

**Files:** `web/src/app/cards/page.tsx`, `web/src/app/cards/[slug]/page.tsx`, `web/src/app/cards/[slug]/RuleLedger.tsx`, `web/src/components/site.tsx`, `web/src/lib/public.ts`, `web/src/lib/proof.ts`.

**Server-only client.** `publicCore()` calls core-api from the Next.js server with `Authorization: Bearer ${WEB_API_TOKEN}` and, for reports, `X-Client-Ip`. The token never reaches the browser (`import "server-only"`).

**Catalogue `/cards`.** A server component reads `?q=`, calls `/api/v1/cards`, and shows the count of verified cards as the hero figure, a plain GET search form (works without JavaScript), and ledger rows: issuer in small caps, card name, and "Verified, version N, date" or "Not yet verified" in the caution colour.

**Card page `/cards/[slug]`.**

- `generateMetadata` gives the title "{card} reward rules · PointProof" and a description, for search engines.
- No published rules: "Rules not yet verified" and an explanation, with no numbers.
- Published: "Rules version N, published {date}. Terms last checked {date}." If the last check is older than 30 days (`isStale`), a caution notice says the terms may be out of date.
- Rules: `describeRules()` (shared with the F2 admin) turns the rule set into one row per rule key: block (Base earn, Accelerator, Cap, ...) and a summary as written in the rules, such as "4 points per ₹150".

**Proof sheet (D9).** Each summary is a button with a dotted underline (the pointproof-ui proof mark). Clicking it calls `dialog.showModal()`; the sheet lists every quote stored for that rule key (`sourcesByRule`), in serif italic, with the document host as a link, "as read on {date}" and "Rules version N". On phones the dialog sits at the bottom as a sheet; on wider screens it is centred.

**Unknown card (D10, C1).** `notFound()` shows the not-found page with `noindex`; the status is 200 because the static shell streams first.

## C. Report a problem

**Files:** `report/ReportController.java`, `report/ReportService.java`, `report/ReportRateLimiter.java`, `report/ReportProperties.java`, `security/ClientAddress.java`, `security/TokenAuthFilter.java`, `web/src/app/cards/actions.ts`.

```mermaid
sequenceDiagram
  participant B as Browser (proof sheet)
  participant N as Next.js server action
  participant C as core-api
  participant R as Redis
  participant P as Postgres
  B->>N: reportProblem(slug, ruleKey, note)
  N->>N: trim, 1..500 chars; client IP from x-forwarded-for
  N->>C: POST /api/v1/cards/{slug}/reports (web token, X-Client-Ip)
  C->>P: card exists? published rule set? rule key in it?
  C->>R: INCR report:client:{hash}:{hour}, report:all:{day}
  alt over a limit
    C-->>N: 429
    N-->>B: "Too many reports from here just now"
  else
    C->>P: insert review_item (user_report, note)
    C-->>N: 202 {report_id}
    N-->>B: "A person will check this rule"
  end
```

**Order of checks (D4)**, from `ReportService.create`:

```java
Card card = cards.findBySlug(slug).orElseThrow(() -> ApiException.notFound("card"));
RuleSetRow published = ruleSets.findPublished(card.id())
        .orElseThrow(() -> ApiException.notFound("published rules for " + slug));
String text = note == null ? "" : note.strip();
if (text.isEmpty() || text.length() > MAX_NOTE) { throw ApiException.badRequest(...); }
if (!RuleKeys.of(json.read(published.rules())).contains(ruleKey)) { throw ApiException.badRequest(...); }
limiter.acquire(client);
return review.insertItem(published.id(), ruleKey, ReviewItem.USER_REPORT, text);
```

**Whose address counts (D6).** `ClientAddress.of` uses `X-Client-Ip` only when the caller holds `ROLE_WEB` (the web token); anyone else is counted by their TCP address. `TokenAuthFilter` maps the three tokens: admin to `ROLE_ADMIN`, service to `ROLE_SERVICE`, web to `ROLE_WEB`. The web token gets 403 on `/admin/**`.

**Rate limit (D5).** `ReportRateLimiter.acquire` uses two fixed windows in Redis. Keys expire one window plus 5 minutes after first use. The address is hashed (SHA-256, first 16 bytes as hex) so Redis never holds a raw IP. Defaults: 5 per client per hour, 200 per day in total (`pointproof.reports.per-client-per-hour`, `total-per-day`).

**Database (D3).** A report is a `review_item` row on the published rule set with `issue = 'user_report'`, `detail = note`, `status = 'open'`. `V2` widens the CHECK constraints (`user_report`, event `resolve_report`), adds `review_item.created_at` and a partial index `review_item_open_reports` for the admin list.

## D. Admin reports

**Files:** `web/src/app/admin/reports/page.tsx`, `ReportRow.tsx`, `web/src/app/admin/actions.ts` (`resolveReport`), `ReportController` admin routes.

- `GET /admin/reports?status=open|approved|rejected|all` lists reports newest first (at most 200) with card, version, whether that version is still published, rule key and note.
- `POST /admin/reports/{id}/resolve {reviewer, outcome, note?}`: 404 if the id is not a user report, 409 if already resolved; sets `approved` (accepted) or `rejected` (dismissed) and writes a `resolve_report` event "accepted: note".
- Resolving never edits rules (D7). The page says so; the fix is a card refresh and a new reviewed version.

## Worked example (from `ReportIT` and `e2e/cards.spec.ts`)

1. The test publishes the Demo Bank Gold fixture: rules `base`, `dining-10x`, `dining-cap`, ... with golden examples shopping ₹1,500 = 40 points, dining ₹1,500 = 400 points (4 per ₹150 × 10, see C2).
2. A visitor opens `/cards/demo-bank-gold`, clicks "10x the base rate on dining, cap dining-cap". The sheet shows "Earn 10X Reward Points on dining, capped at 2,500 bonus Reward Points per statement cycle.", `demo-bank.example`, "as read on 15 Dec 2026. Rules version 1."
3. They report `fees` with "The fee changed". Core checks: card exists, version 1 published, `fees` is a key in it, note is 16 characters. Redis `report:client:{hash}:{hour}` becomes 1. A `user_report` item is inserted. Response 202.
4. The sixth report from the same address in that hour makes the counter 6, over 5: 429, and the sheet shows "Too many reports from here just now. Try again in an hour."
5. `theClientHeaderCountsOnlyWithTheWebToken`: five reports with a different `X-Client-Ip` each but no web token all count against the caller's own address, so the sixth ("203.0.113.99") is 429. The same call with the web token and "198.51.100.7" is 202: each browser address has its own allowance.
6. The admin accepts the report: item `approved`, event `resolve_report` "accepted", and `GET /api/v1/cards/demo-bank-gold/rules` returns the same version 1 as before.

## How it is tested

| Test | What it pins down |
| --- | --- |
| `CardPagesIT` (5) | unpublished card listed with no rules; every quote with URL and fetch date; last checked = latest finished refresh; search by every word ignoring case; unknown card 404 |
| `ReportIT` (5) | report becomes an open user_report on the published version; bad reports refused (unknown rule, blank note, 501 characters, unknown card); 6th report in an hour is 429; client header counts only with the web token; admin lists and resolves without touching rules, 401 without a token, 403 for the web token |
| `web/src/lib/proof.test.ts` (4) | grouping quotes by rule; stale at more than 30 days; host label |
| `e2e/cards.spec.ts` (5) | catalogue and search; unverified card shows no numbers; proof sheet content; report and the 429 message; unknown card not-found with noindex |
| `e2e/admin.spec.ts` (+1) | admin accepts a report |

Run: `cd core-api && ./gradlew test` (177 tests), `cd web && npm test && npm run build && npm run e2e` (10 unit, 11 browser tests).

## Questions to be ready for

1. **Why not trust `X-Forwarded-For`?** Anyone can send it. Only our web server, proven by its token, may tell core-api who the visitor is (D6).
2. **Why a fixed window and not a token bucket?** Two Redis commands, self-expiring keys, and the worst case (10 reports across an hour boundary) is harmless for a review queue (D5).
3. **Why does accepting a report not fix the rule?** Published versions are immutable and every rule must pass review and golden examples; a fix goes through a refresh (D7).
4. **Why is an unknown card a 200?** Streaming sends the static shell before the lookup; we return the not-found page with `noindex` instead (D10, C1).
5. **How do you keep personal data out?** The IP is hashed before it becomes a Redis key and is never stored in Postgres; the note is free text the visitor chose to send.
6. **Where are the numbers computed?** Nowhere on these pages: they show rule values as published. Reward amounts come only from the engine (F5).
