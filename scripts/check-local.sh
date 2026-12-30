#!/usr/bin/env bash
set -euo pipefail

usage() {
  echo "Usage: $0 [fast|full]"
  echo "  fast  Engine tests, AI lint and tests, web lint and typecheck (default)"
  echo "  full  Also run backend integration tests; requires a running Docker daemon"
}

mode=${1:-fast}
if [[ $# -gt 1 || ( "$mode" != fast && "$mode" != full ) ]]; then
  usage >&2
  exit 2
fi

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
for command in java uv node npm; do
  if ! command -v "$command" >/dev/null 2>&1; then
    echo "Missing prerequisite: $command" >&2
    exit 1
  fi
done
if [[ ! -x "$root/core-api/gradlew" || ! -x "$root/web/node_modules/.bin/eslint" ]]; then
  echo "Gradle wrapper or web dependencies missing. Install web dependencies with npm ci first." >&2
  exit 1
fi
if [[ "$mode" == full ]]; then
  if ! command -v docker >/dev/null 2>&1 || ! docker info >/dev/null 2>&1; then
    echo "Full checks require a running Docker daemon for Testcontainers." >&2
    exit 1
  fi
fi

# Override any local model settings. Tests use fixtures and never need API keys.
export LLM_MODE=mock AI_MODEL_CLIENT=mock
export ALLOW_PAID_MODELS=false ANTHROPIC_API_KEY="" OPENAI_API_KEY=""

if [[ "$mode" == full ]]; then
  (cd "$root/core-api" && ./gradlew --offline test)
else
  (cd "$root/core-api" && ./gradlew --offline :engine:test)
fi
(cd "$root/ai-service" && uv run --offline --frozen ruff check . && uv run --offline --frozen ruff format --check . && uv run --offline --frozen pytest)
(cd "$root/web" && npm run lint && npm run typecheck && npm test)
echo "Local $mode checks passed."
