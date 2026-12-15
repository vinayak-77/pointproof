#!/usr/bin/env bash
# Regenerates app/extraction/rule_set_model.py from schema/reward-rules.schema.json.
# CI runs this and fails if the committed file changes (the schema is the single source of truth).
set -euo pipefail
cd "$(dirname "$0")/.."
out=app/extraction/rule_set_model.py
uv run datamodel-codegen \
  --input ../schema/reward-rules.schema.json \
  --input-file-type jsonschema \
  --output-model-type pydantic_v2.BaseModel \
  --output "$out" \
  --class-name RuleSet \
  --target-python-version 3.12 \
  --use-standard-collections \
  --use-union-operator \
  --field-constraints \
  --use-double-quotes \
  --disable-timestamp \
  --formatters ruff-format \
  --custom-file-header '# Generated from schema/reward-rules.schema.json by scripts/generate_rule_model.sh. Do not edit.'
uv run ruff check --fix --quiet "$out"
uv run ruff format --quiet "$out"
