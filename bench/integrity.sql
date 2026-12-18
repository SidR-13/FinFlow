-- Integrity checks for the payments tables. Every number must be 0.
-- Run with scripts/check-integrity.sh. psql variable ignore_prefix: payments whose idempotency key starts with it are
-- left out of the ledger check (the load test's pre-loaded history has payment rows only, no ledger entries).
\set ON_ERROR_STOP on
SELECT
  -- One merchant and idempotency key must never have produced two payments.
  (SELECT count(*) FROM (
     SELECT 1 FROM payments GROUP BY merchant_id, idempotency_key HAVING count(*) > 1) d) AS duplicate_keys,
  -- A succeeded payment that was never refunded has exactly two ledger entries, a debit and a credit.
  (SELECT count(*) FROM payments p
    WHERE p.status = 'SUCCEEDED'
      AND NOT (:'ignore_prefix' <> '' AND starts_with(p.idempotency_key, :'ignore_prefix'))
      AND (SELECT count(*) FROM ledger_entries l WHERE l.payment_id = p.id) <> 2) AS succeeded_without_two_ledger_entries,
  (SELECT count(*) FROM payments p
    WHERE p.status = 'SUCCEEDED'
      AND NOT (:'ignore_prefix' <> '' AND starts_with(p.idempotency_key, :'ignore_prefix'))
      AND (SELECT count(*) FILTER (WHERE entry_type = 'DEBIT') FROM ledger_entries l WHERE l.payment_id = p.id) <> 1)
      AS succeeded_without_one_debit;
