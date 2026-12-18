#!/usr/bin/env bash
# Runs bench/integrity.sql against a FinFlow database in a Docker container and fails if any count is not 0.
#   scripts/check-integrity.sh [container] [ignore_prefix]
# Defaults: the load-test database (finflow-bench-postgres), nothing ignored.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
container="${1:-finflow-bench-postgres}"
out=$(docker exec -i "$container" psql -U finflow -d finflow -qAt -F, -v "ignore_prefix=${2:-}" <bench/integrity.sql)
echo "duplicate_keys,succeeded_without_two_ledger_entries,succeeded_without_one_debit"
echo "$out"
IFS=, read -r a b c <<<"$out"
[[ "$a" == 0 && "$b" == 0 && "$c" == 0 ]] || { echo "integrity check FAILED" >&2; exit 1; }
echo "integrity check passed"
