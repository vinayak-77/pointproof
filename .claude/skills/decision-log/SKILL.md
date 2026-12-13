---
name: decision-log
description: Use when writing or changing code in PointProof - frontend (web/), backend (core-api/, ai-service/), database (Flyway migrations, tables, indexes), schema/, infra/ or prompts - and before reporting a task done or opening a pull request.
---

# Decision log

## Overview

Vinayak reviews and owns every design choice in PointProof, and must be able to explain each one in an interview. So every decision Claude makes is written down with its reason, the alternatives considered, and why each alternative lost. A decision that is not logged is treated as not reviewed.

## What counts as a decision

Anything where a competent engineer could reasonably have done it differently:

- **Database:** table or column added, types, keys (UUID vs bigint), constraints, indexes, JSONB vs columns, naming, delete behaviour, migration strategy.
- **Backend:** API path and shape, status codes, DTO fields, error handling, transactions, idempotency, concurrency, caching, library choice, package or module placement, job and queue design.
- **AI:** model per task, prompt structure, tool definitions, structured output shape, caching, eval metric.
- **Frontend:** layout, hierarchy, component structure, which token or colour, interaction pattern, server vs client component, data fetching, state handling, copy.
- **Scope:** anything added that the plan or story did not ask for, and any assumption made because information was missing.

Following an existing convention in the repo is not a decision. List it under **Conventions followed**, naming the file or rule followed.

## Where it goes

1. **File:** `docs/decisions/F<N>-<feature-slug>.md`, one per roadmap feature, append-only. Create it with a `# F<N> <feature name>: decisions` heading if missing. Number entries D1, D2, … continuing from the last entry. Never rewrite an old entry: if a decision changes, add a new entry that says "Supersedes D<n>".
2. **Pull request:** the PR body has a `## Design decisions` section listing each new entry as one line, `D<n> <title>: <chosen>`, plus a link to the file.
3. **Chat:** when reporting a task done, end the report with the same one-line list.

## Entry format (every field required)

```markdown
### D7. Deduplicate notifications with a unique key in the database

- **Area:** database
- **Decided by:** Claude (for review) | Vinayak, 2026-12-11
- **Decision:** `UNIQUE (user_id, dedupe_key)` on `notification`; inserts use `ON CONFLICT DO NOTHING`.
- **Why:** F8-S1 requires a second send with the same key to be ignored, including when two scheduler runs overlap; only the database can guarantee that.
- **Alternatives considered:**
  1. Check-then-insert in Java. Not chosen: two concurrent jobs both pass the check and both insert.
  2. Redis `SETNX` per key. Not chosen: adds a second source of truth that can disagree with the table after a Redis flush.
- **Trade-off accepted:** callers must build deterministic keys; a bad key silently drops a real notification.
- **Revisit if:** notification volume makes the unique index a write bottleneck.
- **Assumptions to confirm:** none.
```

Rules for the fields:

- **Alternatives considered** has at least two real options that a reviewer might have picked, each with a specific reason tied to this project (a requirement, a constraint from CLAUDE.md, the budget, a measurement). "Less clean" or "not needed" is not a reason.
- **Decided by** is "Claude (for review)" unless Vinayak chose it in the thread or the plan; then his name and the date.
- **Assumptions to confirm** lists anything guessed because the code, plan or Vinayak did not say (for example "assumed `app_user.id` is a UUID"). Repeat every open assumption at the top of the chat report so it gets answered.
- One decision per entry. A migration that adds a table with three non-obvious choices is three entries.

## Before you report done

- [ ] Every decision in the diff has an entry; scan the diff file by file against the list above.
- [ ] Every entry has two or more alternatives with project-specific reasons.
- [ ] Every scope addition and assumption is logged.
- [ ] The PR body and the chat report carry the one-line list.
- [ ] Any problem hit during the task is in `docs/challenges/F<N>-<feature>.md` (format in `docs/challenges/README.md`), and the report lists it, or says "No challenges".

## Common mistakes

| Mistake | Fix |
| --- | --- |
| Reasons written inside code comments or prose only | Comments may stay, but the entry is still required |
| "Alternatives: none" | If there was truly one way, it is a convention: list it under Conventions followed |
| Logging only the big choices | Small choices (index, status code, colour) are where review catches problems |
| Silent extras (a `payload` column nobody asked for) | Log it as a scope addition, or remove it |
