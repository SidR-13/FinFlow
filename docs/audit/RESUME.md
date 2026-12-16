# Where the work stands

Saved 2026-12-16. Branch `upgrade/evidence`, **not pushed**. The brief is `FinFlow_Upgrade_Brief.md` in the repo root
(untracked on purpose so far).

## Owner's rules

- Never weaken a test. Never invent numbers; save the output of every run.
- One bug per commit, failing test first.
- **Do not push until told to.** Then push `upgrade/evidence` and open a pull request.
- Do not touch `V9__reseed_data.sql` before the deployment checkpoint.
- The demo API key is acceptable only for a sandbox with seeded fake data.
- Checkpoints: after Phase 3 is green, and again before deployment.

## Done

| Phase | State |
|---|---|
| 0 audit | Done: `docs/claim-map.md`, `docs/discrepancies.md` |
| 1 harness | Done: Testcontainers, random ports |
| 2 guarantees | Done: C1 to C7 tested; later added `422` for a reused key with a different body |
| 3 CI | Written, **never run on GitHub**: workflow, gitleaks, Trivy, frontend build fix, decision record 0004, badge |

## In progress when stopped

The 60-run loop (`docs/audit/d41/loop.sh`) at commit `1b2d992`. Stopped during run 5 of the 2-CPU half.

## Results so far

| Loop | Runs completed | Passed | Failed | Client timeouts |
|---|---|---|---|---|
| Native macOS | 30 of 30 | 30 | 0 | 0 |
| Linux container, everything pinned to 2 CPUs | 4 of 30 | 2 | 2 | 0 |

Each run is 78 test runs. Files: `docs/audit/d41/loop-native-30.txt`, `loop-2cpu-partial.txt`,
`loop-2cpu-failures.txt`.

### The two 2-CPU failures

Both are `IdempotencyConcurrencyTest` (one repetition of 20 in each run). All 100 responses were `201` and none was
`409`. The assertion `containsOnly(201, 409)` requires both statuses to appear.

- **Likely reading, not yet verified:** on 2 CPUs the first request finished before any duplicate reached the lock,
  so every duplicate was an ordinary replay. That is correct behaviour and the assertion is stricter than the
  guarantee.
- **Not verified:** the lines that check "same payment id" and "one payment row" come after the failing line, so they
  did not run in those repetitions.
- **Not the cause:** the Redis timeout. Passing and failing runs log the same 264 "Redis unavailable" warnings, and
  none come from this test.
- `MultiInstanceIdempotencyTest` has the same assertion and can fail the same way.
- **This would make CI flaky** on a small runner. Needs an owner decision (below) before the push.

## D41, the 60 s hang

- **Cause found:** VS Code held `127.0.0.1:52457`, the port in the hung run's log. macOS lets a wildcard listener
  share it; Linux does not (`docs/audit/d41/port-owner.txt`, `port-shadow.txt`, `PortShadow.java`).
- **Fix committed:** test servers bind to `127.0.0.1`.
- 30 native runs since then: no timeout. That alone does not prove the fix, because the hang was rare before it.

## Connection pool and the advisory lock (D44, open)

`docs/audit/d41/pool-starvation.txt`, pool size 10, merchant A's lock held by another database session:

| Requests waiting on A's lock | Lock held | Merchant B's payment |
|---|---|---|
| 0 | 5 s | 201 in 202 ms |
| 9 | 5 s | 201 in 42 ms |
| 10 | 5 s | 201 in 4026 ms |
| 30 | 5 s | 201 in 4114 ms |
| 10 | 35 s | **500** after 30034 ms |

Pool exhaustion is real and was introduced by the velocity fix. It did **not** cause D41: that hang predates the lock
and hit a registration.

## Dependency upgrade (not started)

Local Trivy, HIGH and CRITICAL, before any change: **35 Java findings (11 critical)**, **12 npm findings**.

| Java package | Now | Findings (critical) |
|---|---|---|
| tomcat-embed-core | 10.1.54 | 12 (8) |
| spring-webmvc | 6.2.18 | 4 (2) |
| netty-handler | 4.1.132 | 4 (1) |
| jackson-databind / jackson-core | 2.21.2 | 5 / 3 |
| netty-codec, postgresql, spring-data-commons | 4.1.132, 42.7.10, 3.5.11 | 2 each |
| spring-expression | 6.2.18 | 1 |

npm: axios 1.16.1 (7), follow-redirects 1.16.0 (3), form-data 4.0.5 (1), react-router 6.30.3 (1).

- Spring Boot parent is 3.5.14; 3.5.16 exists. It has **not** been checked how many findings it removes. One
  `spring-webmvc` critical lists only 7.0.9 as fixed, so something may need `.trivyignore` with a reason.
- The CI `dependencies` job **will fail** until this is done.
- Trivy must use the local Maven cache (`--offline-scan` with `~/.m2` mounted); letting it download POMs got this IP
  rate limited by Maven Central.

## Next steps, in order

1. Get the owner's decision on the concurrency assertion (below).
2. Finish the loop: `LOG_DIR=<dir> M2_REPO=<dir> docs/audit/d41/loop.sh 30 2cpu <summary>`, run with nothing else
   alongside. Keep the 4 earlier runs in the record.
3. Report: runs passed and failed, the 2-CPU results, pool and advisory lock findings.
4. Run the full suite (baseline), upgrade dependencies, run it again. Own commit, decision record, and state which
   findings triggered it and which versions changed. Keep before and after output.
5. Update "Spring Boot 3.5" version mentions (README tech stack) if needed.
6. Final verification from a fresh clone: `./mvnw test`, `npm ci && npm run build`.
7. Pre-push scan of the whole branch **including history**: gitleaks, and a search for local paths, user names,
   e-mail addresses and host names in `docs/audit/` and everywhere else. Show the results. An earlier gitleaks run
   found only the known README line 286 false positive; **the local-path search has not been done at all**.
   Rewriting history needs the owner's approval.
8. Wait for "go". Push `upgrade/evidence`, open the pull request, confirm CI is green, then break a test on purpose,
   confirm CI goes red, and revert.
9. Stop for the Phase 3 checkpoint.
10. Phase 4 must include two application containers behind a proxy and the cost of the advisory lock.

## Decisions the owner still owes

1. **Concurrency assertion:** change `containsOnly(201, 409)` to "only 201 or 409" (`isSubsetOf`) and keep the
   same-id and one-row checks? It relaxes an assertion, so it needs approval. A separate deterministic test already
   requires `409` while the first request is committing (`IdempotencyCommitTest`).
2. **Pool exhaustion (D44):** recommended: cap in-flight payments per merchant before a connection is taken, plus a
   `lock_timeout` with a retryable error. A larger pool only moves the threshold.
3. **Pull request base:** the remote has no `main`; the default branch is `master` (public repo). Target `master`?
4. At the deployment checkpoint (options still to be proposed): `V9`, the demo accounts and the demo key.
