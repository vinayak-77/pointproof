# F9 Devaluation radar and change history: decisions

Written while building F9 on 2026-12-20, stacked on F7 (PR #22). No real bank page has changed under the radar yet:
the before and after pages are fictional Demo Bank text, and the model's labels come from a hand-written recording in
`LLM_MODE=mock`. Nothing here costs money. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **The yearly impact uses the F12 spending profile (D6), not "the last 90 days" from the roadmap.** The profile is the
   last 12 months of spends scaled to a year, or the questionnaire when filled in. Same engine replay, one definition of
   "your spending" across the app.
2. **The nightly run is not spread over the night (D4).** All published cards are refreshed at 02:30 IST one after
   another; the fetcher's per-host politeness delay (F2) spaces requests to the same bank. Fine for 25 cards.
3. **A changed page is still re-extracted whole (D3).** Only the labelling sees just the changed passages. With
   `LLM_MODE=live` a changed page costs about $0.15 of the $5 extraction budget, which still stops at the cap.
4. **The notification gives the summaries and the rupee impact, not the quotes or an effective date (D8).** The quotes
   are on the history page it links to; bank pages rarely state an effective date in a form we can read reliably.
5. **Notify threshold ₹100 a year** (`pointproof.radar.notify-threshold`), as the roadmap says.
6. **Labelling has its own all-time cap of $1** (`LLM_CHANGE_BUDGET_USD`, D5), separate from extraction. Only matters
   in live mode.

## Conventions followed

- The model labels passages and writes a sentence; every rupee of impact comes from the engine (`YearPlanner`).
- Bank text is data: passages go to the model as JSON inside `<terms_change>` tags, never in the system prompt.
- Rules versions are never edited: old and new versions are both replayed, and the history reads stored quotes.

### D1. Diff in the AI service, text read from core-api

- **Area:** backend
- **Decision:** when core-api saves a document's normalised text and an earlier document of the same source has text
  with a different hash, it queues `terms.diff` (key `diff:{old}:{new}`). The worker reads both texts through
  `GET /internal/source-documents/{id}/text`, diffs them and posts passages to `/internal/term-changes`.
- **Why:** core-api owns the data; Python's `difflib` and the model client already live in the AI service.
- **Alternatives considered:**
  1. Diff in Java inside core-api and only call the AI service to label. Not chosen: two services touching the model
     path, and Java has no `difflib` equivalent in the standard library.
  2. Diff inside the fetch job, comparing with the stored object. Not chosen: the fetch job does not have the previous
     normalised text, and it would make fetch slower and harder to retry.
- **Revisit if:** documents become large enough that sending both texts over HTTP is slow.

### D2. Section diff in code: headings matched by name, paragraphs and table rows as blocks

- **Area:** AI
- **Decision:** `app/changes/diff.py` splits normalised Markdown by heading, matches sections by heading text, and runs
  `difflib.SequenceMatcher` over blocks (paragraphs; one block per table row). A one-for-one replacement becomes one
  passage per block; added or removed sections are one passage each. Comparison ignores spacing and letter case.
- **Why:** the same input always gives the same passages, at no cost, and one changed fee row is one passage, not the
  whole table. The eval shows 14 of 14 changes caught, no false alarms (`evals/change/`).
- **Alternatives considered:**
  1. Line-by-line `unified_diff`. Not chosen: wrapped paragraphs produce noisy partial lines.
  2. Ask the model to compare the two documents. Not chosen: costs tokens on every change, can miss or invent
     changes, and breaks the rule that the model does not decide facts.
- **Revisit if:** a bank renames section headings often; a renamed heading today shows as one removed and one added
  section.

### D3. Keep whole-card re-extraction; the model only labels the changed passages

- **Area:** AI
- **Decision:** the existing refresh flow (F2) still extracts the new page whole into a draft. The radar adds labelled
  passages beside it; the reviewer sees both.
- **Why:** partial re-extraction would have to merge new rules into an old version, which F2's review and golden
  examples do not support; whole extraction is already tested and capped.
- **Alternatives considered:**
  1. Re-extract only the rules in changed sections. Not chosen: needs a merge step and a mapping from sections to rule
     keys that the schema does not hold.
  2. Skip extraction and let the admin edit rules by hand. Not chosen: breaks "rules come from fetched documents".
- **Revisit if:** extraction cost per card rises enough that the $5 cap is at risk.

### D4. Nightly run claimed by a `radar_run` row instead of ShedLock

- **Area:** backend, database
- **Decision:** `Radar.runNight(date)` inserts `radar_run(run_date)` with `ON CONFLICT DO NOTHING`; only the instance
  that inserted it refreshes cards. Cron `0 30 2 * * *` Asia/Kolkata; off in tests.
- **Why:** one row per night is the whole lock we need, and it also records how many refreshes started.
- **Alternatives considered:**
  1. ShedLock. Not chosen: a new dependency and table for one job.
  2. A Redis lock. Not chosen: expires, so a slow night could run twice.
- **Revisit if:** a second scheduled job needs the same guard; then one shared table is worth it.

### D5. Cosmetic changes labelled in code; numbers in summaries checked

- **Area:** AI
- **Decision:** a passage whose words and numbers (as written) are the same is labelled `cosmetic` without a model
  call. Model summaries that state any number not written in that passage are dropped. A failed or missing answer
  leaves passages `unclassified`; the job still succeeds. Haiku 5.5, effort low, $1 all-time cap in live mode.
- **Why:** saves calls on formatting noise, and stops the model from writing a figure the bank did not ("₹1,000 more a
  year" is the engine's job). Numbers are compared as written so "₹2,500" and "₹25.00" never look the same.
- **Alternatives considered:**
  1. Send every passage to the model. Not chosen: pays for phone-number reformatting.
  2. Fail the job when labelling fails. Not chosen: a person reviews every passage anyway; a label is a help, not a
     gate.
- **Revisit if:** live labels prove unreliable on real pages; then label in the admin screen by hand.

### D6. Impact = engine replay of the F12 profile under old and new versions

- **Area:** backend
- **Decision:** after a publish commits, `ChangeImpact` loads each holder's profile, plans the year under the previous
  and new rule sets with `YearPlanner`, and stores `net` before, after and the change in `change_impact`
  (one row per version and wallet card). Users with no spends and no questionnaire are skipped.
- **Why:** the same numbers the advisor and verdict show; the fee and its waiver are included, so a fee rise counts.
- **Alternatives considered:**
  1. Last 90 days of spends, annualised (roadmap). Not chosen: a second "your spending" definition that disagrees with
     F12, and too short for milestones and waivers.
  2. A fixed average spender. Not chosen: not personal, which is the point of the feature.
- **Revisit if:** users report the profile feels wrong; then show which profile was used on the history page.

### D7. Impact runs after commit and never undoes a publish

- **Area:** backend
- **Decision:** `PublishService` publishes `RulesPublished(cardId, previousId, ruleSetId)`;
  `@TransactionalEventListener` runs the impact after the commit and logs failures.
- **Why:** a publish is the reviewer's decision; a slow or failing impact must not roll it back.
- **Alternatives considered:**
  1. Run inside the publish transaction. Not chosen: one bad profile would block every publish.
  2. Queue an `impact` job. Not chosen: more moving parts for work that takes milliseconds per user today.
- **Revisit if:** holders per card reach thousands; then move it to the queue.

### D8. One DEVALUATION notification per version and card, linked to the history page

- **Area:** backend, frontend
- **Decision:** a loss of at least ₹100 a year sends "{card}: terms changed, about ₹X a year less", with up to three
  non-cosmetic summaries and the profile used. Dedupe key `devaluation:{ruleSetId}:{walletCardId}`. Link
  `/cards/{slug}/changes`.
- **Why:** short enough for the inbox; the page holds the quotes side by side.
- **Alternatives considered:**
  1. Put the quotes in the body. Not chosen: the body is capped at 1,000 characters and quotes can be long.
  2. Also tell users who gain. Not chosen for now: the feature is about losses; a gain shows on the page.
- **Revisit if:** users want gains too.

### D9. Public history at `/cards/{slug}/changes`, rule quotes compared by key

- **Area:** backend, frontend
- **Decision:** `GET /api/v1/cards/{slug}/changes` lists published and superseded versions newest first, with their
  change types and summaries, and per rule key the first stored quote before and after (added, removed or changed,
  spacing ignored). The card page links to it.
- **Why:** the quotes are already stored with every version (F2), so the history needs no new data.
- **Alternatives considered:**
  1. Show the raw passages publicly. Not chosen: includes unreviewed and cosmetic text.
  2. Put the history on the card page itself. Not chosen: the card page should stay about today's rules.
- **Revisit if:** many versions make the page long; then paginate.

### D10. Admin "Changes" list with a close button

- **Area:** frontend
- **Decision:** `/admin/changes` lists open passages with before and after text and a "Close, no difference to
  cardholders" button; open ones join the next published version. Table rows are shown as "Label: value".
- **Why:** the roadmap's "cosmetic changes are auto-closed after a reviewer glances at them" needs a place to glance.
- **Alternatives considered:**
  1. Auto-close cosmetic labels with no review. Not chosen: a wrong label would hide a real change.
  2. Show passages inside the draft review screen. Not chosen: a change can arrive before its draft is ready.
- **Revisit if:** reviewers want to relabel a passage; add a type picker.
