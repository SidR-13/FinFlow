# Claim map (Phase 0, commit 3e74f06)

Paths are under `finflow-backend/src/main/java/com/finflow/`.
Line numbers refer to commit `3e74f06`. Status is as of the end of Phase 2.

| Claim | Status | Tests |
|---|---|---|
| C1 one financial outcome per idempotency key | Held. A concurrent duplicate gets 409 | `Idempotency*Test`, `MultiInstanceIdempotencyTest` (two instances, one JVM), `RedisOutageTest`, `RedisHangTest` |
| C2 failed payments never create ledger entries | Held | `LedgerIntegrityTest` |
| C3 risky payments blocked before ledger or webhook | Held for the rules as written; velocity alone only flags | `Fraud*Test` |
| C4 signed, retried 1 min to 2 h, dead-lettered | Held for one instance | `WebhookTest` |
| C5 bcrypt keys with 16-character prefix | Held. Webhook secrets are stored in plaintext, so "no usable credential" covers API keys only | `ApiKeyTest`, `SeedDataTest` |
| C6 no over-refund under concurrency | Held | `RefundConcurrencyTest`, `RefundRulesTest` |
| C7 balance matches the ledger after refunds | Held, for a single currency | `RefundBalanceTest` |

## C1: Idempotency

| Part | Code |
|---|---|
| Entry point | `controller/PaymentController.create` |
| Orchestration | `service/PaymentService.createPayment` (lines 32-97) |
| Layer 1, Redis cache | `service/IdempotencyService.getStoredResponse` / `storeResponse` (24 h TTL, value is the payment id) |
| Layer 2, lock | `IdempotencyService.tryLock` / `releaseLock` (30 s) |
| Layer 3, database lookup | `PaymentRepository.findByMerchantIdAndIdempotencyKey` |
| Commit ordering and conflict recovery | `PaymentService.createPayment` (cache and unlock after commit) |
| Actual last line of defence | unique index `idx_payments_idempotency` in `db/migration/V1__init_schema.sql` |

## C2: Ledger

| Part | Code |
|---|---|
| Writes, `Propagation.MANDATORY` | `service/LedgerService.recordPayment` (line 30), `recordRefund` (line 58) |
| Callers | `PaymentService.createPayment` (line 86), `service/RefundService.refund` (line 76) |
| Balance | `LedgerEntryRepository.calculateBalanceByMerchant` |

## C3: Fraud

| Part | Code |
|---|---|
| Scoring | `service/FraudService.evaluate` (reject at 80) |
| Velocity source | `PaymentRepository.countRecentByMerchant` (PostgreSQL, **not Redis**) |
| Rejection path | `PaymentService.createPayment` lines 76-82 |

## C4: Webhooks

| Part | Code |
|---|---|
| Enqueue | `PaymentService.enqueueWebhook`, `RefundService.enqueueWebhook` |
| Sign and deliver | `service/WebhookService.deliver`, `sign` |
| Retry and dead-letter | `service/WebhookRetryScheduler.processDueEvents`, `scheduleRetry` |
| Delays | `app.webhook.retry-delays-minutes` = 1, 5, 30, 120 |
| Scheduler pool | `config/SchedulerConfig.taskScheduler` (2 threads) |

## C5: API keys

| Part | Code |
|---|---|
| Generation and hashing | `service/ApiKeyService.generateKey` |
| Verification | `security/ApiKeyAuthFilter.doFilterInternal` |
| Encoder | `config/PasswordEncoderConfig` (bcrypt) |

## Supporting

Rate limit: `service/RateLimitService.isAllowed`, applied in `ApiKeyAuthFilter`. JWT: `security/JwtAuthFilter`,
`JwtTokenProvider`. Filter chain: `config/SecurityConfig`. Errors: `exception/GlobalExceptionHandler`.
