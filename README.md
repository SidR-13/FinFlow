# FinFlow

[![CI](https://github.com/SidR-13/FinFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/SidR-13/FinFlow/actions/workflows/ci.yml)

**A payment processing platform built on financial precision — idempotent APIs, double-entry ledger, and real-time fraud detection.**

---

## Overview

FinFlow is a payment processing and ledger system that addresses the hard problems in financial infrastructure: preventing duplicate charges, maintaining accounting integrity under concurrent load, detecting fraud before money moves, and delivering webhook notifications reliably even when endpoints fail. It exposes a REST API that payment clients integrate against, and a dashboard that merchants use to monitor transactions, review fraud alerts, and manage API credentials.

The central engineering challenge in any payment system is idempotency. Networks fail. Clients retry. Load balancers time out and retry again. Without careful design, a single user action can result in multiple charges. FinFlow's idempotency implementation uses a three-layer guard — Redis cache, in-flight SETNX lock, and database fallback — to ensure that a payment request carrying the same idempotency key always produces exactly one financial outcome, regardless of how many times it arrives at the server. It was tested with simultaneous duplicate requests against one running application, and with two application instances sharing one database in the webhook tests; it has not been run as two deployed containers behind a proxy.

What separates FinFlow from a basic payment CRUD application is that every financial concept maps directly to a technical constraint. The double-entry ledger enforces balance through `PROPAGATION.MANDATORY` — ledger writes refuse to execute outside an existing transaction, so a ledger write is always part of the caller's transaction and rolls back with it. The payment state machine lives on the enum itself, not scattered across service logic. The fraud pipeline runs synchronously before authorization, not asynchronously after the fact. These are deliberate design choices that reflect how production payment infrastructure is actually built.

---

## Architecture

```
Frontend (React 18 + TypeScript + Vite)
        │
        │  REST (JWT or X-API-Key)
        ▼
Backend (Spring Boot 3.5 / Java 21)
  ├── JWT Auth Filter          (Bearer token — dashboard users)
  ├── API Key Auth Filter      (X-API-Key header — merchant integrations)
  ├── Rate Limit Service       (Redis fixed window — 100 req/min per merchant, API-key requests only)
  ├── Payment Service          (idempotency guard + state machine)
  ├── Fraud Service            (rule-based scoring, runs pre-authorization)
  ├── Ledger Service           (double-entry, PROPAGATION.MANDATORY)
  ├── Webhook Service          (HMAC-SHA256 signatures + retry scheduler)
  ├── Refund Service           (partial and full refunds with ledger entries)
  └── SSE Metrics Stream       (live dashboard counters over Server-Sent Events)
        │
        ├── PostgreSQL 16      (ACID transactions, Flyway-managed schema)
        └── Redis 7            (idempotency cache, in-flight locks, rate limiting)
```

---

## Core Engineering Concepts

### Idempotency

Payment APIs must be safe to retry. A client that sends a request and receives a network timeout cannot know whether the server processed it — so it retries. Without idempotency, that retry becomes a duplicate charge.

FinFlow implements a three-layer guard keyed on `idempotency:{merchantId}:{clientKey}` with a 24-hour TTL:

**Layer 1 — Redis cache hit.** On every incoming payment request, the service checks Redis first. If the key exists and processing is complete, the cached response is returned immediately. No database access, no processing, no side effects.

**Layer 2 — In-flight lock.** If the key is absent, the service takes a lock with `SET NX` and a 30-second TTL. The lock holds a token unique to the request and is released by an atomic compare-and-delete, so a request that outlived the TTL cannot release the next holder's lock. A duplicate that arrives while the first request is still processing receives `409 Conflict` with `Retry-After: 1`.

**Layer 3 — Database.** After acquiring the lock, the service looks for an existing payment with that key before writing. A unique index on `(merchant_id, idempotency_key)` is the final guarantee: if two requests do reach the insert (lock expired, or Redis down), one commits and the other returns the committed payment. The cache is written and the lock released only after commit.

**The guarantee:** after the first request completes, every retry returns the same outcome; a concurrent duplicate gets 409. A key reused with a different body (amount, currency, description or metadata, compared exactly as sent) is rejected with `422 IDEMPOTENCY_KEY_REUSED`. A request that failed and rolled back can be retried with the same key.

**Redis outage (deliberate trade-off).** Payments continue from the database alone. Rate limiting **fails open**: while Redis is down, requests are not limited, in exchange for a cache outage not stopping payments. See [the decision record](docs/decisions/0002-redis-outage-behaviour.md).

### Double-Entry Ledger

Every movement of money in FinFlow creates exactly two ledger entries — a debit and a corresponding credit — atomically in the same database transaction. For a successful payment: `DEBIT RECEIVABLE` and `CREDIT REVENUE`. For a refund: `DEBIT REFUND` and `CREDIT RECEIVABLE`. The balance is revenue minus refunds, and concurrent refunds of one payment are serialised so they cannot exceed the amount charged. The ledger never records partial state.

Both `recordPaymentEntries()` and `recordRefundEntries()` in `LedgerService` are annotated `@Transactional(propagation = MANDATORY)`. This annotation means the methods will throw an exception if called outside an existing transaction. They cannot be called standalone — they must execute inside a payment or refund transaction that has already opened. The result is that ledger integrity is enforced at the code level, not by convention: it is structurally impossible for a ledger write to occur without a committed parent record.

Failed payments never create ledger entries. Money appears in the ledger only when it actually moves.

### Fraud Detection Pipeline

**This is a rule-based demo, not a real fraud model.** It has a few fixed rules and no learning, device, geography or history signals.

Fraud scoring runs synchronously before the payment is authorized. The rule engine evaluates each payment against these weighted rules:

| Rule | Condition | Points |
|---|---|---|
| HIGH_AMOUNT | Amount ≥ flag threshold ($10,000) | +30 |
| VERY_HIGH_AMOUNT | Amount ≥ reject threshold ($50,000) | +25, and the score is raised to at least 80 |
| VELOCITY_EXCEEDED | 5 or more payments by the merchant in the last 60 seconds | +35 |
| VELOCITY_VERY_HIGH | 10 or more in the last 60 seconds | +20 |

Scores are capped at 100. A score of 80 or above rejects the payment: it becomes `FAILED`, no ledger entries are created and no webhook is sent. So any payment at or above the reject threshold is blocked on amount alone, while velocity alone (at most 55) only flags.

Both amount thresholds are configurable (`FRAUD_FLAG_AMOUNT_CENTS`, `FRAUD_REJECT_AMOUNT_CENTS`). Velocity is counted per merchant over the last 60 seconds with a `COUNT` query on the payments table in PostgreSQL.

A lock serialises one merchant's payments so that simultaneous ones cannot slip past the rule. So that a stuck merchant cannot use up the connection pool, each instance lets a merchant have 3 payments in flight; a request that cannot get a slot within 2 s, or the lock within 3 s, gets `429 MERCHANT_BUSY` with `Retry-After: 1` and can be retried with the same key. See [the decision record](docs/decisions/0005-per-merchant-in-flight-limit.md).

---

### Webhook Reliability

FinFlow delivers webhook events to merchant-configured endpoints with HMAC-SHA256 signatures on every payload. Merchants verify the `X-Finflow-Signature` header to confirm the payload originated from FinFlow and was not tampered with in transit.

Delivery failures are retried on an exponential backoff schedule managed by a scheduled thread pool that runs independently of the HTTP request-handling threads:

| Attempt | Delay |
|---|---|
| 1 | Immediate |
| 2 | 1 minute |
| 3 | 5 minutes |
| 4 | 30 minutes |
| 5 | 2 hours → DEAD_LETTER |

A scheduled task delivers due events one after another, on threads separate from request handling. A slow endpoint therefore delays other deliveries. Each event is claimed before it is sent, so instances do not send it at the same time ([decision record](docs/decisions/0010-claim-webhook-events.md)). **Delivery is at least once, not exactly once:** an instance that dies before saving the outcome leaves the event to be sent again. Every attempt for one event, including a manual retry, carries the same event ID in the `X-FinFlow-Delivery` header, so receivers should ignore an ID they have already processed. An attempt that gets no answer within 5 s counts as failed. Events that exhaust all attempts are moved to `DEAD_LETTER` status, where they remain visible in the merchant dashboard. Merchants with no webhook URL configured have their events marked `DELIVERED` immediately to prevent unbounded queue growth.

### Dual Authentication

The platform supports two authentication methods serving different client types. JWT Bearer tokens are issued on login and used by the browser dashboard. API keys are issued programmatically and used by merchant server integrations via the `X-API-Key` header. Both methods go through separate Spring Security filter chains but produce the same `Authentication` principal type — a `UUID` merchant identifier — so all controllers work identically regardless of which auth method was used.

API keys are formatted as `pk_live_{32 random characters}` (40 characters total). The first 16 characters are stored in plaintext as a lookup prefix. The full key is bcrypt-hashed and never stored in plaintext. On authentication, the prefix identifies 1–2 database candidates, which are then verified by bcrypt comparison. A successful comparison is remembered in memory for 10 minutes, so that bcrypt (about 50 ms) is not repeated on every request; the key is still read from the database each time, so a revoked key is rejected at once ([decision record](docs/decisions/0012-api-key-verification-cost.md)). This design avoids full table scans while ensuring that a database compromise exposes no usable credentials.

### Payment State Machine

```
PENDING → PROCESSING → SUCCEEDED ──→ REFUNDED
                    ↘ FAILED       ↘ PARTIALLY_REFUNDED
```

State transition logic lives on the `PaymentStatus` enum itself via a `canTransitionTo()` method. Every transition is validated before it executes — invalid transitions throw `InvalidPaymentStateException` immediately. The state machine is not distributed across service methods; the enum owns the rules, and services enforce them. This makes it impossible to accidentally skip a state or apply a transition out of order without a runtime exception.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.5.14 |
| Security | Spring Security — JWT + API Key dual-filter chain |
| Database | PostgreSQL 16, Flyway migrations (V1, V8–V11) |
| Cache | Redis 7 — idempotency, in-flight locks, rate limiting |
| ORM | Spring Data JPA + Hibernate 6 |
| Frontend | React 18, TypeScript, Vite |
| UI | Tailwind CSS, shadcn/ui |
| Charts | Recharts |
| State management | Zustand (persisted to localStorage) |
| HTTP client | Axios with JWT interceptor and 401 auto-logout |
| Build | Maven |
| Infrastructure | Docker Compose |

---

## Features

FinFlow provides idempotent payment processing with per-merchant API key authentication and Redis-backed rate limiting. A double-entry accounting ledger records every financial event atomically, with balance queries available in real time. Fraud detection scores each payment against velocity and amount rules before authorization, automatically rejecting high-risk transactions. Webhook delivery with HMAC-SHA256 signatures and exponential backoff retry ensures merchant integrations receive reliable event notifications even across endpoint failures. The merchant dashboard surfaces live metrics over Server-Sent Events, full payment history with pagination, fraud alert review, ledger drill-down by payment, webhook event status and manual retry, and API key management. Multi-currency support covers USD, EUR, and GBP. All amounts are stored as integer cents to eliminate floating-point rounding errors.

---

## API Reference

All payment mutation endpoints require an `Idempotency-Key` header (client-generated UUID). Payment endpoints authenticate via `X-API-Key`. Dashboard endpoints authenticate via `Authorization: Bearer {jwt}`.

### Authentication

**Login**
```
POST /api/auth/login
Content-Type: application/json

{
  "email": "demo@finflow.dev",
  "password": "password123"
}
```
```json
{
  "token": "eyJhbGci...",
  "merchantId": "uuid",
  "email": "demo@finflow.dev",
  "name": "Demo Corp"
}
```

### Payments

**Create a payment**
```
POST /api/v1/payments
X-API-Key: pk_live_...
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000
Content-Type: application/json

{
  "amount": 150000,
  "currency": "USD",
  "description": "Enterprise license Q3"
}
```
```json
{
  "id": "uuid",
  "amount": 150000,
  "currency": "USD",
  "status": "SUCCEEDED",
  "fraudScore": 0,
  "fraudFlags": [],
  "createdAt": "2026-05-23T10:14:00Z"
}
```

Amounts are in the smallest currency unit (cents). Once the first request has completed, repeating it with the same `Idempotency-Key` returns the same payment with HTTP 201. A duplicate sent while the first is still processing gets HTTP 409 with `Retry-After: 1`.

**`429 MERCHANT_BUSY`** (with `Retry-After: 1`) means too many of your payments were already in progress. No payment was created; send the request again with the same `Idempotency-Key`.

```json
{ "error": "MERCHANT_BUSY", "message": "Too many payments in progress for this merchant. Retry with the same idempotency key." }
```

**Limitation: this limit is per application instance.** Each instance allows 3 payments per merchant in flight, so with N instances a merchant can have 3×N. It protects each instance's own connection pool; it is not a global quota. With a pool of 10, four merchants stuck at the same moment can still exhaust one instance's pool.

**Get payment**
```
GET /api/v1/payments/{id}
X-API-Key: pk_live_...
```

**List payments**
```
GET /api/v1/payments?page=0&size=20
X-API-Key: pk_live_...
```

**Refund**
```
POST /api/v1/payments/{id}/refund
X-API-Key: pk_live_...

{
  "amount": 50000,
  "reason": "Customer request"
}
```

### Ledger

**Get balance**
```
GET /api/v1/ledger/balance
Authorization: Bearer {jwt}
```
```json
{
  "balanceCents": 5990699,
  "currency": "USD"
}
```

**Get entries for a payment**
```
GET /api/v1/ledger/{paymentId}
Authorization: Bearer {jwt}
```

### Fraud

**List fraud alerts**
```
GET /api/v1/fraud/alerts
Authorization: Bearer {jwt}
```

**Get fraud analysis for a payment**
```
GET /api/v1/fraud/{paymentId}
Authorization: Bearer {jwt}
```

### Webhooks

**Configure webhook endpoint**
```
POST /api/v1/webhooks/config
Authorization: Bearer {jwt}

{
  "webhookUrl": "https://your-endpoint.com/webhook",
  "webhookSecret": "your-signing-secret"
}
```

**List webhook events**
```
GET /api/v1/webhooks/events
Authorization: Bearer {jwt}
```

**Retry a dead-lettered event**
```
POST /api/v1/webhooks/events/{id}/retry
Authorization: Bearer {jwt}
```

### API Keys

**Generate API key**
```
POST /api/v1/keys
Authorization: Bearer {jwt}
```
```json
{
  "prefix": "pk_live_b_RShWUC",
  "apiKey": "pk_live_b_RShWUC4-jsHP...",
  "active": true,
  "createdAt": "2026-05-25T..."
}
```
The full `apiKey` value is shown exactly once and is never stored. If lost, the key must be revoked and regenerated.

**List API keys**
```
GET /api/v1/keys
Authorization: Bearer {jwt}
```

**Revoke API key**
```
DELETE /api/v1/keys/{id}
Authorization: Bearer {jwt}
```

---

## Load Test Results

**These are laptop results, not production numbers.** k6, the application, PostgreSQL and Redis shared one Apple M5 laptop (10 CPUs, 16 GiB), so each run is limited by the machine as well as by FinFlow. Read the two columns against each other, not as capacity. Method, environment, every run and the raw files are in [bench/results](bench/results); the harness is [bench/run.py](bench/run.py) with [bench/load.js](bench/load.js), chosen in [decision 0011](docs/decisions/0011-load-testing-with-k6.md). Each case ran 3 times (median, with min–max in brackets); no run was dropped.

**What changed:** profiling showed that checking the API key with bcrypt (about 50 ms of CPU each time) used 98.6% of the CPU samples at 50 requests a second. A successful check is now remembered for 10 minutes ([decision 0012](docs/decisions/0012-api-key-verification-cost.md)); the key and its `active` flag are still read from the database on every request, so revoking a key takes effect at once.

Creating payments with API keys, 45 s measured after a 15 s warm-up:

| Case | Asked /s | Before: completed /s, p50, p99 | After: completed /s, p50, p99 |
|---|---|---|---|
| 20 merchants, 20 distinct keys | 100 | 100, 72 ms, 92 ms (89–796) | 100, 5.7 ms, 9.1 ms |
| 20 merchants, 20 distinct keys | 200 | **saturated**: 133, 3.0 s, 3.9 s | 200, 4.9 ms, 9.8 ms |
| 20 merchants, 20 distinct keys | 400 | not run | 400, 5.9 ms, 12.4 ms |
| 20 merchants, 20 distinct keys | 800 | not run | 800 (799–800), 10.5 ms, 31.5 ms (24–290) |
| 1 merchant, 1 key | 200 | **saturated**: 126, 3.3 s, 3.5 s | 200, 6.6 ms, 13.1 ms |
| 1 merchant, 1 key | 400 | not run | **saturated**: 351 (345–371), 3.8 s, 7.2 s |
| 50 merchants, 50 distinct keys | 400 | not run | 400, 5.7 ms, 12.2 ms |

"Saturated" marks where the setup could no longer keep up with the rate asked for. It is where this laptop stopped, not a throughput target. "Before" at 100 a second has a p99 range of 89–796 ms because one of three runs was slow (see below).

**Cold path.** Every key is checked with bcrypt once, so the first request with each key after a start (or after 10 minutes unused) still costs about 50 ms more. The runs above used 20, 1 and 50 distinct keys, and a 15 s warm-up at the same rate used each key before measuring began, so the cold cost is not in these numbers.

**Integrity** over all runs, checked after each run with the committed query [bench/integrity.sql](bench/integrity.sql) (run it yourself against a database with [scripts/check-integrity.sh](scripts/check-integrity.sh)): no duplicate (merchant, idempotency key) rows, and every succeeded payment has exactly two ledger entries, one of them a debit.

**Duplicates sent at the same moment** ([results](bench/results/2026-12-18-duplicates)): 10 or 100 identical requests per key, sent together, with API keys and dashboard tokens, 12 runs. In all 12 runs no key had more than one payment row in the database. The response bodies were checked in three of the four cases. In the fourth (100 copies per key, dashboard token, 4 keys a second) about 73% of the requests got no HTTP response, so only about a quarter of its keys had their response bodies checked; this case is **not** fully verified, and the lost responses are an open item (see Known Limitations). A separate test checks that sending a request again after its answer was never received returns the same payment and makes no second one.

**A slow run that did not recur:** one of three runs at 100 a second (before the change) had p99 796 ms against about 90 ms in the others. Five more runs of the same case all had p99 of 89–124 ms ([results](bench/results/2026-12-18-a-unique-100-more)). The slow run is unexplained.

---

## Future Work

Not done, and no claims are made about them:

- **Two application containers behind a proxy.** Everything above ran one application instance.
- **The cost of the per-merchant advisory lock, the in-flight limit and the live metrics stream**, each measured on its own.
- **Failure experiments under load:** Redis stopped or hung, a slow database, a failing webhook endpoint.

---

## Known Limitations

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

---

## Local Development

**Dashboard chart:** it is built in the browser from the newest 100 payments, so older days drop off, and when there are more than 100 the oldest day shown may be incomplete. Days without payments are shown as zero. A daily total computed by the backend would be better: complete, cheaper to transfer, and it would have to say which time zone a day is in.

**Frontend tests:** `npm test` in `finflow-frontend` (no app needed).

**Browser checks:** with the app running through `./dev.sh`, run `npm run e2e` in `finflow-frontend` (once first: `npx playwright install chromium`). It writes test data, so use it on local seeded data only. See [the decision record](docs/decisions/0008-playwright-browser-checks.md).

### Prerequisites

- Java 21
- Node.js 20+
- Docker Desktop

### Setup

**1. Clone the repository**
```bash
git clone https://github.com/SidR-13/FinFlow
cd FinFlow
```

**2. Start infrastructure**
```powershell
docker-compose up -d
```
Starts PostgreSQL 16 on port 5432 and Redis 7 on port 6379 with health checks. If you have another project using these ports, stop its containers first.

**3. Configure environment**
```powershell
cd finflow-backend/src/main/resources
cp application-local.yml.example application-local.yml
```
Edit `application-local.yml` and supply values for `DB_PASSWORD` and `JWT_SECRET`. `JWT_SECRET` must be a base64-encoded string of at least 256 bits.

**4. Run the backend**
```powershell
cd finflow-backend
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw spring-boot:run
```
Flyway runs automatically on startup, applying all migrations including seed data. Backend available at `http://localhost:8080`.

**5. Run the frontend**
```powershell
cd finflow-frontend
npm install
npm run dev
```
Frontend available at `http://localhost:5173`.

### Environment Variables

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
![API Keys](screenshots/api-keys.png)

---

## AI-Assisted Development

FinFlow was designed and architected by me, with Claude (Anthropic) used as a development accelerator throughout the build.

**What I designed and owned:** system architecture and all technical decisions, the three-layer idempotency implementation, double-entry ledger with `PROPAGATION.MANDATORY` transaction guarantees, dual authentication system design, fraud detection pipeline and scoring logic, webhook retry architecture and scheduler design, payment state machine implementation, database schema and all Flyway migrations.

**What AI accelerated:** boilerplate code generation, framework-specific syntax and configuration, repetitive CRUD implementations, frontend component scaffolding.

**What I caught and corrected during development:**

`ResponseStatusException` was being intercepted by the `GlobalExceptionHandler` catch-all instead of passing through as intended — a Spring Boot 3 behaviour change from Boot 2; fixed by adding an explicit handler for `ResponseStatusException` that preserves the intended status code.

PostgreSQL custom enum types were being rejected by Hibernate 6 during schema validation. Hibernate 6 changed how it resolves JDBC type mappings for enums. Fixed by adding `@JdbcType(PostgreSQLEnumJdbcType.class)` to every entity enum field — the annotation is required on each field individually.

CORS origin was hardcoded to `localhost` in the initial `SecurityConfig`. Caught during a pre-deployment audit and externalized to a `CORS_ALLOWED_ORIGIN` environment variable via a dedicated `AppProperties.Cors` configuration class.

The dashboard success rate metric was being computed as `metrics.successRate * 100`, treating an already-computed percentage as a ratio. The result was values like 7500% for a healthy merchant. Caught during smoke testing of the dashboard charts and corrected to compute the rate directly from payment counts.

The idempotency implementation had a race condition between the Redis cache check and the database write under concurrent requests. Two requests arriving simultaneously could both miss the cache before either had written, resulting in both proceeding into payment processing. Addressed by adding a Redis `SETNX` in-flight lock as the second layer between cache check and database write.

This mirrors how AI tooling is used in production engineering teams — accelerating implementation while the engineer owns architecture, correctness, and quality.

---

## License

MIT License
