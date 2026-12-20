#!/usr/bin/env bash
# A short, readable tour of what FinFlow guarantees, against the demo started by scripts/demo.sh.
#
#   scripts/demo-walkthrough.sh
#
# 1. Create a payment.
# 2. Send the same request again with the same Idempotency-Key: one payment, identical bytes.
# 3. Refund part of it and show the double-entry ledger.
# 4. Run scripts/check-integrity.sh on the whole database.
#
# Uses only the fake demo data. Set WALKTHROUGH_PAUSE=1 to wait a second between steps.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
STATE="${FINFLOW_DEMO_DIR:-${TMPDIR:-/tmp}/finflow-demo}"
STATE="${STATE%/}"
[[ -f "$STATE/demo.env" ]] || { echo "No demo is running. Start one with scripts/demo.sh first." >&2; exit 1; }
# shellcheck disable=SC1091
source "$STATE/demo.env"

PAUSE="${WALKTHROUGH_PAUSE:-0}"
if [[ -t 1 ]]; then B=$'\033[1m'; G=$'\033[32m'; D=$'\033[2m'; R=$'\033[0m'; else B=""; G=""; D=""; R=""; fi
step() { echo; echo "${B}== $* ${R}"; sleep "$PAUSE"; }
note() { echo "${D}$*${R}"; }
ok() { echo "${G}ok${R}  $*"; }
# The few fields worth reading, one per line.
summary() {
  python3 -c '
import json, sys
d = json.load(sys.stdin)
for k in ("id", "amount", "currency", "status", "fraudScore", "createdAt"):
    if k in d: print(f"  {k:<10} {d[k]}")'
}
psql_demo() { docker exec -i "$DEMO_PG_CONTAINER" psql -U finflow -d finflow "$@"; }

KEY="$(python3 -c 'import uuid;print(uuid.uuid4())')"
BODY='{"amount":4900,"currency":"USD","description":"Walkthrough: monthly plan"}'
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

post_payment() { # output prefix
  curl -sS -D "$TMP/$1.headers" -o "$TMP/$1.body" -X POST "$DEMO_API_URL/api/v1/payments" \
    -H "X-API-Key: $DEMO_API_KEY" -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' -d "$BODY"
  head -1 "$TMP/$1.headers" | tr -d '\r'
}

step "1. Create a payment of \$49.00"
note "POST /api/v1/payments   Idempotency-Key: $KEY"
note "$BODY"
post_payment first
summary <"$TMP/first.body"
PAYMENT_ID="$(python3 -c 'import json,sys;print(json.load(sys.stdin)["id"])' <"$TMP/first.body")"

step "2. The reply was lost. The client sends the same request again, with the same key"
post_payment second
summary <"$TMP/second.body"
echo
FIRST_SUM="$(shasum -a 256 <"$TMP/first.body" | cut -c1-16)"
SECOND_SUM="$(shasum -a 256 <"$TMP/second.body" | cut -c1-16)"
echo "first reply   sha256 $FIRST_SUM...  $(wc -c <"$TMP/first.body" | tr -d ' ') bytes"
echo "second reply  sha256 $SECOND_SUM...  $(wc -c <"$TMP/second.body" | tr -d ' ') bytes"
cmp -s "$TMP/first.body" "$TMP/second.body" || { echo "The two replies differ." >&2; exit 1; }
ok "the two replies are identical, byte for byte"
COUNT="$(psql_demo -qAt -c "SELECT count(*) FROM payments WHERE idempotency_key = '$KEY'")"
echo "payments stored for this key: $COUNT"
[[ "$COUNT" == 1 ]] || { echo "Expected exactly one payment." >&2; exit 1; }
ok "one payment, not two"

step "3. Refund \$12.00 of it, then read the ledger"
note "POST /api/v1/payments/$PAYMENT_ID/refund"
curl -sS -X POST "$DEMO_API_URL/api/v1/payments/$PAYMENT_ID/refund" \
  -H "X-API-Key: $DEMO_API_KEY" -H "Idempotency-Key: $(python3 -c 'import uuid;print(uuid.uuid4())')" \
  -H 'Content-Type: application/json' -d '{"amount":1200,"reason":"Walkthrough refund"}' | summary
echo
note "Ledger entries for this payment (every movement is a debit and a credit of equal size):"
psql_demo -c "SELECT account_type AS account, entry_type AS entry, amount AS cents, description
              FROM ledger_entries WHERE payment_id = '$PAYMENT_ID' ORDER BY created_at, entry_type DESC"
STATUS="$(psql_demo -qAt -c "SELECT status FROM payments WHERE id = '$PAYMENT_ID'")"
echo "payment status: $STATUS"

step "4. Check the whole database"
note "scripts/check-integrity.sh $DEMO_PG_CONTAINER"
"$ROOT/scripts/check-integrity.sh" "$DEMO_PG_CONTAINER"
echo
ok "walkthrough finished (demo data only)"
