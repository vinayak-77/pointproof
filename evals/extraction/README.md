# Extraction eval

Measures how well the extraction prompt and model read real card terms, against rule sets a person
checked and published. Code: `ai-service/app/evals/`. Tests: `ai-service/tests/test_eval_*.py`.

## Files

- `cards/<slug>.expected.json`: the published rules of one real card, the quote per rule key, and
  the document snapshots it was checked against (`cards/<slug>.<n>.txt`, the exact normalised text).
  Written by the exporter, never by hand from memory.
- `results/<date>-<model>-<prompt>.json`: one file per eval run, committed.

## Steps

All commands run in `ai-service/`.

1. Publish a card in the admin (`/admin`), then export it (free, needs `ADMIN_API_TOKEN` and core-api):

   ```bash
   uv run python -m app.evals.export_card <rule_set_id>
   ```

2. See what a run could cost (free, no model call):

   ```bash
   uv run python -m app.evals.run_extraction --cards all
   ```

3. Run it (costs money; needs core-api running, `ANTHROPIC_API_KEY` and `SERVICE_TOKEN`):

   ```bash
   uv run python -m app.evals.run_extraction --cards all --spend
   ```

   It refuses to start if the all-time extraction spend plus this run's worst case would pass
   `LLM_EXTRACT_BUDGET_USD` ($5). Every call is logged in core-api as purpose `extract`, so evals
   and real extractions share the one limit. Commit the result file it writes.

## What is measured

- **Field precision, recall and F1.** Every leaf value under a rule is one field (for example
  `caps.limit = 2500`). Rules are paired by content within each block, because the model names its
  own rule keys; a cap renamed by the model still links to its accelerator. Free text (`reason`) is
  not scored.
- **Rule recall.** Share of the expected rules the model found at all.
- **Quote match rate.** Share of the model's quotes found word for word in the documents, using the
  same whitespace rule as core-api's quote check.

## In CI

`.github/workflows/eval-extraction.yml` runs on pull requests that change the prompt, `models.yaml`,
the extraction code or the schema. It does not call the model. It fails when no result is committed
for the current model and prompt version, or when field F1 fell more than 2 points below the
previous result. With no eval cards yet, it passes.
