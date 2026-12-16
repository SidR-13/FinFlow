#!/usr/bin/env bash
# Local dev launcher for FinFlow (macOS). Usage: ./dev.sh [start|stop|status]
# Frontend runs on 5174 (override with FRONTEND_PORT) so it can coexist with other Vite apps on 5173.
# Backend runs on 8080 (override with BACKEND_PORT).
# Only processes started from inside this repo are ever stopped.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FRONTEND_PORT="${FRONTEND_PORT:-5174}"
BACKEND_PORT="${BACKEND_PORT:-8080}"
LOG_DIR="${TMPDIR:-/tmp}/finflow-logs"
mkdir -p "$LOG_DIR"

wait_for() { # name, command, tries
  local name="$1" cmd="$2" tries="${3:-60}"
  for _ in $(seq 1 "$tries"); do
    if eval "$cmd" >/dev/null 2>&1; then echo "  ✓ $name"; return 0; fi
    sleep 2
  done
  echo "  ✗ $name did not come up (see $LOG_DIR)"; return 1
}

listeners() { lsof -nP -t -iTCP:"$1" -sTCP:LISTEN 2>/dev/null || true; }

# True if the process's working directory is inside this repo.
is_ours() {
  local cwd
  cwd="$(lsof -a -p "$1" -d cwd -Fn 2>/dev/null | sed -n 's/^n//p')"
  [[ "$cwd" == "$ROOT"/* ]]
}

# 0 = port is free, 1 = used by FinFlow, 2 = used by something else.
port_state() {
  local pid pids
  pids="$(listeners "$1")"
  [ -z "$pids" ] && return 0
  for pid in $pids; do is_ours "$pid" || return 2; done
  return 1
}

stop_port() {
  local pid
  for pid in $(listeners "$1"); do
    if is_ours "$pid"; then
      kill "$pid" && echo "  stopped pid $pid on :$1"
    else
      echo "  left pid $pid on :$1 running (not started from this repo)"
    fi
  done
}

require_usable() { # port, variable to override it
  local state=0
  port_state "$1" || state=$?
  if [ "$state" = 2 ]; then
    echo "Port $1 is used by another program. Set $2 to a free port, e.g. $2=8081 ./dev.sh" >&2
    exit 1
  fi
}

start() {
  require_usable "$BACKEND_PORT" BACKEND_PORT
  require_usable "$FRONTEND_PORT" FRONTEND_PORT

  echo "Checking Docker..."
  if ! docker info >/dev/null 2>&1; then
    open -a Docker
    wait_for "Docker daemon" "docker info" 60
  fi

  echo "Starting Postgres + Redis..."
  (cd "$ROOT" && docker compose up -d)
  wait_for "Postgres healthy" "[ \"\$(docker inspect -f '{{.State.Health.Status}}' finflow-postgres)\" = healthy ]" 30
  wait_for "Redis healthy" "[ \"\$(docker inspect -f '{{.State.Health.Status}}' finflow-redis)\" = healthy ]" 30

  if [ -n "$(listeners "$BACKEND_PORT")" ]; then
    echo "Backend: already running on port $BACKEND_PORT, skipping"
  else
    echo "Starting backend..."
    export JWT_SECRET="${JWT_SECRET:-$(openssl rand -base64 64 | tr -d '\n')}"
    export CORS_ALLOWED_ORIGIN="http://localhost:$FRONTEND_PORT"
    (cd "$ROOT/finflow-backend" && SERVER_PORT="$BACKEND_PORT" exec nohup ./mvnw -q spring-boot:run >"$LOG_DIR/backend.log" 2>&1 </dev/null) &
    disown
    wait_for "Backend on :$BACKEND_PORT" "lsof -nP -iTCP:$BACKEND_PORT -sTCP:LISTEN" 90
  fi

  if [ -n "$(listeners "$FRONTEND_PORT")" ]; then
    echo "Frontend: already running on port $FRONTEND_PORT, skipping"
  else
    echo "Starting frontend..."
    [ -d "$ROOT/finflow-frontend/node_modules" ] || (cd "$ROOT/finflow-frontend" && npm install)
    (cd "$ROOT/finflow-frontend" && VITE_API_URL="http://localhost:$BACKEND_PORT" exec nohup npm run dev -- --port "$FRONTEND_PORT" --strictPort >"$LOG_DIR/frontend.log" 2>&1 </dev/null) &
    disown
    wait_for "Frontend on :$FRONTEND_PORT" "lsof -nP -iTCP:$FRONTEND_PORT -sTCP:LISTEN" 30
  fi

  echo
  echo "FinFlow: http://localhost:$FRONTEND_PORT  (demo@finflow.dev / password123)"
  echo "API:     http://localhost:$BACKEND_PORT"
  echo "Logs:    $LOG_DIR"
}

stop() {
  echo "Stopping frontend, backend, containers..."
  stop_port "$FRONTEND_PORT"
  stop_port "$BACKEND_PORT"
  (cd "$ROOT" && docker compose stop)
}

status() {
  docker ps --filter name=finflow --format '{{.Names}}: {{.Status}}' 2>/dev/null || true
  for p in "$BACKEND_PORT" "$FRONTEND_PORT"; do
    if lsof -i :"$p" -sTCP:LISTEN >/dev/null 2>&1; then echo "port $p: up"; else echo "port $p: down"; fi
  done
}

case "${1:-start}" in
  start) start ;;
  stop) stop ;;
  status) status ;;
  *) echo "Usage: $0 [start|stop|status]"; exit 1 ;;
esac
