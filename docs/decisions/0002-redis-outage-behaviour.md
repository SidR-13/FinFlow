# 0002: Behaviour when Redis is unavailable

Date: 2026-12-16. Status: accepted.

## Limitation
Every payment request failed when Redis was down, including replays of completed keys, despite the claimed
database fallback ([Phase 0, D5](../discrepancies.md)).

## Decision
- **Idempotency:** continue without cache and lock. The unique index on `(merchant_id, idempotency_key)` keeps one
  payment per key, and a losing duplicate returns the committed payment.
- **Rate limit:** fail open (the request is allowed).
- **Client:** reject commands while disconnected. With the fallback alone, two requests took 20267 ms
  ([run 08](../audit/phase2/08-redis-outage-fallback-only.txt)); with rejection, 137 ms
  ([run 09](../audit/phase2/09-redis-outage-green.txt)).

## Alternative considered
Fail closed (reject payments, or return 503). It protects the rate limit but turns a cache outage into a payment
outage.

## Trade-offs
- No rate limiting during a Redis outage.
- Concurrent duplicates do redundant work, and wait on the database instead of getting an immediate 409.
- A Redis that is connected but hanging is not covered by fail-fast: each command still waits up to the 2 s timeout.
- Not tested: reconnection after Redis returns, and several app instances.
