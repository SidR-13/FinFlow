# FinFlow

[![CI](https://github.com/SidR-13/FinFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/SidR-13/FinFlow/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](#license)
![Java 21](https://img.shields.io/badge/Java-21-orange.svg)
![Spring Boot 3.5.16](https://img.shields.io/badge/Spring%20Boot-3.5.16-6db33f.svg)

**A payment API with idempotency keys and a double-entry ledger, written so that each of its claims has a test or a measurement you can run.**

![Signing in to the FinFlow dashboard, the payment chart, the payments list and one payment's ledger entries, recorded on the demo with fake data](docs/media/dashboard.gif)

## What this project demonstrates

1. **A payment request that is safe to repeat.** Redis cache, a lock and a database unique index guard each idempotency key. Simultaneous duplicates were sent at one running application and no key produced more than one payment. [Evidence](#idempotency-under-simultaneous-duplicates)
2. **Real bugs, found with a failing test first.** A lost-payment race, over-refunds, Redis outage handling, a velocity-rule race, and a timestamp difference between a first response and its replay. Each has a regression test whose failing run is saved. [Bugs table](#bugs-found-and-fixed)
3. **A performance fix led by a profile.** Checking an API key with bcrypt took 51.3 ms and was on the stack in 98.6% of CPU samples; a successful check is now remembered for 10 minutes. [Before and after](#results-one-laptop-one-application-instance)
4. **A ledger that is checked, not assumed.** A committed SQL query and a script check every payment for duplicate keys and for exactly two ledger entries, after each load run. [Integrity](#ledger-integrity-under-load)
5. **Tests and CI.** Backend and frontend tests run on every push, with a secret scan of the whole history, a dependency scan, and a Node 20, 22 and 26 build matrix; browser checks are run by hand. [Tests and CI](#tests-and-ci)
6. **Webhooks that are signed, retried and dead-lettered**, delivered at least once, with a delivery ID that stays the same across attempts. [Webhook delivery](#webhook-delivery)

All load and duplicate-request runs used one laptop and one application instance. Limits and what has not been done are listed under [Known limitations](#known-limitations) and [Future work](#future-work).

---

## Try it

Runs on your machine only (there is no hosted demo). Needs Docker, Java 21 and Node.js 20 or later.

```bash
scripts/demo.sh              # starts PostgreSQL, Redis, the backend and the frontend, and loads fake data
scripts/demo-walkthrough.sh  # a payment, the same request again, a refund, then the integrity check
scripts/demo.sh stop         # removes the demo's containers, volumes and processes
```

`demo.sh` prints the dashboard address, a login and an API key. All of it is fake: one made-up merchant and about 30 made-up payments, created through the API and then dated over the last two weeks so the chart has something to show. The demo uses its own Compose project (`finflow-demo`) and its own ports (15432, 16379, 18080 and 15173, or the next free ones), and it stops only what it started. Every demo starts from a new, empty database. That matters because the V9 migration empties every table the first time it runs on a database; the demo never uses an existing one. The GIFs on this page were recorded from this demo.

---

## A duplicate payment request

A client that times out cannot know whether its payment was made, so it sends the same request again with the same `Idempotency-Key`. This is what the server does with the second request.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant A as FinFlow API
    participant R as Redis
    participant D as PostgreSQL

    C->>A: POST /payments (Idempotency-Key K), first request
    A->>R: GET idempotency:{merchant}:K
    R-->>A: not found
    A->>R: SET lock:K NX, 30 s
    R-->>A: lock taken
    A->>D: BEGIN, look up (merchant, K), insert payment and 2 ledger entries, COMMIT
    A->>R: SET idempotency:{merchant}:K = payment id, 24 h
    A->>R: release lock (only if it is still ours)
    A-->>C: 201 payment

    Note over C,A: the answer is lost, or the client times out
    C->>A: POST /payments (Idempotency-Key K), same request again
    A->>R: GET idempotency:{merchant}:K
    R-->>A: payment id
    A->>D: read that payment
    A-->>C: 201, same payment, same body

    Note over A,D: if the second request arrives while the first is running
    C->>A: same request, at the same moment
    A->>R: SET lock:K NX
    R-->>A: lock is held
    A-->>C: 409 Conflict, Retry-After: 1

    Note over A,D: if Redis is down, or the lock has expired
    A->>D: insert hits the unique index on (merchant_id, idempotency_key)
    D-->>A: duplicate key, transaction rolled back
    A->>D: read the payment that committed
    A-->>C: 201, same payment
```

The same key with a different body gets `422 IDEMPOTENCY_KEY_REUSED`. The cache and the lock are written after the commit, not before; getting that order wrong was one of the bugs below.

The same exchange on the demo, from `scripts/demo-walkthrough.sh`: the repeated request returns identical bytes, only one payment is stored, and the integrity check passes.

![Terminal recording of scripts/demo-walkthrough.sh: create a payment, repeat it with the same Idempotency-Key, refund part of it, run the integrity check](docs/media/terminal-walkthrough.gif)

---

## Architecture

```
Frontend (React 18 + TypeScript + Vite)
        │
        │  REST (JWT or X-API-Key)
        ▼
Backend (Spring Boot 3.5 / Java 21)
  ├── JWT Auth Filter          (Bearer token: dashboard users)
  ├── API Key Auth Filter      (X-API-Key header: merchant integrations)
  ├── Rate Limit Service       (Redis fixed window, 100 requests a minute per merchant, API-key requests only)
  ├── Payment Service          (idempotency guard + state machine)
  ├── Fraud Service            (rule-based scoring, runs before authorization)
  ├── Ledger Service           (double-entry, PROPAGATION.MANDATORY)
  ├── Webhook Service          (HMAC-SHA256 signatures + retry scheduler)
  ├── Refund Service           (partial and full refunds with ledger entries)
  └── SSE Metrics Stream       (live dashboard counters over Server-Sent Events)
        │
        ├── PostgreSQL 16      (transactions, Flyway-managed schema)
        └── Redis 7            (idempotency cache, in-flight locks, rate limiting)
```

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5.16, Spring Security (JWT and API-key filters), Spring Data JPA, Maven |
| Data | PostgreSQL 16 with Flyway migrations (V1, V8 to V12), Redis 7 |
| Frontend | React 18, TypeScript, Vite, Tailwind CSS, shadcn/ui, Recharts, Zustand, Axios |
| Tests | JUnit 5 with Testcontainers, Playwright, k6 |
| Infrastructure | Docker Compose for the local database and cache, GitHub Actions |

All amounts are stored as integer cents. The currency is any three-letter uppercase code (the demo data uses USD, EUR and GBP); nothing converts between currencies, so the balance adds them together (see [Known limitations](#known-limitations)).

---

## How it works

### Idempotency

The guard is keyed on `idempotency:{merchantId}:{clientKey}` with a 24-hour TTL.

- **Layer 1, Redis cache.** The cache holds the payment ID, not the response. A hit reads that payment and returns it: no new work, no side effects.
- **Layer 2, in-flight lock.** On a miss the service takes `SET NX` with a 30-second TTL. The lock holds a token unique to the request and is released by an atomic compare-and-delete, so a request that outlived the TTL cannot release the next holder's lock. A duplicate that arrives meanwhile gets `409 Conflict` with `Retry-After: 1`.
- **Layer 3, database.** The service looks for an existing payment before writing. A unique index on `(merchant_id, idempotency_key)` is the final guarantee: if two requests do reach the insert (lock expired, or Redis down), one commits and the other returns the committed payment.

Once the first request has completed, every retry returns the same payment, with the same bytes. A request that failed and rolled back can be retried with the same key.

**Redis outage (deliberate trade-off).** Payments continue from the database alone ([`RedisOutageTest`](finflow-backend/src/test/java/com/finflow/RedisOutageTest.java)). Rate limiting **fails open**: while Redis is down, requests are not limited. That second part is in the code (`RateLimitService`) but no test stops Redis and checks it. See [decision 0002](docs/decisions/0002-redis-outage-behaviour.md).

### Double-entry ledger

Every movement of money creates exactly two ledger entries, a debit and a credit, in the same database transaction. A successful payment: `DEBIT RECEIVABLE`, `CREDIT REVENUE`. A refund: `DEBIT REFUND`, `CREDIT RECEIVABLE`. Failed payments create no entries. Concurrent refunds of one payment are serialised, so they cannot exceed the amount charged.

`LedgerService.recordPayment` and `recordRefund` use `Propagation.MANDATORY`: they throw if called outside a transaction, so a ledger write always belongs to its caller's transaction and rolls back with it. This does not make the database enforce that debits equal credits; the integrity query below checks that after the fact.

### Fraud rules

**This is a rule-based demo, not a fraud model.** It has a few fixed rules and no learning, device, geography or history signals. Scoring runs before the payment is authorized.

| Rule | Condition | Points |
|---|---|---|
| HIGH_AMOUNT | Amount at or above the flag threshold ($10,000) | +30 |
| VERY_HIGH_AMOUNT | Amount at or above the reject threshold ($50,000) | +25, and the score is raised to at least 80 |
| VELOCITY_EXCEEDED | 5 or more payments by the merchant in the last 60 seconds | +35 |
| VELOCITY_VERY_HIGH | 10 or more in the last 60 seconds | +20 |

Scores are capped at 100. A score of 80 or above rejects the payment: it becomes `FAILED`, with no ledger entries. Velocity alone scores at most 55, so it only flags. Both amount thresholds are configurable (`FRAUD_FLAG_AMOUNT_CENTS`, `FRAUD_REJECT_AMOUNT_CENTS`).

Velocity is counted per merchant over 60 seconds with a `COUNT` query on PostgreSQL. A per-merchant advisory lock makes simultaneous payments see each other ([decision 0003](docs/decisions/0003-velocity-advisory-lock.md)). Each instance lets one merchant have 3 payments in flight; a request that cannot get a slot within 2 s, or the lock within 3 s, gets `429 MERCHANT_BUSY` with `Retry-After: 1` and can be retried with the same key ([decision 0005](docs/decisions/0005-per-merchant-in-flight-limit.md)).

### How requests are authenticated

JWT Bearer tokens serve the dashboard; API keys (`X-API-Key`) serve merchant servers. Payment endpoints accept either, and both produce the same principal, a merchant UUID. The per-minute rate limit applies to API keys only (see [Known limitations](#known-limitations)).

API keys look like `pk_live_` followed by 32 random characters. The first 16 characters are stored in plaintext as a lookup prefix, and the whole key is stored only as a bcrypt hash. A successful bcrypt check is remembered in memory for 10 minutes; the key and its `active` flag are still read from the database on every request, so a revoked key is rejected at once ([decision 0012](docs/decisions/0012-api-key-verification-cost.md)).

### Payment state machine

```
PENDING → PROCESSING → SUCCEEDED ──→ REFUNDED
                    ↘ FAILED       ↘ PARTIALLY_REFUNDED
```

The `PaymentStatus` enum owns the rules through `canTransitionTo()`. An invalid transition throws `InvalidPaymentStateException`. This is enforced in the code; no test tries an invalid transition.

### Webhook delivery

Events are signed with HMAC-SHA256 (`X-Finflow-Signature`) and sent to the merchant's URL by a scheduled task. A failed delivery is retried with a growing delay:

| Attempt | Delay |
|---|---|
| 1 | Immediate |
| 2 | 1 minute |
| 3 | 5 minutes |
| 4 | 30 minutes |
| 5 | 2 hours, then `DEAD_LETTER` |

- **At least once, not exactly once.** An instance that dies before saving the outcome leaves the event to be sent again. Every attempt for one event, including a manual retry, carries the same ID in `X-FinFlow-Delivery`, so a receiver can ignore an ID it has already processed.
- **Claimed before sending.** Each event is claimed first, so two instances, or a manual retry during a delivery, do not send it at the same time ([decision 0010](docs/decisions/0010-claim-webhook-events.md)). Before this fix both cases sent the event twice: [raw output](docs/audit/phase4/webhook-double-delivery-before.txt). The tests (`WebhookDoubleDeliveryTest`) start two application contexts in one test process against one database.
- **5 s limit per attempt.** An attempt that gets no answer within 5 s counts as failed. Before the fix a slow endpoint that kept sending bytes held an attempt for 20.1 s, because the read timeout restarted on every read: [raw output](docs/audit/phase4/webhook-slow-endpoint-before.txt).
- **Dead letters stay visible** in the dashboard. A merchant with no webhook URL has events marked `DELIVERED` at once, so the queue does not grow without bound (in the code; no test covers this case).
- Events are sent one at a time, so a slow endpoint delays other deliveries (see [Known limitations](#known-limitations)).

---

## Bugs found and fixed

Each bug was reproduced first. The failing run and the passing run of the test are saved in [docs/audit](docs/audit), so the test is known to fail without the fix. Descriptions and the open items are in [docs/discrepancies.md](docs/discrepancies.md).

| Symptom | Cause | Fix | Test that guards it | Failing run |
|---|---|---|---|---|
| **Lost payment.** In 2 of 20 bursts of 100 identical requests, retries got 404 for the 24 h cache lifetime although the payment existed. 314 of 2,000 requests got 404. | The lock was released and the cache written before the transaction committed, so the cache could hold the ID of a payment that was rolled back. | Write the cache and release the lock only after commit; on a unique-index conflict return the payment that committed. | `IdempotencyCommitTest`, `IdempotencyConcurrencyTest` (20 repeats of 100 simultaneous requests) | [before](docs/audit/phase0/05-burst-20x100.txt), [red](docs/audit/phase2/03-commit-race-red.txt), [green](docs/audit/phase2/04-commit-race-green.txt) |
| **Over-refund.** 20 concurrent full refunds of one 5,000-cent payment refunded 35,000, 35,000 and 40,000 cents in three trials. | No lock on the payment row, so each refund read a stale refunded total. | Lock the payment row before reading the refunded total. | `RefundConcurrencyTest` | [the three trials](docs/audit/phase0/04-probes.txt), [red](docs/audit/phase2/01-over-refund-red.txt), [green](docs/audit/phase2/02-over-refund-green.txt) |
| **Redis outage.** With Redis stopped every payment request returned 500, including replays. With Redis hung, a request took 10,106 ms. | No database fallback; Redis commands waited 2 s each. | Fall back to the database; 250 ms command timeout. A hung Redis still adds delay: a replay took 1,354 ms after the fix. | `RedisOutageTest`, `RedisHangTest` | [red](docs/audit/phase2/07-redis-outage-red.txt), [green](docs/audit/phase2/09-redis-outage-green.txt), [hang](docs/audit/phase2/14-redis-hang-2s-timeout.txt), [hang after](docs/audit/phase2/15-redis-hang-250ms-timeout.txt) |
| **Velocity rule bypassed.** 30 simultaneous $10,000 payments let up to 15 through where the rule allows 10. | Simultaneous payments could not see each other's uncommitted rows. | A per-merchant advisory lock ([0003](docs/decisions/0003-velocity-advisory-lock.md)). | `FraudVelocityTest` | [red](docs/audit/phase2/22-velocity-race-red.txt), [green](docs/audit/phase2/23-velocity-race-green.txt) |
| **Replay differs from the first response.** With a fixed clock, the first response showed a time as `…30.123456789Z` and the replay `…30.123457Z`. | The first response is built from the object in memory (nanoseconds); a replay is read from PostgreSQL, which keeps microseconds. | All stored and returned times come from one clock that truncates to microseconds. | `TimestampPrecisionTest` (byte-for-byte comparison, fixed clock with nanoseconds), `IdempotencyContractTest` | [red](docs/audit/phase4/timestamp-precision-before.txt) (5 of 5 tests failed on this laptop before the fix) |
| **Webhook sent twice.** Two instances, or a manual retry during a delivery, sent one event twice. | Nothing marked an event as being delivered. | Claim the event before sending ([0010](docs/decisions/0010-claim-webhook-events.md)). | `WebhookDoubleDeliveryTest` | [before](docs/audit/phase4/webhook-double-delivery-before.txt) |
| **Slow webhook endpoint held a worker for 20.1 s** despite a 5 s timeout. | The read timeout restarts on every read. | One timeout for the whole call. | `WebhookTest` | [before](docs/audit/phase4/webhook-slow-endpoint-before.txt) |
| **Refunds did not reduce the balance.** The balance stayed 5,000 after a full refund. | The balance query read only `REVENUE` entries. | Balance includes refunds. | `RefundBalanceTest` | [red](docs/audit/phase2/16-refund-balance-red.txt), [green](docs/audit/phase2/17-refund-balance-green.txt) |
| **No payment was ever rejected for its amount.** A single $1,000,000 payment succeeded with a score of 55. | The amount rules could add up to at most 55; rejection needs 80. | `VERY_HIGH_AMOUNT` raises the score to at least 80. | `FraudAmountTest`, `FraudThresholdConfigTest` | [red](docs/audit/phase2/20-amount-threshold-red.txt), [green](docs/audit/phase2/21-amount-threshold-green.txt) |
| **Same key, different amount** returned the original payment with no error. | The request body was not compared. | `422 IDEMPOTENCY_KEY_REUSED` ([V11](finflow-backend/src/main/resources/db/migration/V11__add_payment_request_hash.sql)). | `IdempotencyBodyMismatchTest` | [red](docs/audit/phase2/31-body-mismatch-red.txt), [green](docs/audit/phase2/32-body-mismatch-green.txt) |
| **The seeded demo API key never worked.** | The stored prefix was 12 characters, the lookup used 16. | [V10](finflow-backend/src/main/resources/db/migration/V10__fix_demo_api_key_prefix.sql). | `SeedDataTest` | [red](docs/audit/phase2/26-seeded-key-red.txt), [green](docs/audit/phase2/27-seeded-key-green.txt) |
| **One merchant could starve the pool.** With 10 requests waiting on one merchant's lock, another merchant's payment stalled until the lock freed and failed with 500 after 30 s. | Waiting requests each held one of the 10 database connections. | A per-merchant in-flight limit and a lock timeout ([0005](docs/decisions/0005-per-merchant-in-flight-limit.md)). | `MerchantFloodTest` | [before](docs/audit/d41/pool-starvation.txt), [after](docs/audit/d41/pool-starvation-after.txt) |

To check that the tests can fail at all, [five deliberate breaks](docs/audit/phase2/29-mutations.txt) of the code (ledger writes outside a transaction, API key hash not checked, rate limit never applied, signature ignoring the secret, all endpoints public) were each caught by a test.

---

## Results: one laptop, one application instance

**These are laptop results, not production numbers.** k6, the application, PostgreSQL and Redis shared one Apple M5 laptop (10 CPUs, 16 GiB), so each run is limited by the machine as well as by FinFlow. Read the two columns against each other, not as capacity. Every run, the environment and the raw files are in [bench/results](bench/results); the harness is [bench/run.py](bench/run.py) with [bench/load.js](bench/load.js), chosen in [decision 0011](docs/decisions/0011-load-testing-with-k6.md). Each case ran 3 times (median, with min to max in brackets); no measured run was dropped. The harness also runs two warm-up runs (one with API keys, one with tokens) before the first measured one and discards them.

### Idempotency under simultaneous duplicates

[bench/results/2026-12-18-duplicates](bench/results/2026-12-18-duplicates): 10 or 100 identical requests per key sent at the same moment, with API keys and with dashboard tokens, 3 runs of each of 4 cases (12 runs, 9,518 payment rows created).

- **In all 12 runs no key had more than one payment row in the database.**
- In the three cases where every response arrived, each key that got a 201 got the same body in every 201, with no 429 and no 5xx.
- **The fourth case is not fully verified.** With 100 copies per key and dashboard tokens, about 73% of requests got no HTTP response, so only about a quarter of its keys had their response bodies checked. The loss is unexplained and not investigated. See [that README](bench/results/2026-12-18-duplicates/README.md).
- Before the fixes, the same kind of burst (20 bursts of 100 requests) produced the 404 results in the bugs table above.

### API-key cost: profile, fix, before and after

A first load test showed API-key payments at a median of 60.5 to 72.3 ms (25 to 100 requests a second) and only 133.3 completed a second when 200 were asked for, while the same payment code with a dashboard token took about 4 ms. A profile found the cause:

- **bcrypt at strength 10 takes a median 51.3 ms per check** ([timing](bench/results/2026-12-17-profile/bcrypt-timing.txt)); strength 12 takes 204.95 ms, so lowering the strength was rejected because it weakens the key hashing.
- **98.6% of CPU samples** (15,274 of 15,497) at 50 requests a second had bcrypt on the stack; creating the payment itself was 0.3% ([JFR summary](bench/results/2026-12-17-profile/jfr-summary-api-key-50rps.txt)).
- **The fix:** a successful check is remembered for 10 minutes; the key and its `active` flag are still read on every request, so revocation is immediate ([decision 0012](docs/decisions/0012-api-key-verification-cost.md) lists the alternatives).

Creating payments with API keys, 45 s measured after a 15 s warm-up. [Before](bench/results/2026-12-17-laptop) is 72 runs, [after](bench/results/2026-12-17-after) is 30 runs:

| Case | Asked /s | Before: completed /s, p50, p99 | After: completed /s, p50, p99 |
|---|---|---|---|
| 20 merchants, 20 distinct keys | 100 | 100, 72 ms, 92 ms (89 to 796) | 100, 5.7 ms, 9.1 ms |
| 20 merchants, 20 distinct keys | 200 | **saturated**: 133, 3.0 s, 3.9 s | 200, 4.9 ms, 9.8 ms |
| 20 merchants, 20 distinct keys | 400 | not run | 400, 5.9 ms, 12.4 ms |
| 20 merchants, 20 distinct keys | 800 | not run | 800 (799 to 800), 10.5 ms, 31.5 ms (24 to 290) |
| 1 merchant, 1 key | 200 | **saturated**: 126, 3.3 s, 3.5 s | 200, 6.6 ms, 13.1 ms |
| 1 merchant, 1 key | 400 | not run | **saturated**: 351 (345 to 371), 3.8 s, 7.2 s |
| 50 merchants, 50 distinct keys | 400 | not run | 400, 5.7 ms, 12.2 ms |

"Saturated" marks where the setup could no longer keep up with the rate asked for. It is where this laptop stopped, not a throughput target. "Before" at 100 a second has a p99 range of 89 to 796 ms because one of three runs was slow; five more runs of that case did not repeat it ([results](bench/results/2026-12-18-a-unique-100-more)), and the slow run is unexplained.

**Cold path.** Every key is checked with bcrypt once, so the first request with each key after a start (or after 10 minutes unused) still costs about 50 ms more. The runs used 20, 1 and 50 distinct keys, and a 15 s warm-up at the same rate used each key before measuring began, so the cold cost is not in these numbers.

### Ledger integrity under load

After each run the harness runs [bench/integrity.sql](bench/integrity.sql) against the load-test database. It counts (merchant, idempotency key) pairs with more than one payment, succeeded payments without exactly two ledger entries, and succeeded payments without exactly one debit. You can run the same check on any FinFlow database:

```bash
scripts/check-integrity.sh [postgres-container-name]
```

It prints the three counts and exits 1 if any is not 0. Results over each set of runs, all with 0 in all three counts:

| Runs | Payment rows created |
|---|---|
| [72 baseline runs](bench/results/2026-12-17-laptop/README.md) | 453,670 |
| [30 runs after the API-key change](bench/results/2026-12-17-after/README.md) | 515,586 |
| [12 simultaneous-duplicate runs](bench/results/2026-12-18-duplicates/README.md) | 9,518 |

---

## Tests and CI

Counts from the last saved runs ([backend and frontend, commit 4cdc577](docs/audit/phase4/test-counts.txt); [browser checks, commit e844e33](docs/audit/e2e/run.txt)). CI ran the backend suite again on the later commits and reported 111 tests, 0 failures; the browser checks were run again by hand after the code-quality pass (10 of 10) but that output was not saved:

| Suite | Count | How to run |
|---|---|---|
| Backend (JUnit 5, real PostgreSQL and Redis in Testcontainers) | 111 | `cd finflow-backend && ./mvnw test` |
| Frontend unit tests (Playwright) | 8 | `cd finflow-frontend && npm test` |
| Browser checks of the signed-in pages (Playwright) | 10 | `npm run e2e` with the app running ([decision 0008](docs/decisions/0008-playwright-browser-checks.md)); not part of CI |

[GitHub Actions](.github/workflows/ci.yml) runs on every pull request and push:

- **Backend tests**, with Maven dependencies downloaded first in a retried step (the tests themselves are never retried).
- **Format and lint checks**: Spotless (google-java-format) on the Java sources, and ESLint and Prettier on the frontend. `db/migration` is never formatted, because an applied migration must not change. To fix a Java failure: `cd finflow-backend && ./mvnw spotless:apply`; for the frontend: `npm run format`.
- **Frontend build on Node 20, 22 and 26**: `npm test` and `npm run build` on each. 20 is the minimum supported version.
- **Secret scan**: gitleaks v8.30.1 over the whole git history.
- **Dependency scan**: Trivy 0.77.0 for HIGH and CRITICAL findings in Maven and npm. Two Java findings are accepted, each with its reason, until 2027-03-16 in [.trivyignore](.trivyignore) ([decision 0006](docs/decisions/0006-dependency-upgrades.md)).

The backend tests include two application contexts in one test process sharing one database (`MultiInstanceIdempotencyTest`, `WebhookDoubleDeliveryTest`); FinFlow has not been run as two separate containers.

---

## Design decisions

One record per decision, each with the limitation, the evidence, the alternatives and the trade-offs.

| Record | Decision |
|---|---|
| [0001](docs/decisions/0001-testcontainers.md) | Tests run against real PostgreSQL and Redis in Testcontainers |
| [0002](docs/decisions/0002-redis-outage-behaviour.md) | Payments continue from the database when Redis is down; rate limiting fails open |
| [0003](docs/decisions/0003-velocity-advisory-lock.md) | A per-merchant advisory lock for the velocity rule |
| [0004](docs/decisions/0004-ci-and-scanning.md) | GitHub Actions, gitleaks and Trivy |
| [0005](docs/decisions/0005-per-merchant-in-flight-limit.md) | Limit each merchant's payments in flight, before a connection is taken |
| [0006](docs/decisions/0006-dependency-upgrades.md) | Dependency upgrades for high and critical findings |
| [0007](docs/decisions/0007-react-router-7.md) | React Router 6 to 7 |
| [0008](docs/decisions/0008-playwright-browser-checks.md) | Playwright for browser checks of the signed-in pages |
| [0009](docs/decisions/0009-one-metrics-stream-per-signed-in-tab.md) | One live-metrics stream per signed-in browser tab |
| [0010](docs/decisions/0010-claim-webhook-events.md) | Claim a webhook event before sending it |
| [0011](docs/decisions/0011-load-testing-with-k6.md) | Load test with k6 |
| [0012](docs/decisions/0012-api-key-verification-cost.md) | Remember a successful API-key check instead of repeating bcrypt |

---

## API reference

Every endpoint, with request and response examples, is in [docs/API.md](docs/API.md).

---

## Quick start

Needs Java 21, Node.js 20 or later, and Docker. Checked on macOS from a fresh clone (see the port notes below).

```bash
git clone https://github.com/SidR-13/FinFlow
cd FinFlow

# 1. PostgreSQL 16 on port 5432 and Redis 7 on port 6379
docker compose up -d

# 2. Backend configuration (application-local.yml is not committed)
cp finflow-backend/src/main/resources/application-local.yml.example finflow-backend/src/main/resources/application-local.yml
#    Edit it: replace the JWT secret with a random value of at least 256 bits, for example the output of
#    openssl rand -base64 32
```

Then, in two terminals started in the `FinFlow` directory:

```bash
# Terminal 1: the backend on http://localhost:8080 (Flyway applies the migrations, including the demo data)
cd finflow-backend
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

```bash
# Terminal 2: the frontend on http://localhost:5173
cd finflow-frontend
npm install
npm run dev
```

Open http://localhost:5173 and click a demo account on the login page ([Demo accounts](#demo-accounts)).

### If a port or a container name is already taken

The compose file names its containers `finflow-postgres` and `finflow-redis` and publishes ports 5432 and 6379. If those are taken, put an override file next to `docker-compose.yml` instead of editing it (`!override` replaces the port list; it needs a recent Docker Compose, tested with v5.5.0):

```yaml
# docker-compose.override.yml
services:
  postgres:
    container_name: my-finflow-postgres
    ports: !override
      - "55433:5432"
  redis:
    container_name: my-finflow-redis
    ports: !override
      - "56380:6379"
```

Compose names a project after its directory, so if a project called `finflow` is already running, clone into a directory with another name (or use `docker compose -p NAME`). Then point the backend at the new ports and, if 8080 is also taken, move it:

- In `application-local.yml`: the database URL (`localhost:55433`) and the Redis `port` (`56380`).
- Backend port: `SERVER_PORT=8082 SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`.
- Frontend: `VITE_API_URL=http://localhost:8082 npm run dev`. If the frontend is not on port 5173, also start the backend with `CORS_ALLOWED_ORIGIN=http://localhost:PORT`.

With those settings the backend started, the frontend answered on port 5173 and passed the browser's CORS check, a login request with the demo account returned 200, and a payment sent twice with one `Idempotency-Key` returned the same payment both times. The login page itself was not clicked through in this check.

<details>
<summary>PowerShell (not re-run in this check)</summary>

```powershell
docker-compose up -d
cd finflow-backend/src/main/resources
cp application-local.yml.example application-local.yml
cd ../../..
# in one terminal
cd finflow-backend
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw spring-boot:run
# in another terminal, from the FinFlow directory
cd finflow-frontend
npm install
npm run dev
```
</details>

On macOS, `./dev.sh start` starts the infrastructure, backend and frontend (frontend on port 5174); `./dev.sh stop` stops only processes started from this repository.

---

## Local development reference

### Environment variables

| Variable | Description | Default |
|---|---|---|
| `DB_URL` | JDBC connection URL | — |
| `DB_USERNAME` | Database user | — |
| `DB_PASSWORD` | Database password | — |
| `REDIS_HOST` | Redis host | `localhost` |
| `REDIS_PORT` | Redis port | `6379` |
| `REDIS_PASSWORD` | Redis password | empty |
| `JWT_SECRET` | JWT signing secret (min 256-bit) | — |
| `JWT_EXPIRATION_MS` | Token lifetime in milliseconds | `86400000` |
| `CORS_ALLOWED_ORIGIN` | Allowed frontend origin | `http://localhost:5173` |

### Running the tests and the load test

```bash
cd finflow-backend && ./mvnw test        # backend, needs Docker for Testcontainers
cd finflow-frontend && npm test          # frontend unit tests, no app needed
cd finflow-frontend && npm run e2e       # browser checks; run ./dev.sh start first, use local seeded data only
python3 -I bench/run.py bench/results/NAME --smoke   # one short run of each load scenario; needs Docker, k6 and a built jar
```

---

## Demo Accounts

Two merchant accounts are seeded automatically by the V9 migration.

| Account | Email | Password | Seed data |
|---|---|---|---|
| Demo Corp | demo@finflow.dev | password123 | 20 payments, 40 ledger entries, fraud alerts, webhook events, 1 API key |
| Acme Payments | acme@finflow.dev | password123 | Empty account |

Click either row on the login page to auto-fill credentials and submit.

---

## Screenshots

### Login
![Login](screenshots/login.png)

### Dashboard
![Dashboard Overview](screenshots/dashboard-top.png)
![Dashboard — Fraud Alerts and Recent Payments](screenshots/dashboard-bottom.png)

### Payments
![Payments](screenshots/payments.png)

### Payment Detail — Failed with Fraud Analysis
![Payment Detail — Fraud](screenshots/payment-detail-1.png)

### Payment Detail — Succeeded with Ledger Entries
![Payment Detail — Ledger](screenshots/payment-detail-2.png)

### Double-Entry Ledger
![Ledger](screenshots/ledger.png)

### Fraud Alerts
![Fraud Alerts](screenshots/fraud-alerts.png)

### Webhooks
![Webhooks](screenshots/webhooks.png)

### API Keys
![API Keys](screenshots/api-keys.png)---

## Known limitations

- **Live metrics cost per tab.** Every signed-in browser tab holds its own stream, on every page, and the server runs 9 database queries for it every 5 seconds. The load was not measured. See [the decision record](docs/decisions/0009-one-metrics-stream-per-signed-in-tab.md).
- **An idle dashboard** does not sign you out: a 401 on the live stream only stops the stream, and you are signed out at your next action.
- **Revoking an API key** does not close a metrics stream already opened with it; the stream ends within about 5 minutes.
- **The in-flight payment limit is per instance**, not shared between instances. See [the decision record](docs/decisions/0005-per-merchant-in-flight-limit.md).
- **The dashboard chart** is built from the newest 100 payments only.
- **The webhook backlog drains slowly.** Events are sent one at a time by a single scheduler, so after the heaviest load runs (800 payments a second for 45 s) the queue took about 2 minutes to clear (114–117 s); it took 32–49 s after 400 a second. Payments are not slowed by it, but notifications arrive late.
- **One merchant tops out at roughly 350 payments a second** on the test laptop (345–371 over three runs when 400 were asked for), while 50 merchants at 400 a second completed in full. Work is serialised per merchant, but which part limits it was **not isolated**; this is where the setup saturated, not a target.
- **Some requests waited about 3.8 s with no 429.** In the one-merchant saturation runs the median wait was 3.8 s although the in-flight limit is meant to answer 429 after a 2 s wait. No 429 or error was returned and the cause is **unexplained**.
- **A flood of wrong API keys still costs about 50 ms of CPU each**; the cache only remembers keys that matched.
- **The per-minute rate limit applies to API keys only.** Payment requests sent with a dashboard token are not limited per minute: in a test with the limit set to 3, six list requests and six payment creations with a dashboard token all succeeded. This is a known gap, documented rather than fixed; the test that records it is [RateLimitTest](finflow-backend/src/test/java/com/finflow/RateLimitTest.java).
- **Open item: responses lost in one load-test case.** In the duplicate test with 100 copies per key and dashboard tokens, about 73% of requests got no HTTP response, so only about a quarter of the keys had their response bodies checked. The loss is unexplained and not investigated. One guess, not a finding, is that the load generator's own connection handling was the cause.
- **The balance adds amounts in all currencies together** and labels the result USD ([discrepancy D40](docs/discrepancies.md)).
- **Webhook secrets are stored in plaintext**, and webhook URLs are not validated ([discrepancy D27](docs/discrepancies.md)).
- **The browser check assumes the default compose container name.** Check 10 runs `docker exec finflow-postgres`, so it fails against a stack started under a different project or container name.

All other open findings are listed in [docs/discrepancies.md](docs/discrepancies.md).

## Future work

Not done, and no claims are made about them:

- **Two application containers behind a proxy.** Everything measured above ran one application instance.
- **The cost of the per-merchant advisory lock, the in-flight limit and the live metrics stream**, each measured on its own.
- **Failure experiments under load:** Redis stopped or hung, a slow database, a failing webhook endpoint.
- **Test tidy-up found by the code-quality pass:** the `DIAG` thread-dump block in `ApiClient` is left over from a past debugging session and could go; `test-data.ps1` (Windows-only, hard-coded `D:\` path) is not referenced anywhere and could be removed or rewritten.

---

## AI-Assisted Development

FinFlow was designed and architected by me, with Claude (Anthropic) used as a development accelerator throughout the build.

**What I designed and owned:** system architecture and all technical decisions, the three-layer idempotency implementation, double-entry ledger with `PROPAGATION.MANDATORY` transaction guarantees, dual authentication system design, fraud detection pipeline and scoring logic, webhook retry architecture and scheduler design, payment state machine implementation, database schema and all Flyway migrations.

**What AI accelerated:** boilerplate code generation, framework-specific syntax and configuration, repetitive CRUD implementations, frontend component scaffolding.

**What I caught and corrected during development:**

`ResponseStatusException` was being intercepted by the `GlobalExceptionHandler` catch-all instead of passing through as intended — a Spring Boot 3 behaviour change from Boot 2; fixed by adding an explicit handler for `ResponseStatusException` that preserves the intended status code.

PostgreSQL custom enum types were being rejected by Hibernate 6 during schema validation. Hibernate 6 changed how it resolves JDBC type mappings for enums. Fixed by adding `@JdbcType(PostgreSQLEnumJdbcType.class)` to every entity enum field — the annotation is required on each field individually.

CORS origin was hardcoded to `localhost` in the initial `SecurityConfig`. Caught during an audit of the code before adding load tests and externalized to a `CORS_ALLOWED_ORIGIN` environment variable via a dedicated `AppProperties.Cors` configuration class.

The dashboard success rate metric was being computed as `metrics.successRate * 100`, treating an already-computed percentage as a ratio. The result was values like 7500% for a healthy merchant. Caught during smoke testing of the dashboard charts and corrected to compute the rate directly from payment counts.

The idempotency implementation had a race condition between the Redis cache check and the database write under concurrent requests. Two requests arriving simultaneously could both miss the cache before either had written, resulting in both proceeding into payment processing. Addressed by adding a Redis `SETNX` in-flight lock as the second layer between cache check and database write.

This mirrors how AI tooling is used in engineering teams — accelerating implementation while the engineer owns architecture, correctness, and quality.

---

## License

MIT License
