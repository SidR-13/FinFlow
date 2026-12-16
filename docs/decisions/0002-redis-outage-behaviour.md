# 0002: Behaviour when Redis is unavailable

Date: 2026-12-16. Status: accepted.

## Limitation
Every payment request failed when Redis was down, including replays of completed keys, despite the claimed
database fallback ([Phase 0, D5](../discrepancies.md)).

## Decision
- **Idempotency:** continue without cache and lock. The unique index on `(merchant_id, idempotency_key)` keeps one
  payment per key, and a losing duplicate returns the committed payment.
- **Rate limit:** fail open (the request is allowed). This is a deliberate trade-off, accepted by the owner: while
  Redis is down a client can exceed the limit, in exchange for payments not stopping because a cache is down.
- **Timeout:** 250 ms per command, down from 2 s (`REDIS_TIMEOUT` overrides it). With Redis hung, an API-key payment
  took about 10.1 s at 2 s ([run 14](../audit/phase2/14-redis-hang-2s-timeout.txt)); see
  [run 15](../audit/phase2/15-redis-hang-250ms-timeout.txt) for 250 ms.
- **Client:** reject commands while disconnected. With the fallback alone, two requests took 20267 ms
  ([run 08](../audit/phase2/08-redis-outage-fallback-only.txt)); with rejection, 137 ms
  ([run 09](../audit/phase2/09-redis-outage-green.txt)).

## Alternative considered
Fail closed (reject payments, or return 503). It protects the rate limit but turns a cache outage into a payment
outage.

## Trade-offs
- No rate limiting during a Redis outage.
- Concurrent duplicates do redundant work, and wait on the database instead of getting an immediate 409.
- A hung Redis is not covered by fail-fast: each command waits for the timeout.
- A slow but healthy Redis (over 250 ms per command) is treated as unavailable. Payments stay correct, but lose the
  cache, the lock and rate limiting.
- Not tested: reconnection after Redis returns, and several app instances.
