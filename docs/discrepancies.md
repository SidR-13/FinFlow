# Discrepancies and risks (Phase 0, commit 3e74f06)

"Observed" means a probe reproduced it ([evidence](audit/phase0/)). "Code" means read in the source, not yet run.

## Status after Phase 2

| Finding | Status | Regression test |
|---|---|---|
| D1 over-refund | Fixed | `RefundConcurrencyTest` |
| D2, D3 idempotency commit race | Fixed; duplicates get the payment or 409 | `IdempotencyCommitTest`, `IdempotencyConcurrencyTest` |
| D4 balance ignores refunds | Fixed | `RefundBalanceTest` |
| D5 Redis outage | Fixed | `RedisOutageTest`, `RedisHangTest` |
| D7 velocity race | Fixed | `FraudVelocityTest` |
| D8 amount never rejects | Fixed; velocity alone still only flags | `FraudAmountTest`, `FraudThresholdConfigTest` |
| D9 webhook for blocked payment | Fixed | `FraudWebhookTest`, `WebhookTest` |
| D10 2 h retry unused | Fixed | `WebhookTest` |
| D32 seeded API key | Fixed (`V10`) | `SeedDataTest` |
| D37, D38 lock expiry and ownership | Fixed | `IdempotencyCommitTest` |
| D39 hung Redis | Measured; timeout now 250 ms | `RedisHangTest` |
| D30, D34, D35 | Fixed (`mvnw`, self-contained tests, `dev.sh`) | |
| D6, D11, D12, D14, D16, D18 | README corrected; behaviour unchanged | |
| D13 concurrent duplicate gets 409 | Accepted and documented | |
| D20 same key, different body | Fixed: 422 (`V11`) | `IdempotencyBodyMismatchTest` |

Still open: D15, D17, D19, D21 to D29, D31, D33, D36, D40 to D43, and the behaviour behind D11, D14 and D16.

The tables below describe commit `3e74f06`, before the fixes.

## Critical: money or correctness

| # | Finding | Basis |
|---|---|---|
| D1 | Concurrent refunds over-refund. 20 parallel full refunds of a 5000-cent payment refunded 35000, 35000 and 40000 cents in three trials. No row lock or version on the payment. | Observed (04, P9) |
| D2 | A successful payment can become unreachable by its key. In 2 of 20 bursts the Redis entry held the id of a rolled-back insert, so retries return 404 for the 24 h TTL although the payment and ledger rows exist. Cause: the lock is released and the cache written before the transaction commits. | Observed (05, 06) |
| D3 | Same cause, transient form: duplicates receive 404 while the first request is uncommitted. 314 of 2000 burst requests got 404 (this count includes the two D2 bursts), 198 got 409, 2 got 500, 1486 got 201. | Observed (05) |
| D4 | Refunds do not reduce the balance. Balance stayed 5000 after a full refund: the query reads only REVENUE, refunds post to REFUND and RECEIVABLE. | Observed (04, P8) |
| D5 | Redis down means every payment request fails with 500, including replays of completed keys. There is no database fallback in that case. | Observed (04, P11) |

## Claims that differ from the code

| # | Claim (brief or README) | Code does | Basis |
|---|---|---|---|
| D6 | Velocity tracked in Redis, sliding window | `COUNT` query on PostgreSQL; includes failed payments | Code |
| D7 | Velocity blocks bursts | 7 of 30 simultaneous $60,000 payments succeeded; concurrent requests do not see each other's uncommitted rows | Observed (04, P7) |
| D8 | High-risk payments are blocked | Amount rules max at 55 and velocity at 55, reject needs 80. A single $1,000,000 payment succeeds | Observed (04, P5) |
| D9 | Blocked before any webhook | A `payment.failed` webhook is enqueued for rejected payments | Observed (04, P6) |
| D10 | Five attempts, last retry after 2 h | Dead-letter at the 4th failed attempt; the 120 min delay is unused | Code |
| D11 | 2-thread pool isolates slow endpoints | One scheduled task delivers events one after another; a slow endpoint delays all merchants | Code |
| D12 | Duplicate returns HTTP 200 | Returns 201 | Observed (04, P3) |
| D13 | All concurrent callers get the same outcome (brief C1) | Losers get 409 (or 404, D3) | Observed (05) |
| D14 | Token bucket, 100/min per API key | Fixed one-minute window, per merchant; JWT requests are not limited | Code |
| D15 | Payments authenticate with `X-API-Key` | JWT is also accepted on payment endpoints | Observed (04) |
| D16 | Refund takes `Idempotency-Key` | Header is ignored; a retried partial refund refunds twice | Code |
| D17 | Methods `recordPaymentEntries` / `recordRefundEntries` | `recordPayment` / `recordRefund` | Code |
| D18 | Ledger writes need "a committed payment" | `MANDATORY` only requires that some transaction is open; the database does not enforce balance | Code |
| D19 | `JWT_SECRET` must be base64 | Raw UTF-8 bytes are used | Code |

## Behaviour with no defined contract

| # | Finding | Basis |
|---|---|---|
| D20 | Same key with a different amount returns the original payment, no error | Observed (04, P3) |
| D21 | Missing `Idempotency-Key` or malformed JSON returns 500 | Observed (04, P2) |
| D22 | Missing or invalid auth returns 403, not 401; the frontend logs out only on 401 | Status observed (04, P2); frontend from code |
| D23 | `app.idempotency.ttl-hours` is unused (TTL is hard-coded). `/capture` does nothing | Code |

## Security

| # | Finding | Basis |
|---|---|---|
| D24 | `V9__reseed_data.sql` truncates every table. Any database upgraded from before V9 loses all data | Code |
| D25 | Demo accounts with a public password are seeded by migration into every environment | Code |
| D26 | The app starts with a public default JWT secret when `JWT_SECRET` is unset | Code |
| D27 | Webhook secrets are stored in plaintext; webhook URLs are not validated (SSRF); no timestamp against replay; unsigned if no secret | Code |
| D28 | gitleaks: 1 finding, a truncated example key in README line 286 (judged a false positive). No committed `.env` or local config | Observed (09) |
| D29 | Multiple app instances would each poll and deliver the same webhooks | Code |

## Setup and environment

| # | Finding | Basis |
|---|---|---|
| D30 | `mvnw` is committed without execute permission | Observed (01) |
| D31 | `npm run build` fails: TypeScript error at `DashboardPage.tsx:355`. `npm run dev` works | Observed (03, 10) |
| D32 | Seeded API key never works: stored prefix is 12 chars, lookup uses 16 | Observed (04, P1) |
| D33 | README commands are PowerShell; `test-data.ps1` hard-codes a `D:\` path | Code |
| D34 | The only test is `contextLoads`, and it needs Postgres and Redis already running | Observed (07, 08) |
| D35 | Untracked local `dev.sh`: hard-codes port 8080, and `stop` kills whatever listens there | Code |
| D36 | The brief cites a companion specification (section 4A) that was not found | Observed |

## Found during Phase 2

| # | Finding | Status |
|---|---|---|
| D37 | A duplicate arriving after the 30 s lock expired got 500 | Fixed, `IdempotencyCommitTest` |
| D38 | `releaseLock` did not check ownership, so a request whose lock expired could delete the next holder's lock | Fixed, `IdempotencyCommitTest` |
| D39 | With Redis hung, an API-key payment took about 10.1 s (five commands at 2 s each) | Fixed (250 ms timeout), `RedisHangTest` |
| D40 | The balance adds amounts of all currencies together and labels the result USD | Open |
| D41 | A test request once got no response for 60 s. Cause: VS Code held `127.0.0.1:52457`, macOS let the test server bind the wildcard address on the same port, and the request went to VS Code ([evidence](audit/d41/)) | Fixed: test servers bind to loopback |
| D42 | The seeded demo API key now works, so a key published in the repo gives access to the demo merchant wherever the seed migrations run | Accepted only for a sandbox with fake data; decide with D24 and D25 before deployment |
| D43 | Velocity alone scores at most 55 and only flags; it rejects only together with a flagged amount | Intended (owner decision); documented and tested |
| D44 | Requests waiting on one merchant's velocity lock held pool connections. With 10 waiting, another merchant's payment stalled until the lock freed, and failed with 500 after 30 s ([before](audit/d41/pool-starvation.txt), [after](audit/d41/pool-starvation-after.txt)). Introduced by the D7 fix | Fixed: in-flight limit per merchant and lock timeout ([0005](decisions/0005-per-merchant-in-flight-limit.md)). Limits listed there |
