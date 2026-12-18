# 0008: Playwright for browser checks of the signed-in pages

## Limitation

The frontend had no automated tests, so nothing covered the signed-in pages.

## Evidence

The React Router 6 to 7 upgrade ([0007](0007-react-router-7.md)) was verified only by a build and by signed-out
redirects. The first browser run of the signed-in pages found a blank dashboard chart that the build could not show
(`docs/audit/e2e/run-before-fixes.txt`; after the fixes, `run.txt`).

## Decision

Add `@playwright/test` as a development dependency. The script is in `finflow-frontend/e2e/` and runs with
`npm run e2e` against an app that is already up (`./dev.sh`). One test per checklist item, no retries. Each test fails
on any console error or failed request that it has not declared as expected.

Plain function tests (`npm test`, in `finflow-frontend/unit/`) use the same runner without a browser or a running app, and run
in CI. No second test framework is added.

## Alternative considered

A manual click-through. It costs nothing to set up, but it has to be repeated after every change and leaves no evidence.

## Trade-offs

- It needs a browser download (`npx playwright install chromium`) and a running app, so it is not part of CI yet.
- It writes to whatever database the app uses: payments, refunds, an API key, and the demo merchant's webhook settings,
  which it leaves pointing at a local test receiver. **Run it against local seeded data only.**
- The 429 test takes the merchant's lock through `docker exec finflow-postgres`, so it works only with the local
  Compose setup.
