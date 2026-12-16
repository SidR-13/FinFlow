# 0007: Upgrade React Router from 6 to 7

## Limitation

React Router 6.30.3 had a high-severity finding (CVE-2026-139998, denial of service through route matching).

## Evidence

Trivy still reported it on 6.30.6, the newest 6.x tried, with fixes listed only in 7.18.3 and 8.3.1
(see [0006](0006-dependency-upgrades.md) and `docs/audit/deps/npm-trivy-before.txt`).

## Decision

Upgrade `react-router-dom` to 7.18.8.

## Alternatives considered

- **Stay on 6 and ignore the finding.** A fix exists, so an ignore entry would only postpone the work.
- **Go to 8.** A larger step than needed to clear the finding.

## Trade-offs

- Node 20 or later is now required. `package.json` declares it, and CI builds on 20 and 22. Node 20 itself reached its
  end of life in April 2026, so 22 or later is the better choice for running it.
- The only code change was removing the two `future` flags, which are the default behaviour in 7.
- The frontend has no automated tests. The build and the signed-out redirects were checked; the signed-in pages need a
  manual click-through.
