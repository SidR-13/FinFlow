# 0004: GitHub Actions, gitleaks and Trivy

Date: 2026-12-16. Status: accepted.

## Limitation
Nothing ran the tests or looked for secrets or vulnerable dependencies when code changed.

## Evidence
The frontend production build had been broken without notice ([Phase 0](../audit/phase0/03-frontend-build.txt)).
The first local Trivy run found 35 high or critical findings in Java dependencies and 12 in npm packages.

## Decision
GitHub Actions with four jobs: backend tests, frontend build, gitleaks over the full history, and Trivy for high and
critical findings. The scanners run from version-tagged images, so the same commands work on a laptop.

The brief suggested service containers. The tests use Testcontainers instead, so CI and local runs are identical.

## Alternatives considered
- **Dependabot alerts only:** reports problems but does not fail a pull request.
- **OWASP Dependency-Check:** needs a large NVD download and an API key to be quick.
- **Third-party scanner actions:** one more party that runs code in the workflow.

## Trade-offs
- A newly published advisory can turn an unchanged branch red. Accepted findings go in `.trivyignore` with a reason.
- Images are pinned by tag, not by digest.
