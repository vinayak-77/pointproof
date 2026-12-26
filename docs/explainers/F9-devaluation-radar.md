# F9 Devaluation radar and change history: how it works

Built 2026-12-20. Decisions: [`F9-devaluation-radar.md`](../decisions/F9-devaluation-radar.md). Challenges:
[`F9-devaluation-radar.md`](../challenges/F9-devaluation-radar.md). Screenshots: `docs/screenshots/f9/`.

## Bundles

| Bundle | Stories | Where |
| --- | --- | --- |
| A. Nightly refresh | F9-S1 | `core-api/.../radar/Radar.java`, `radar_run` table |
| B. Change detection | F9-S2 | `ChangeDetection.java`, `ChangeController.java`, `ai-service/app/changes/` |
| C. Personal impact | F9-S3 | `ChangeImpact.java`, `RulesPublished.java`, `PublishService` |
| D. Public history and admin list | F9-S4 | `ChangeHistory.java`, `web/src/app/cards/[slug]/changes`, `web/src/app/admin/changes` |
| E. Eval | F9-S5 | `evals/change/`, `ai-service/app/evals/run_change.py` |

## Big picture

```mermaid
sequenceDiagram
  participant Cron as Radar (02:30 IST)
  participant Core as core-api
  participant W as ai-service worker
  participant Admin
  participant User
  Cron->>Core: claim radar_run(date), refresh each published card
  Core->>W: terms.fetch (F2)
  W->>Core: new document (hash changed), PUT text
  Core->>Core: queue terms.diff (previous doc of same source)
  W->>Core: GET both texts
  W->>W: section diff in code, cosmetic check, label rest (mock or Haiku)
  W->>Core: POST /internal/term-changes
  Note over W,Core: terms.extract still builds the new draft (F2)
  Admin->>Core: close cosmetic passages, review and publish draft
  Core->>Core: link open passages to the new version
  Core->>Core: after commit: replay each holder's year, old vs new
  Core->>User: DEVALUATION if at least ₹100 a year less
  User->>Core: GET /api/v1/cards/{slug}/changes
```

## A. Nightly refresh

`Radar.runNight(date)` first runs `INSERT INTO radar_run (run_date) VALUES (:d) ON CONFLICT DO NOTHING`. If no row was
inserted another run already owns the night and it returns 0. Otherwise it selects active cards with a published
version and at least one source, and calls `RefreshService.refresh(cardId, "radar")` for each. A card whose refresh is
still running throws `ApiException` and is skipped with a log line. The count is saved on the row. The nested
`Nightly` class runs it at `0 30 2 * * *` Asia/Kolkata and is switched off in tests by
`pointproof.jobs.scheduling-enabled: false`. An unchanged page ends at F2's hash check, so most nights cost nothing.

## B. Change detection

**Queueing (core).** `SourceDocumentIntake.saveText` saves the text, then calls `ChangeDetection.queueDiff(doc)`, which
must run inside that transaction (`Propagation.MANDATORY`):

```java
var previous = jdbc.sql("""
        SELECT id FROM source_document
        WHERE card_source_id = :s AND id < :id AND sha256 <> :sha AND normalised_text IS NOT NULL
        ORDER BY fetched_at DESC, id DESC LIMIT 1""") ...
String key = "diff:" + previous.get() + ":" + doc.id();
if (queue.existing(key).isPresent()) return;
queue.enqueue(Job.DIFF, key, json.write(payload), null);
```

The first version of a source has no previous text and queues nothing. Saving the same text twice queues one job.
V9 adds `terms.diff` to `job_type_check`.

**Diff (ai-service, `diff.py`).** `sections()` splits on `#` headings; paragraphs are joined lines, and each table row
is its own block (the `|---|` rule is dropped). `diff()` matches sections by case-folded heading and runs
`SequenceMatcher` over case-folded, space-collapsed blocks. Each non-equal opcode becomes a `Passage(section, old,
new)`; a `replace` with equal counts is split one-for-one so each reworded paragraph is its own passage. New and
removed sections are one passage each. At most 200 passages, 4,000 characters each.

**Labels (`classify.py`).** `is_cosmetic` says yes only when the numbers as written and the letters are the same, so
"1800-000-000" vs "1800 000 000" is cosmetic and "₹2,500" vs "₹25.00" is not. Cosmetic passages are labelled in code.
The rest are sent in one call:

```python
user = document(passages)  # JSON list inside <terms_change> ... </terms_change>
response = await self._client.messages.create(model=..., system=SYSTEM,
    output_config={"effort": ..., "format": {"type": "json_schema", "schema": _schema()}},
    messages=[{"role": "user", "content": user}])
```

Each answer is validated with Pydantic. Unknown indexes, bad JSON, a refused call or a mock with no recording leave
passages `unclassified`. `checked_summary` drops a summary that states a number not written in its passage. Every
call is logged with purpose `change` (cost 0 in mock mode); in live mode the all-time cap `LLM_CHANGE_BUDGET_USD` is
checked first.

**Storing (core).** `POST /internal/term-changes` validates (both document ids, a known type, some text) and inserts
`term_change` rows with `ON CONFLICT (source_document_id, ord) DO NOTHING`, so a retried job stores nothing twice.
`GET /admin/term-changes?status=open|closed|published` and `POST /admin/term-changes/{id}/close` serve the admin list.

## C. Personal impact

`PublishService.publish` now, inside its transaction, calls `changes.linkOpen(cardId, newId)` (open passages become
`published` with the new `rule_set_id`) and publishes `RulesPublished(cardId, previousId, newId)`.
`ChangeImpact.onPublished` is a `@TransactionalEventListener`, so it runs after the commit and only logs on failure.

For each holder with a non-empty F12 profile, it plans the profile's year twice:

```java
LoadedCard before = new LoadedCard(..., previous.id(), previous.version(), oldRules);
BigDecimal beforeNet = planner.year(before, year).net();
BigDecimal afterNet = planner.year(now, year).net();
BigDecimal change = afterNet.subtract(beforeNet);
boolean tell = change.negate().compareTo(threshold) >= 0;
```

It stores a `change_impact` row (unique per version and wallet card) and, for a new row over the threshold, sends one
`DEVALUATION` notification with dedupe key `devaluation:{ruleSetId}:{walletCardId}`. The body is up to three
non-cosmetic summaries, the profile used and the amount from `Rupees.formatStated`.

## D. Public history and admin list

`GET /api/v1/cards/{slug}/changes` (public) walks the card's published and superseded versions in order. For each it
collects the linked passages' types and non-cosmetic summaries, and compares the first stored quote per rule key with
the previous version's (`ChangeHistory.compare`: added, removed or changed, spacing ignored). It returns newest first.

The web page `/cards/[slug]/changes` shows one entry per version: "Version 2, current", the date, "Changed: Earn rate,
Fee", the summaries, and per rule "Before" and "Now" quotes in serif italic. A first version says "The first version we
published." The card page header links to it ("Terms history"). Unknown cards get the soft 404 with `noindex`, like
the card page. `/admin/changes` lists open passages with before and after text (table rows shown as "Annual fee:
₹2,500, ...") and the close button; unlabelled passages are marked in `caution`.

## E. Eval

`uv run python -m app.evals.run_change` runs 12 constructed pairs plus the Demo Bank Gold pair: changes caught, real
changes wrongly labelled cosmetic, and passages nothing explains. Gate in `tests/test_change_eval.py`: all caught, 0
and 0, and 5 of 5 mock labels right. First run: 14 of 14, 0, 0.

## Worked example (from `RadarIT.aPublishedFeeRiseIsCostedForEveryHolderAndOnlyLosersAreTold`)

Demo Bank Gold v1: annual fee ₹2,500, waived at ₹3,00,000 a year. v2: ₹3,500, waived at ₹5,00,000. Four holders:

| Holder | Profile | Before | After | Change | Told? |
| --- | --- | --- | --- | --- | --- |
| Asha | ₹30,000 a month = ₹3,60,000 a year | fee waived | pays ₹3,500 | -₹3,500 | yes |
| Ravi | ₹5,000 a month | pays ₹2,500 | pays ₹3,500 | -₹1,000 | yes |
| Meera | ₹50,000 a month = ₹6,00,000 | waived | waived | ₹0 | no |
| Dev | nothing recorded | | | not measured | no |

Rewards are the same under both versions, so only the fee moves the net. Asha's title reads "Demo Bank Gold: terms
changed, about ₹3,500 a year less" and the body starts with the fee summary; the cosmetic phone passage is left out.

## How it is tested

- `RadarIT` (4): diff queued once, against the right previous document, text endpoint service-only; passages stored
  once, bad type refused, close is idempotent, admin-only list; the worked example plus history endpoint; nightly
  claim once per date and skip of a busy card.
- `RadarRulesTest` (3): rule comparison, notification body, passage validation.
- `tests/test_changes.py` (13) and `tests/test_change_eval.py` (1) in ai-service.
- Web: `lib/changes.test.ts` (3), `e2e/radar.spec.ts` (3), 24 screenshots.

## Interview questions

1. Why is the diff plain code and not the model? (Repeatable, free, and the model must not decide facts.)
2. How do you stop the model writing a number the bank never wrote? (Numbers in the summary must appear in the
   passage, else the summary is dropped.)
3. Why run the impact after commit? (A publish is a human decision; a failure in costing must not undo it.)
4. Why replay old and new rules instead of diffing rule values? (Caps, waivers and milestones interact; only the
   engine knows what a change does to a real year of spending.)
5. How is the nightly job kept to one run without ShedLock? (A unique `radar_run(run_date)` row claimed with
   `ON CONFLICT DO NOTHING`.)
