#!/usr/bin/env bash
# PointProof on this computer for ₹0. Needs Docker Desktop and Ollama, both free.
set -euo pipefail
cd "$(dirname "$0")"

DIR=infra/local
ENV_FILE=$DIR/.env
OLLAMA=http://localhost:11434
BASE_MODEL=${POINTPROOF_MODEL:-qwen3:8b}
# The same model with room for a bank page or a statement: Ollama's default would not fit one.
CONTEXT=16384
export LOCAL_LLM_MODEL=pointproof-${BASE_MODEL//:/-}

usage() {
  cat <<'TEXT'
./pointproof.sh start        build (first time only) and start everything
./pointproof.sh code         show the newest sign-in code (when no email is set up)
./pointproof.sh stop         stop everything, keep the data
./pointproof.sh logs [name]  follow the logs
./pointproof.sh build        rebuild after changing or pulling code
./pointproof.sh reset        delete everything on this computer: accounts, wallet, cards, reviews
TEXT
}

compose() {
  export SIGNIN_CODE_IN_LOG=true
  [ -z "$(value SMTP_HOST)" ] || SIGNIN_CODE_IN_LOG=false
  docker compose --env-file "$ENV_FILE" -f "$DIR/docker-compose.yml" "$@"
}
value() { sed -n "s/^$1=//p" "$ENV_FILE"; }

check_docker() {
  docker info >/dev/null 2>&1 || { echo "Docker is not running. Open Docker Desktop and try again."; exit 1; }
}

make_env() {
  [ -f "$ENV_FILE" ] && return
  umask 077
  {
    echo "# Made by pointproof.sh for this computer only. Git ignores it."
    for name in POSTGRES_PASSWORD RUSTFS_SECRET_KEY ADMIN_API_TOKEN SERVICE_TOKEN WEB_API_TOKEN JWT_SECRET; do
      echo "$name=$(openssl rand -hex 32)"
    done
    echo "ADMIN_UI_PASSWORD=$(openssl rand -hex 6)"
    echo "# To get sign-in codes by email, fill these in. Gmail: smtp.gmail.com, 587, your address, an app password."
    echo "SMTP_HOST="
    echo "SMTP_PORT=587"
    echo "SMTP_USER="
    echo "SMTP_PASSWORD="
  } >"$ENV_FILE"
}

has_model() { curl -fsS -m 5 "$OLLAMA/api/tags" | grep -q "\"$1[:\"]"; }

check_model() {
  if ! curl -fsS -m 5 "$OLLAMA/api/version" >/dev/null 2>&1; then
    echo "Ollama is not running. It is the free AI model PointProof uses."
    echo "Install it from https://ollama.com/download, open it, and run this again."
    exit 1
  fi
  if ! has_model "$BASE_MODEL"; then
    echo "Downloading the AI model $BASE_MODEL (about 5 GB, once only)"
    ollama pull "$BASE_MODEL"
  fi
  if ! has_model "$LOCAL_LLM_MODEL"; then
    curl -fsS "$OLLAMA/api/create" -d "{\"model\":\"$LOCAL_LLM_MODEL\",\"from\":\"$BASE_MODEL\",\"parameters\":{\"num_ctx\":$CONTEXT},\"stream\":false}" >/dev/null
  fi
}

ready() {
  local url="http://localhost:${WEB_PORT:-3000}"
  echo
  echo "PointProof is running at $url"
  echo "  Admin     $url/admin, user admin, password $(value ADMIN_UI_PASSWORD)"
  if [ -z "$(value SMTP_HOST)" ]; then
    echo "  Sign in   with your own email at $url/signin, then ./pointproof.sh code shows the code"
  else
    echo "  Sign in   with your own email at $url/signin"
  fi
  echo "  AI        $BASE_MODEL on this computer, free"
}

start() {
  check_docker
  make_env
  check_model
  compose up -d --wait
  compose run --rm setup
  ready
}

case "${1:-}" in
  start) start ;;
  code)
    check_docker; make_env
    line=$(compose logs --no-log-prefix --since 10m core-api | grep -o 'Your code is [0-9]\{6\}' | tail -1 || true)
    echo "${line:-No code in the last 10 minutes. Ask for one at the sign-in page first.}"
    ;;
  build) check_docker; make_env; compose --profile tools build ;;
  stop) check_docker; make_env; compose stop ;;
  logs) make_env; shift; compose logs -f --tail 100 "$@" ;;
  reset)
    check_docker; make_env
    printf 'This deletes your account, wallet, statements, cards and reviews on this computer. Type yes: '
    read -r answer
    [ "$answer" = yes ] || { echo "Nothing was deleted."; exit 1; }
    compose down -v
    ;;
  *) usage; [ -z "${1:-}" ] || exit 1 ;;
esac
