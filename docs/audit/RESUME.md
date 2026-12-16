# Where the work stands

Updated 2026-12-16. Branch `upgrade/evidence`, **not pushed**. The upgrade brief is kept locally and is not committed
(it is listed in `.git/info/exclude`).

## Working rules

- Never weaken a test. Never invent numbers; save the output of every run.
- One bug per commit, failing test first.
- **Do not push until told to.** Then push `upgrade/evidence` and open a pull request to `master`, the default branch.
- Do not touch `V9__reseed_data.sql` before the deployment checkpoint.
- The demo API key is acceptable only for a sandbox with seeded fake data.
- Checkpoints: after Phase 3 is green, and again before deployment.

## Done

| Phase | State |
|---|---|
| 0 audit | `docs/claim-map.md`, `docs/discrepancies.md` |
| 1 harness | Testcontainers, random ports |
| 2 guarantees | C1 to C7 tested; `422` for a reused key with a different body; per-merchant in-flight limit (decision 0005) |
| 3 CI | Workflow, gitleaks, Trivy, badge, dependency upgrades (decisions 0004, 0006, 0007). **Never run on GitHub** |

## Latest results (`docs/audit/deps/`)

- Full suite: 82 of 82 natively, from a fresh clone, and in 10 of 10 runs on 2 CPUs (`loop-2cpu-final-10.txt`).
- An earlier 5-run loop had 1 failure in the two-instance test, since fixed (`loop-2cpu-final-5.txt`).
- Trivy HIGH and CRITICAL: Java 35 to 2 (both ignored until 2027-03-16), npm 12 to 0.

## Next steps

1. Owner reviews the pre-push scan and says "go".
2. Push `upgrade/evidence`, open the pull request, confirm CI is green.
3. Break a test on purpose, confirm CI goes red, revert.
4. Stop for the Phase 3 checkpoint.
5. Phase 4: must include two application containers behind a proxy and the cost of the advisory lock.

## Open items

- The owner is clicking through the signed-in frontend pages; not exercised in a browser since the React Router 7 upgrade.
- At the deployment checkpoint, propose options for `V9`, the demo accounts and the demo key.
- The local commits were rewritten before the first push (author identity, and old notes scrubbed). The final tree did
  not change. The pre-rewrite commits are on the local branch `backup/evidence-before-rewrite`, which must not be pushed.
