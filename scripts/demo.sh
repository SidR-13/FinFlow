#!/usr/bin/env bash
# Starts a self-contained FinFlow demo and loads fake data into it.
#
#   scripts/demo.sh [start|stop|status]      (default: start)
#
# What it does, the same way the README quick start does it:
#   1. PostgreSQL 16 and Redis 7 from docker-compose.yml, under its OWN Compose project (finflow-demo)
#      with its own container names, volumes and ports, so nothing else is touched.
#   2. The backend (built once with Maven, then run as a jar) and the frontend (Vite dev server).
#   3. One fake merchant, a dashboard login, a sandbox API key and about 30 fake payments, a few refunded,
#      one flagged and one rejected by the fraud rules. The payments are created through the API;
#      their dates are then spread over the last two weeks so the dashboard chart has something to show.
#
# Safety:
#   - The database is always a brand-new volume. The V9 migration truncates every table the first time it
#     runs on an unmigrated database, so this script never points the backend at an existing database.
#   - It only ever starts or stops the finflow-demo Compose project and the processes it started itself
#     (their PIDs are in the state directory). It does not look at, stop or reuse any other container.
#   - Ports: it prefers 15432 (Postgres), 16379 (Redis), 18080 (backend) and 15173 (frontend), and takes the
#     next free port if one is busy. Override with DEMO_PG_PORT, DEMO_REDIS_PORT, DEMO_API_PORT, DEMO_WEB_PORT.
#
# Needs Docker with Compose v2, Java 21, Node.js 20+, curl, openssl and python3.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT="finflow-demo"
STATE="${FINFLOW_DEMO_DIR:-${TMPDIR:-/tmp}/finflow-demo}"
STATE="${STATE%/}"
ENV_FILE="$STATE/demo.env"
PG_CONTAINER="finflow-demo-postgres"
REDIS_CONTAINER="finflow-demo-redis"

# Fake credentials. They only exist inside the demo database, which is deleted by "stop".
DEMO_NAME="Demo Store"
DEMO_EMAIL="owner@demo-store.example"
DEMO_PASSWORD="demo-store-pass"

compose() { docker compose -p "$PROJECT" -f "$ROOT/docker-compose.yml" -f "$STATE/compose.override.yml" "$@"; }

port_free() { ! lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; }

pick_port() { # preferred port -> first free port at or above it
  local p="$1"
  while ! port_free "$p"; do p=$((p + 1)); done
  echo "$p"
}

need() { command -v "$1" >/dev/null 2>&1 || { echo "Missing requirement: $1" >&2; exit 1; }; }

wait_for() { # name, command, tries (2 s apart)
  local name="$1" cmd="$2" tries="${3:-60}"
  for _ in $(seq 1 "$tries"); do
    if eval "$cmd" >/dev/null 2>&1; then echo "  ok  $name"; return 0; fi
    sleep 2
  done
  echo "  FAILED  $name did not come up (logs: $STATE)" >&2
  return 1
}

psql_demo() { docker exec -i "$PG_CONTAINER" psql -U finflow -d finflow -qAt -v ON_ERROR_STOP=1 "$@"; }

json_get() { python3 -c 'import json,sys; print(json.load(sys.stdin)[sys.argv[1]])' "$1"; }

stop_pid_file() { # only a PID this script recorded, and only if it is still the process we started
  local f="$1" pid
  [[ -f "$f" ]] || return 0
  pid="$(cat "$f")"
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null || true
    for _ in 1 2 3 4 5 6 7 8 9 10; do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
    kill -9 "$pid" 2>/dev/null || true
  fi
  rm -f "$f"
}

do_stop() {
  stop_pid_file "$STATE/frontend.pid"
  stop_pid_file "$STATE/backend.pid"
  if [[ -f "$STATE/compose.override.yml" ]]; then
    compose down -v --remove-orphans >/dev/null 2>&1 || true
  fi
  rm -f "$ENV_FILE"
  echo "Demo stopped. Its containers, volumes and processes are gone; the logs are in $STATE."
}

do_status() {
  if [[ -f "$ENV_FILE" ]]; then
    # shellcheck disable=SC1090
    source "$ENV_FILE"
    echo "Demo state: $STATE"
    echo "  Dashboard  $DEMO_WEB_URL"
    echo "  API        $DEMO_API_URL"
    for f in backend frontend; do
      if [[ -f "$STATE/$f.pid" ]] && kill -0 "$(cat "$STATE/$f.pid")" 2>/dev/null; then echo "  $f: running"; else echo "  $f: not running"; fi
    done
  else
    echo "No demo is running (no $ENV_FILE)."
  fi
}

# One payment through the API. Prints the payment id.
create_payment() { # amount_cents currency description
  local body
  body=$(curl -sS -X POST "$DEMO_API_URL/api/v1/payments" \
    -H "X-API-Key: $DEMO_API_KEY" -H "Idempotency-Key: $(python3 -c 'import uuid;print(uuid.uuid4())')" \
    -H 'Content-Type: application/json' \
    -d "{\"amount\":$1,\"currency\":\"$2\",\"description\":\"$3\"}")
  printf '%s' "$body" | json_get id
}

do_start() {
  need docker; need java; need node; need npm; need curl; need openssl; need python3; need lsof
  docker info >/dev/null 2>&1 || { echo "Docker is not running." >&2; exit 1; }
  if [[ -f "$ENV_FILE" ]]; then
    echo "A demo is already recorded in $STATE. Run '$0 status' or '$0 stop' first." >&2
    exit 1
  fi
  mkdir -p "$STATE"
  chmod 700 "$STATE"

  local pg redis api web
  pg="$(pick_port "${DEMO_PG_PORT:-15432}")"
  redis="$(pick_port "${DEMO_REDIS_PORT:-16379}")"
  api="$(pick_port "${DEMO_API_PORT:-18080}")"
  web="$(pick_port "${DEMO_WEB_PORT:-15173}")"
  [[ "$web" != "$api" ]] || web="$(pick_port $((api + 1)))"

  cat >"$STATE/compose.override.yml" <<EOF
services:
  postgres:
    container_name: $PG_CONTAINER
    ports: !override
      - "127.0.0.1:$pg:5432"
  redis:
    container_name: $REDIS_CONTAINER
    ports: !override
      - "127.0.0.1:$redis:6379"
EOF

  echo "1/5  Starting PostgreSQL and Redis (Compose project $PROJECT; ports $pg and $redis)"
  compose up -d --wait postgres redis >"$STATE/compose.log" 2>&1 || { cat "$STATE/compose.log" >&2; exit 1; }

  echo "2/5  Building and starting the backend on port $api (the first build takes a minute or two)"
  (cd "$ROOT/finflow-backend" && ./mvnw -B -q -DskipTests package >"$STATE/build.log" 2>&1) \
    || { tail -20 "$STATE/build.log" >&2; exit 1; }
  local jar
  jar="$(ls "$ROOT"/finflow-backend/target/*.jar | grep -v -- '-plain' | head -1)"
  DB_URL="jdbc:postgresql://localhost:$pg/finflow" DB_USERNAME=finflow DB_PASSWORD=finflow \
    REDIS_HOST=localhost REDIS_PORT="$redis" JWT_SECRET="$(openssl rand -base64 32)" \
    SERVER_PORT="$api" CORS_ALLOWED_ORIGIN="http://localhost:$web" \
    nohup java -jar "$jar" </dev/null >"$STATE/backend.log" 2>&1 &
  echo $! >"$STATE/backend.pid"
  wait_for "backend answers" "curl -s -o /dev/null -w '%{http_code}' http://localhost:$api/api/auth/login -X POST -H 'Content-Type: application/json' -d '{}' | grep -q 400" 60

  echo "3/5  Starting the frontend on port $web"
  [[ -d "$ROOT/finflow-frontend/node_modules" ]] || (cd "$ROOT/finflow-frontend" && npm ci >"$STATE/npm.log" 2>&1)
  # Run vite directly (not through npx) so the recorded PID is the dev server itself.
  # The cd is separate from the background command, so $! is the server's PID, not a wrapper shell's.
  (
    cd "$ROOT/finflow-frontend"
    VITE_API_URL="http://localhost:$api" nohup ./node_modules/.bin/vite --port "$web" --strictPort \
      --host localhost </dev/null >"$STATE/frontend.log" 2>&1 &
    echo $! >"$STATE/frontend.pid"
  )
  wait_for "frontend answers" "curl -s -o /dev/null http://localhost:$web/" 30

  cat >"$ENV_FILE" <<EOF
DEMO_API_URL=http://localhost:$api
DEMO_WEB_URL=http://localhost:$web
DEMO_PG_CONTAINER=$PG_CONTAINER
DEMO_REDIS_CONTAINER=$REDIS_CONTAINER
DEMO_EMAIL=$DEMO_EMAIL
DEMO_PASSWORD=$DEMO_PASSWORD
EOF
  chmod 600 "$ENV_FILE"
  # shellcheck disable=SC1090
  source "$ENV_FILE"

  echo "4/5  Creating the fake merchant, the dashboard login and a sandbox API key"
  local token
  token=$(curl -sS -X POST "$DEMO_API_URL/api/auth/register" -H 'Content-Type: application/json' \
    -d "{\"name\":\"$DEMO_NAME\",\"email\":\"$DEMO_EMAIL\",\"password\":\"$DEMO_PASSWORD\"}" | json_get token)
  DEMO_API_KEY=$(curl -sS -X POST "$DEMO_API_URL/api/v1/keys" -H "Authorization: Bearer $token" | json_get apiKey)
  echo "DEMO_API_KEY=$DEMO_API_KEY" >>"$ENV_FILE"

  echo "5/5  Creating fake payments (dates are spread over the last two weeks)"
  # description | cents | currency | days ago | refund in cents (0 = none)
  local rows=(
    "Coffee subscription|4500|USD|13|0"
    "Design software licence|29900|USD|13|0"
    "Cloud hosting|120000|USD|12|0"
    "Domain renewal|8999|USD|12|8999"
    "Consulting retainer|250000|USD|11|0"
    "Marketing tools|45000|USD|11|0"
    "EU vendor payment|7500|EUR|10|0"
    "Hardware purchase|320000|USD|10|0"
    "SaaS subscription|19900|USD|9|0"
    "UK contractor payment|89900|GBP|9|0"
    "Team lunch|18000|USD|8|0"
    "Enterprise licence|1200000|USD|8|50000"
    "Office supplies|32000|USD|7|0"
    "Accounting software|65000|USD|7|0"
    "Annual support contract|850000|USD|6|0"
    "Legal services|450000|USD|6|0"
    "Coffee subscription|4500|USD|5|0"
    "Training workshop|75000|USD|5|0"
    "Infrastructure upgrade|1500000|USD|4|0"
    "Stationery|12000|USD|4|0"
    "Equipment lease|980000|USD|3|0"
    "Conference tickets|54000|EUR|3|0"
    "Real estate deposit|6000000|USD|3|0"
    "Photography|38000|USD|2|0"
    "Security audit|420000|USD|2|20000"
    "Newsletter tool|2900|USD|1|0"
    "Catering|16500|USD|1|0"
    "Taxi account|8800|GBP|0|0"
    "Domain registration|1500|USD|0|0"
    "Team lunch|21000|USD|0|0"
  )
  local row desc cents cur days refund id
  for row in "${rows[@]}"; do
    IFS='|' read -r desc cents cur days refund <<<"$row"
    id=$(create_payment "$cents" "$cur" "$desc")
    # Spread the fake payments over time. This touches only the demo database's own rows.
    psql_demo -c "UPDATE payments SET created_at = now() - interval '$days days' - (random() * interval '8 hours'), updated_at = created_at WHERE id = '$id'; \
      UPDATE ledger_entries SET created_at = (SELECT created_at FROM payments WHERE id = '$id') WHERE payment_id = '$id';" >/dev/null
    if [[ "$refund" != 0 ]]; then
      curl -sS -o /dev/null -X POST "$DEMO_API_URL/api/v1/payments/$id/refund" \
        -H "X-API-Key: $DEMO_API_KEY" -H "Idempotency-Key: $(python3 -c 'import uuid;print(uuid.uuid4())')" \
        -H 'Content-Type: application/json' -d "{\"amount\":$refund,\"reason\":\"Fake demo refund\"}"
      # The refund happened a day after the payment.
      psql_demo -c "UPDATE refunds SET created_at = (SELECT created_at FROM payments WHERE id = '$id') + interval '1 day' WHERE payment_id = '$id'; \
        UPDATE ledger_entries SET created_at = (SELECT created_at FROM payments WHERE id = '$id') + interval '1 day' \
          WHERE payment_id = '$id' AND description IN ('Refund issued', 'Receivable reversed'); \
        UPDATE payments SET updated_at = created_at + interval '1 day' WHERE id = '$id'" >/dev/null
    fi
  done

  cat <<EOF

FinFlow demo is running. Everything in it is fake.

  Dashboard   $DEMO_WEB_URL
  Login       $DEMO_EMAIL
  Password    $DEMO_PASSWORD
  API         $DEMO_API_URL
  API key     $DEMO_API_KEY   (demo key, fake data only; send it as X-API-Key)
  Database    container $PG_CONTAINER, port $pg (user finflow)

Next:
  scripts/demo-walkthrough.sh     idempotent retry, a refund and the integrity check, step by step
  scripts/demo.sh stop            remove the demo (containers, volumes, processes)

Logs and state: $STATE
(The V9 migration also seeds two older demo accounts into every fresh database; this demo does not use them.)
EOF
}

case "${1:-start}" in
  start) do_start ;;
  stop) do_stop ;;
  status) do_status ;;
  *) echo "Usage: $0 [start|stop|status]" >&2; exit 2 ;;
esac
