# Where the work stands

Updated 2026-12-20. Pull requests 1 to 7 are merged into `master`. Phases 0 to 4 and the final verification (phase 7)
are done. Phase 5, the deployment checkpoint, has not been started.

## Working rules

- Never weaken a test. Never invent numbers; save the output of every run.
- One bug per commit, failing test first.
- Push only through `scripts/prepush-scan.sh --push origin`; never push `master` directly, never force-push, never
  push all branches or tags. Do not delete `backup/evidence-before-rewrite`.
- Do not touch `V9__reseed_data.sql` before the deployment checkpoint. Never edit an applied migration.
- The demo API key is acceptable only for a sandbox with seeded fake data.
- Results are laptop results. No claim about production, deployment or multiple running instances.

## Merged

| Pull request | Merge commit | What |
|---|---|---|
| 1 | `828d70a` | tests and CI for the guarantees |
| 2 | `68b3276` | phase 4: webhook claim, load test, API-key check cost, timestamp precision fix |
| 3 | `cc28c77` | README rewrite, `docs/API.md`, licence, status file |
| 4 | `68408b4` | code-quality pass: Spotless, ESLint and Prettier, Javadoc, why-comments; compiled classes and the production bundle unchanged |
| 5 | `eb3b049` | README limitation: the browser check assumes the default container name |
| 6 | `9f95dee` | `scripts/demo.sh`, `scripts/demo-walkthrough.sh`, the README GIFs |
| 7 | `85cbbe9` | phase 7 verification evidence, claims-audit wording, this file |

## Latest results

- Backend 111 tests, frontend 8, browser checks 10 (CI reported 111 on the code-quality and demo pull requests;
  the browser checks are run by hand and are not part of CI).
- Phase 7 on `9f95dee` (merged in pull request 7) (`docs/audit/phase7/README.md`): fresh clone followed the README quick start and the demo
  scripts; CI went red on Backend tests only when one test was broken on purpose; one benchmark case re-run and
  inside the recorded results; two deliberate breaks each failed a test; every README claim compared with its source.
- Trivy HIGH and CRITICAL: two Java findings accepted until 2027-03-16 (`.trivyignore`), npm none.

## Next steps

1. Phase 5 (deployment checkpoint): the owner decides what to do about `V9`, the demo accounts and the demo key.
   Nothing has been deployed and no account has been created anywhere.
2. Future work, deferred by the owner and listed in the README: two application containers behind a proxy; the cost of
   the lock, the in-flight limit and the metrics stream; failure experiments under load; test tidy-up (`DIAG` block in
   `ApiClient`, `test-data.ps1`).

## Open items

- The browser checks are not part of CI, and check 10 assumes the default Compose container name.
- Three behaviours are in the code but no test covers them: rate limiting failing open while Redis is down, an invalid
  payment state change throwing, and events for a merchant with no webhook URL being marked `DELIVERED`.
- The dashboard chart covers the newest 100 payments only.
- Revoking an API key does not close a metrics stream already open (decision 0009).
- Payments sent with a dashboard token are not limited per minute (documented as API-key-only,
  `docs/audit/phase4/rate-limit-dashboard-token.md`).
- Open discrepancies are in `docs/discrepancies.md`.
