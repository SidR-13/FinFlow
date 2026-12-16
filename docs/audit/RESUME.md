# Where the work stands

Updated 2026-12-16. Branch `upgrade/evidence`, pushed, pull request 1 open against `master` and not merged. The upgrade brief is kept locally and is not committed
(it is listed in `.git/info/exclude`).

## Working rules

- Never weaken a test. Never invent numbers; save the output of every run.
- One bug per commit, failing test first.
- Push only `upgrade/evidence`, never the backup branch, and do not merge without being told to.
- Do not touch `V9__reseed_data.sql` before the deployment checkpoint.
- The demo API key is acceptable only for a sandbox with seeded fake data.
- Checkpoints: after Phase 3 is green, and again before deployment.

## Done

| Phase | State |
|---|---|
| 0 audit | `docs/claim-map.md`, `docs/discrepancies.md` |
| 1 harness | Testcontainers, random ports |
| 2 guarantees | C1 to C7 tested; `422` for a reused key with a different body; per-merchant in-flight limit (decision 0005) |
| 3 CI | Workflow, gitleaks, Trivy, badge, dependency upgrades (decisions 0004, 0006, 0007). Green on GitHub; a deliberately broken test turned it red, and was reverted |

## Latest results

At commit `635bb55`:

- Backend: 90 of 90 in a fresh clone (`docs/audit/e2e/backend-tests.txt`) and in 3 of 3 runs on 2 CPUs
  (`docs/audit/d41/loop-2cpu-full-3-final.txt`).
- Idempotency tests on 2 CPUs: 20 of 20 runs (`docs/audit/d41/loop-2cpu-narrow-20-final.txt`).
- Frontend: `npm test` 5 of 5; browser checklist 10 of 10 (`docs/audit/e2e/run.txt`, decision 0008).
- Trivy HIGH and CRITICAL: Java 35 to 2 (both ignored until 2027-03-16), npm 12 to 0.

## Next steps

1. Owner reviews and merges the pull request.
2. Phase 3 checkpoint.
3. Phase 4: must include two application containers behind a proxy and the cost of the advisory lock.

## Open items

- The browser checklist is not part of CI.
- The dashboard chart covers the newest 100 payments only.
- CI cancels the other Node versions when one fails (matrix `fail-fast`).
- Revoking an API key does not close a metrics stream already open (decision 0009).
- At the deployment checkpoint, propose options for `V9`, the demo accounts and the demo key.
