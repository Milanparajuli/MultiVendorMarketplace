#!/usr/bin/env bash
# Ubuntu/macOS: starts every microservice, Postgres, Mailpit, pgAdmin and the frontend in Docker.
# Creates only the platform database (mvm_platform) with the super-admin below; no marketplace. Create marketplaces
# in the platform console. Windows: scripts\start-windows.cmd does the same.
#   scripts/start.sh            build and start (first run takes several minutes)
#   scripts/start.sh --stop     stop everything, keep the data
#   scripts/start.sh --reset    stop and DELETE all data (databases, pgAdmin), then start fresh
set -euo pipefail
cd "$(dirname "$0")/.."

# Local development only. Used when .env is first created; an existing .env keeps its values. The account is
# created on the first start only, when no super-admin exists yet.
SUPER_ADMIN_EMAIL="admin@himalbazaar.local"
SUPER_ADMIN_PASSWORD="SuperAdmin-2026"

FRONTEND_DIR="${FRONTEND_DIR:-../multi-vendor-marketplace-fe}"   # relative to the backend repository
compose=(docker compose -f infra/docker-compose.yml --env-file .env)
if [[ -f "$FRONTEND_DIR/package.json" ]]; then
  compose+=(-f infra/docker-compose.frontend.yml)
  export FRONTEND_DIR="$(cd "$FRONTEND_DIR" && pwd)"
else
  echo "No frontend at $FRONTEND_DIR (set FRONTEND_DIR); starting the backend only." >&2
fi

docker info >/dev/null 2>&1 || { echo "Docker is not running (or this user cannot use it)." >&2; exit 1; }

# Missing keys first: Compose cannot even stop the stack while .env lacks a variable it requires.
BOOTSTRAP_ADMIN_EMAIL="$SUPER_ADMIN_EMAIL" BOOTSTRAP_ADMIN_PASSWORD="$SUPER_ADMIN_PASSWORD" scripts/generate-dev-secrets.sh

case "${1:-}" in
  --stop)  "${compose[@]}" down; exit 0 ;;
  --reset) "${compose[@]}" down -v ;;
  "") ;;
  *) echo "Usage: $0 [--stop|--reset]" >&2; exit 2 ;;
esac

"${compose[@]}" up --build -d

wait_for() {  # wait_for <name> <url>: any HTTP answer counts as up
  local name="$1" url="$2" deadline=$((SECONDS + 600))
  printf 'Waiting for %s ' "$name"
  until curl -s -o /dev/null --max-time 3 "$url"; do
    ((SECONDS < deadline)) || { echo " not up after 10 minutes; see: ${compose[*]} logs"; return 1; }
    printf '.'; sleep 3
  done
  echo " up"
}
wait_for gateway http://localhost:8088/actuator/health
[[ " ${compose[*]} " == *frontend* ]] && wait_for frontend http://localhost:3000

email=$(grep '^BOOTSTRAP_ADMIN_EMAIL=' .env | cut -d= -f2-)
password=$(grep '^BOOTSTRAP_ADMIN_PASSWORD=' .env | cut -d= -f2-)
cat <<INFO

Platform console   http://admin.localhost:3000
  super-admin      $email
  password         $password
API docs           http://localhost:8088/docs
pgAdmin            http://localhost:5050   (server "mvm (local)"; database mvm_platform)
Emails (Mailpit)   http://localhost:8025
A marketplace you create is at http://<slug>.localhost:3000
Stop: scripts/start.sh --stop
INFO
