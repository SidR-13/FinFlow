# 0005: Limit each merchant's payments in flight, before a connection is taken

## Problem

The velocity rule locks one merchant's payments with `pg_advisory_xact_lock`
([0003](0003-velocity-advisory-lock.md)). A request waiting for that lock already holds a database connection, so one
merchant can take the whole pool and stall every other merchant. Measured with a pool of 10
(`docs/audit/d41/pool-starvation.txt`): with 10 requests waiting on merchant A, merchant B's payment waited as long as
the lock was held, and failed with `500` after 30 s.

## Options

| Option | How it behaves | For | Against |
|---|---|---|---|
| **(a) In-flight limit per merchant, taken before the connection** | At most N payments per merchant may hold a connection. Others wait briefly in memory, then get a retryable error | Waiting costs no connection; short bursts from one merchant still succeed | Per instance, not global; several stuck merchants can still fill the pool |
| (b) `pg_try_advisory_xact_lock` and fail at once | A request that finds the lock taken is rejected | Very little code; no waiter holds a connection for long | Every overlap between two payments of one merchant becomes an error, although each holds the lock only briefly. Each rejected request still takes a connection to find that out |
| (c) Bigger pool | More waiters fit | No code | Only moves the threshold, and each connection costs PostgreSQL memory. Rejected |

## Decision

Option (a), with these parts:

- A semaphore per merchant, 3 permits (`app.payments.max-in-flight-per-merchant`). The lock serialises one merchant's
  payments anyway, so more permits would add waiting connections and no throughput.
- A request waits at most 2 s for a permit (`app.payments.permit-wait`), then gets `429` with `Retry-After: 1`.
- The database lock wait is capped with `lock_timeout` at 3 s (`app.payments.lock-wait`), far below the 30 s
  connection timeout. A request that hits it also gets `429`. The application refuses to start if the lock wait is not
  shorter than the connection timeout.

## Trade-offs and limits

- The limit is per instance. That matches what it protects (each instance's own pool), but two instances let one
  merchant have 6 payments in flight.
- With 3 permits and 10 connections, four merchants stuck at the same moment can still exhaust the pool.
- Requests waiting for a permit occupy a web server thread for up to 2 s.
- A client that sends many parallel payments for one merchant can now see `429`. It should retry with the same
  idempotency key.
- Refunds lock a payment row and are not covered by this limit.

## Evidence

`MerchantFloodTest` failed before the change (`docs/audit/d41/flood-test-before-fix.txt`). The original experiment,
repeated afterwards (`docs/audit/d41/pool-starvation-after.txt`), pool size 10:

| Requests sent for A | Lock held | Merchant B before | Merchant B after | A's requests after |
|---|---|---|---|---|
| 9 | 5 s | 201 in 42 ms | 201 in 50 ms | 429 |
| 10 | 5 s | 201 in 4026 ms | 201 in 17 ms | 429 |
| 30 | 5 s | 201 in 4114 ms | 201 in 37 ms | 429 |
| 10 | 35 s | 500 in 30034 ms | 201 in 18 ms | 429 |

One run of each, on one laptop. A's requests are rejected here because the lock is held longer than the 3 s lock wait.
