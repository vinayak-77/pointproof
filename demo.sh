#!/usr/bin/env bash
# PointProof on this computer for ₹0. Needs Docker Desktop; Ollama is optional (real chat answers).
set -euo pipefail
cd "$(dirname "$0")"

DIR=infra/demo
ENV_FILE=$DIR/.env
MODEL=${LOCAL_LLM_MODEL:-qwen3:8b}

usage() {
  cat <<'TEXT'
./demo.sh start          build (first time only) and start everything, with demo data
./demo.sh change-terms   Demo Bank makes its Gold card worse; review and publish it at /admin
./demo.sh reset          wipe the demo data and fill it again
./demo.sh stop           stop everything, keep the data
./demo.sh logs [name]    follow the logs
./demo.sh build          rebuild after changing code
TEXT
}

compose() { docker compose --env-file "$ENV_FILE" -f "$DIR/docker-compose.yml" "$@"; }
value() { sed -n "s/^$1=//p" "$ENV_FILE"; }

check_docker() {
  docker info >/dev/null 2>&1 || { echo "Docker is not running. Open Docker Desktop and try again."; exit 1; }
}

make_env() {
  mkdir -p "$DIR/out"
  [ -f "$ENV_FILE" ] && return
  umask 077
  {
    echo "# Made by demo.sh for this computer only. Git ignores it."
    for name in POSTGRES_PASSWORD RUSTFS_SECRET_KEY ADMIN_API_TOKEN SERVICE_TOKEN WEB_API_TOKEN JWT_SECRET; do
      echo "$name=$(openssl rand -hex 32)"
    done
    echo "ADMIN_UI_PASSWORD=$(openssl rand -hex 6)"
    echo "DEMO_LOGIN_EMAIL=demo@pointproof.example"
    echo "DEMO_LOGIN_CODE=424242"
  } >"$ENV_FILE"
}

# Chat uses a model on this computer when Ollama has it, and recorded answers otherwise.
pick_model() {
  export LOCAL_LLM_MODEL=$MODEL LLM_MODE=mock
  if curl -fsS -m 3 http://localhost:11434/api/tags 2>/dev/null | grep -q "\"$MODEL\""; then
    LLM_MODE=local
  fi
}

ready() {
  local url="http://localhost:${WEB_PORT:-3000}"
  echo
  echo "PointProof is running at $url"
  echo "  Sign in   $(value DEMO_LOGIN_EMAIL), code $(value DEMO_LOGIN_CODE)"
  echo "  Admin     $url/admin, user admin, password $(value ADMIN_UI_PASSWORD)"
  echo "  Upload    $DIR/out/demo-statement.pdf at $url/statements"
  if [ "$LLM_MODE" = local ]; then
    echo "  Chat      real answers from $MODEL on this computer"
  else
    echo "  Chat      recorded answers (for real ones: install Ollama, run 'ollama pull $MODEL', start again)"
  fi
}

start() {
  check_docker
  make_env
  pick_model
  compose up -d --wait
  compose run --rm seed
  ready
}

case "${1:-}" in
  start) start ;;
  build) check_docker; make_env; compose --profile tools build ;;
  reset)
    check_docker; make_env
    compose down -v
    start
    ;;
  stop) check_docker; make_env; compose stop ;;
  logs) make_env; shift; compose logs -f --tail 100 "$@" ;;
  change-terms)
    check_docker; make_env
    compose exec -T redis redis-cli set demo:terms-changed 1 >/dev/null
    echo "Demo Bank has published worse terms for the Gold card."
    echo "Now open http://localhost:${WEB_PORT:-3000}/admin, open Demo Bank Gold and press \"Read the terms again\"."
    ;;
  *) usage; [ -z "${1:-}" ] || exit 1 ;;
esac
