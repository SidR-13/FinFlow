#!/usr/bin/env bash
# Usage (repo root): docs/audit/d41/loop.sh <runs> <mode: native|2cpu> <summary-file>
# Runs the whole suite repeatedly. Nothing is retried: each run is reported as it ends.
# TESTS=<surefire filter> narrows the run to those tests.
# 2cpu: the tests run in a Linux container, and it, PostgreSQL and Redis are all pinned to CPUs 0 and 1.
set -u
runs=$1 mode=$2 summary=$3
root="$(cd "$(dirname "$0")/../../.." && pwd)"
filter=${TESTS:+"-Dtest=$TESTS"}
logs="${LOG_DIR:-$(mktemp -d)}"; mkdir -p "$logs"
m2="${M2_REPO:-$HOME/.m2}"
echo "# $runs runs, mode=$mode, commit $(git -C "$root" rev-parse --short HEAD), tests=${TESTS:-all}, logs in a temporary directory" > "$summary"

if [ "$mode" = 2cpu ]; then
  ( while true; do
      for c in $(docker ps -q --filter label=org.testcontainers=true); do
        docker update --cpuset-cpus 0,1 "$c" >/dev/null 2>&1
      done; sleep 0.3
    done ) &
  watcher=$!; trap 'kill $watcher 2>/dev/null' EXIT
fi

failed=0
for i in $(seq 1 "$runs"); do
  log="$logs/$mode-$i.log" start=$(date +%s)
  if [ "$mode" = 2cpu ]; then
    docker run --rm --cpuset-cpus 0,1 -v /var/run/docker.sock:/var/run/docker.sock \
      -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -v "$root":/repo -v "$m2":/root/.m2 \
      -w /repo/finflow-backend maven:3.9-eclipse-temurin-21 \
      sh -c 'echo "CPUS=$(nproc)"; ./mvnw -B test "$@"' sh $filter >"$log" 2>&1
  else
    (cd "$root/finflow-backend" && ./mvnw -B test $filter) >"$log" 2>&1
  fi
  code=$?; [ $code = 0 ] || failed=$((failed+1))
  totals=$(grep -E '^\[(INFO|WARNING|ERROR)\] Tests run: [0-9]+, F.*Skipped: [0-9]+$' "$log" | tail -1 | sed 's/^\[[A-Z]*\] //')
  echo "run $i exit=$code $(($(date +%s)-start))s $(grep -m1 '^CPUS=' "$log") $totals timeouts=$(grep -c 'DIAG timeout' "$log")" >> "$summary"
done
echo "failed runs: $failed of $runs" >> "$summary"
