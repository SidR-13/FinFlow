# Phase 7: final verification (2026-12-20, laptop)

Run on `master` at `9f95dee` (merge of pull request 6). Nothing here changes a number in the README.

## 1. Fresh clone, README quick start and demo script

A fresh `git clone` of the public repository into an empty temporary directory, named `ff-verify` so that its Compose
project name differs from the development stack. Alternate ports, as in the README section "If a port or a container
name is already taken": PostgreSQL 55433, Redis 56380, backend 8082, frontend 5173.

| Step | Result |
|---|---|
| `docker compose up -d` with the override file from the README | both containers healthy |
| copy `application-local.yml.example`, set the JWT secret, database port and Redis port | worked |
| `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run` (with `SERVER_PORT=8082`) | started, Flyway applied the migrations |
| `npm install`, `VITE_API_URL=http://localhost:8082 npm run dev` | frontend answered on 5173 |
| browser CORS preflight, login with the demo account, same payment sent twice | 200, login ok, both replies returned one payment id; 1 payment row |
| Playwright: open `/login`, click the demo account | reached `/dashboard`, no console errors, no failed requests |
| `scripts/demo.sh start` (default ports, node_modules and target deleted first) | up in 25 s with a warm Maven and npm cache; backend, frontend and 30 fake payments |
| `scripts/demo-walkthrough.sh` | all four steps passed, `integrity check passed` |
| `scripts/demo.sh stop` | no demo container, volume or process left |

Nothing failed. Unclear or stale points found:

- `application-local.yml.example` had a comment aimed at an AI coding session ("during a Claude Code session"). Reworded.
- The quick start never says that the two numbers to change for alternate ports are in `application-local.yml`; the
  README section on busy ports does say it, so no change.
- The cold-start time of `demo.sh` on a machine with an empty Maven and npm cache was not measured.

## 2. CI goes red on the right job

Throwaway branch `throwaway/ci-red-check`, pushed through `scripts/prepush-scan.sh --push origin`. The workflow only
runs on pull requests and on pushes to `master`, so the branch also added itself to the `push` trigger of its own copy
of `ci.yml`; no pull request was opened. One assertion in `FraudThresholdConfigTest` was changed from `"SUCCEEDED"`
to `"FAILED"`.

- Run 50692109551 (event `push`): **failure**. Only the job **Backend tests** failed. Dependency scan, Secret scan and
  Frontend build on Node 20, 22 and 26 passed.
- Failing test: `FraudThresholdConfigTest.configuredThresholdsReplaceTheDefaults` at line 22,
  `expected: "FAILED" but was: "SUCCEEDED"`.
- The branch was deleted locally and on GitHub. The red run stays in the Actions history under that branch name, and
  commit `3b3379b` stays reachable on GitHub by its hash.

## 3. One benchmark scenario: 20 merchants, 20 keys, 100 requests a second, API keys

One run on the current code (`bench/run.py --matrix=main --only=a-unique:100 --reps=1`; 15 s warm-up, 45 s measured),
on the same laptop, on mains power, after the harness's own JVM warm-up runs. Raw files: `bench-a-unique-100-*`.

| | p50 | p99 | completed |
|---|---|---|---|
| README table, "after" (3 runs) | 5.7 ms (runs 5.6, 5.7, 5.7) | 9.1 ms (runs 9.0 to 9.4) | 100 a second |
| This run | 5.44 ms | 8.49 ms | 4,501 requests in the 45 s window, none failed (100 a second) |

The p50 is 0.16 ms below the lowest of the three recorded runs (5.6 ms) and the p99 is 0.5 ms below the lowest
recorded p99 (9.0 ms): slightly faster, not slower, and just outside the range of three runs. Differences of this
size are normal between sessions on a laptop (other programs, temperature), so I do not call it a change, and one run
cannot show more than that. Nothing in the README was edited to match. Integrity counts after the run: 0, 0, 0. Application ERROR log lines: 0.

## 4. Two deliberate breaks, in scratch copies only

Scratch copies of the backend were edited; the repository was not touched.

| Break | Result |
|---|---|
| `V1__init_schema.sql`: `CREATE UNIQUE INDEX idx_payments_idempotency` made a plain index | 2 of 43 tests failed: `IdempotencyCommitTest.duplicateArrivingAfterTheLockExpiredGetsTheOriginalPayment` (line 117) and `RedisOutageTest.paymentsStayCorrectAndPromptAfterRedisStops` (line 57) |
| `IdempotencyService.releaseLock`: compare-and-delete replaced by an unconditional `DEL` | full suite: 1 of 111 failed: `IdempotencyCommitTest.requestWhoseLockExpiredDoesNotReleaseTheNextHoldersLock` (line 137) |

The first run covered the idempotency, multi-instance, Redis and ledger tests (43 tests). It was not a full-suite run.
`IdempotencyConcurrencyTest` (20 repeats of 100 simultaneous requests) still passed with the index removed, because the
Redis lock and cache alone stop those duplicates; the index matters when the lock expires or Redis is down, which is
what the two failing tests exercise.

## 5. Claims audit

Every number in the README was compared with the file it cites; the integer sums were recomputed from the saved
`meta.json` files. "Backed" means a test or a saved measurement produces the claim. Wording fixed in this pull
request is marked **fixed**.

| Claim | Backing | State |
|---|---|---|
| Lost payment: 2 of 20 bursts, 314 of 2,000 requests got 404 | `docs/audit/phase0/05-burst-20x100.txt` (trials 12 and 17; total 404: 314) | backed |
| Over-refund: 35,000, 35,000 and 40,000 cents | `docs/audit/phase0/04-probes.txt`; the linked red run does not contain these numbers | backed; link added (**fixed**) |
| Redis hung: 10,106 ms; after fix 1,354 ms | `docs/audit/phase2/14-...`, `15-...` | backed |
| Velocity: 30 simultaneous payments, up to 15 through | `docs/audit/phase2/22-velocity-race-red.txt` | backed |
| Timestamp: 5 of 5 tests failed before the fix | `docs/audit/phase4/timestamp-precision-before.txt` | backed |
| Webhook slow endpoint held 20.1 s | `docs/audit/phase4/webhook-slow-endpoint-before.txt` | backed |
| Five deliberate breaks each caught | `docs/audit/phase2/29-mutations.txt` | backed |
| bcrypt 51.3 ms at strength 10, 204.95 ms at 12 | `bench/results/2026-12-17-profile/bcrypt-timing.txt` (51.27, 204.95) | backed |
| 98.6% of CPU samples (15,274 of 15,497) | `jfr-summary-api-key-50rps.txt` | backed |
| Results table (p50, p99, completed, saturation points) | `bench/results/2026-12-17-after`, `2026-12-17-laptop` | backed; one run re-checked above |
| Rows created: 453,670, 515,586, 9,518, all integrity counts 0 | recomputed from the `meta.json` of 72, 30 and 12 runs | backed |
| Webhook backlog 114 to 117 s and 32 to 49 s to clear | `bench/results/2026-12-17-after/README.md` | backed |
| 9 database queries every 5 seconds per open tab | decision 0009 | backed (a design record, not measured under load, as the README says) |
| In all 12 duplicate runs no key had two payment rows; about 73% of one case got no response | `bench/results/2026-12-18-duplicates` | backed |
| Test counts 111, 8, 10 | `docs/audit/phase4/test-counts.txt`, `docs/audit/e2e/run.txt`; CI reported 111 on later commits | the text said "as of this commit" but the saved files are from earlier commits (**fixed**); the latest browser run was not saved |
| Webhooks are at least once, same delivery ID on every attempt | `WebhookTest.everyAttemptForAnEventCarriesTheSameIdAndEventsDiffer`, `WebhookDoubleDeliveryTest.anAbandonedClaimIsTakenOverOnceItsLeaseHasPassed` | backed |
| Retry delays 1, 5, 30, 120 minutes, then dead letter | `WebhookTest.failingEndpointIsRetriedAfter1And5And30And120MinutesThenDeadLettered` | backed |
| Compare-and-delete of the lock | `IdempotencyCommitTest.requestWhoseLockExpiredDoesNotReleaseTheNextHoldersLock`, shown to fail without it (section 4) | backed |
| Unique index is the final guarantee | the two tests in section 4 | backed |
| Same bytes on a retry | `TimestampPrecisionTest`, `IdempotencyContractTest` | backed |
| Revoked API key rejected at once | `ApiKeyTest.aKeyThatWorkedIsRejectedAtOnceWhenItIsRevoked` | backed |
| "Exactly two ledger entries" per movement | `LedgerIntegrityTest`, `bench/integrity.sql` after every load run | backed for succeeded payments; the database does not enforce it (the README says so) |
| Concurrent refunds cannot exceed the charge | `RefundConcurrencyTest` | backed |
| Rate limiting fails open when Redis is down | code only (`RateLimitService`); no test stops Redis and checks it | **unbacked by a test**; wording now says so (**fixed**) |
| An invalid payment state change throws | code only (`PaymentStatus.canTransitionTo`); no test | **unbacked by a test**; wording says so (**fixed**) |
| A merchant with no webhook URL gets events marked `DELIVERED` at once | code only (`WebhookService`); no test | **unbacked by a test**; wording says so (**fixed**) |
| "Currencies are USD, EUR and GBP" | stale: the request accepts any three uppercase letters | **fixed** |
| "No run was dropped" | the harness discards its own warm-up runs | **fixed** (now says so) |
| Two application contexts in one test process; never run as two containers | `MultiInstanceIdempotencyTest`, `WebhookDoubleDeliveryTest` | backed; wording kept as is |

No number was changed.
