# Challenges log

One file per roadmap feature (`F<N>-<feature-slug>.md`), append-only, numbered C1, C2, … per file. It records the problems hit while building PointProof and how each was solved, so Vinayak can tell the story behind the code in an interview.

The decision log (`docs/decisions/`) says *what* was chosen and why. This log says *what went wrong or was hard*, what was tried, and what was learned. An entry links to the decisions it led to.

## What counts as a challenge

- Something did not work as the plan expected: a tool, image, library or API behaved differently or was gone.
- A test failed for a reason that was not obvious, or a bug took more than one attempt to find.
- Real-world data did not fit the design (bank terms, statements, merchant names).
- Two sources disagreed, or a requirement was ambiguous and had to be resolved.
- A trade-off was hard because every option had a real cost.

Routine work that went to plan is not a challenge. If a task had none, say so in the task report; do not invent one.

## Entry format (every field required)

```markdown
### C3. Bank terms did not fit a card-shaped schema

- **Task:** Task 5 (F0-S4), 2026-12-13
- **Problem:** what went wrong or was hard, with the evidence (error message, quote, failing test).
- **Why it was hard:** the constraint or tension that made the obvious fix wrong.
- **What we tried:** each approach, including ones that failed, and why.
- **Resolution:** what was done in the end. Link decisions, e.g. "see F1 D1".
- **Lesson:** one or two sentences worth saying in an interview.
```
