# Change detection eval (F9)

Checks the code that finds what changed between two versions of a card's terms
(`ai-service/app/changes/diff.py`) and the rule that labels spacing and punctuation changes as cosmetic without asking
the model. Runs on every `uv run pytest` as `tests/test_change_eval.py`. No model is called and it costs nothing.

```
cd ai-service && uv run python -m app.evals.run_change   # rewrites results/latest.json
```

`pairs.jsonl` has one constructed pair per line: `old` and `new` normalised text, and `expect`, the changes a person
would want flagged. Each expected change names a `marker` (text that must appear in the passage) and whether it is
`material` (a real gain or loss, which must never be labelled cosmetic in code). The Demo Bank Gold pair in
`ai-service/tests/fixtures/terms/` is added as a 13th case, with the recorded mock labels checked for the right type.

| score | gate |
| --- | --- |
| caught: expected changes that got a passage | all of them |
| wrongly cosmetic: a material change the code would label cosmetic | 0 |
| false alarms: a passage no expected change explains | 0 |
| Demo Bank labels with the right type (mock recording) | 5 of 5 |

First run, 20 Dec 2026: 14 of 14 caught, 0 wrongly cosmetic, 0 false alarms over 13 cases.

**Honest limits.** The pairs were written by Claude to cover the change types the radar must catch (earn rate, cap,
exclusion, fee, redemption, milestone, added and removed sections) and the noise it must ignore (spacing, punctuation,
case, reordered sections). They are not real bank pages, and the label check only proves the mock recording is
wired correctly: how well the live model labels real changes is unmeasured until a real page changes. Replace and add
pairs from real before and after pages as the radar sees them.
