# 0006: Dependency upgrades for high and critical findings

## Trigger

The CI dependency job (Trivy, HIGH and CRITICAL) would fail on the branch as it stood.

## Java

35 findings, 11 critical (`docs/audit/deps/java-trivy-before.txt`), the largest group in Tomcat 10.1.54.

| Component | Before | After | Why this version |
|---|---|---|---|
| Spring Boot parent | 3.5.14 | 3.5.16 | Newest 3.5 release; brings Spring Framework 6.2.19 and Spring Data 2025.0.13 |
| Tomcat | 10.1.54 | 10.1.63 | 3.5.16 manages 10.1.55; fixes need 10.1.59 |
| Netty | 4.1.132 | 4.1.142 | 3.5.16 manages 4.1.135; fixes need 4.1.137 |
| Jackson BOM | 2.21.2 | 2.21.10 | 3.5.16 manages 2.21.4; fixes need 2.21.7 |
| PostgreSQL driver | 42.7.10 | 42.7.15 | 3.5.16 manages 42.7.11; fixes need 42.7.12 |

After: 2 findings (`docs/audit/deps/java-trivy-after.txt`). Tests: 81 of 81 before and after
(`java-tests-before.txt`, `java-tests-after.txt`).

## Ignored

CVE-2026-47884 and CVE-2026-47890 in `spring-webmvc`. Neither condition for them is met by this application; reasons and
expiry dates are in `.trivyignore`. When they expire, CI fails again and forces a new look.

## Alternative considered

Spring Boot 4 / Spring Framework 7 would remove the two ignored entries. It is a major upgrade (Jakarta EE 11, Jackson 3,
Spring Security 7) for two findings that do not apply here, so it is left for separate work.

## Trade-off

The four version overrides are now ours to maintain. Each should be removed once the parent manages that version or a
later one.

## npm

12 high findings (`docs/audit/deps/npm-trivy-before.txt`), after: 0 (`npm-trivy-after.txt`).

| Package | Before | After |
|---|---|---|
| axios | 1.16.1 | 1.22.0 |
| follow-redirects | 1.16.0 | 1.16.3 |
| form-data | 4.0.5 | 4.0.7 |
| react-router / react-router-dom | 6.30.3 | 7.18.8 |

React Router needed a major upgrade ([0007](0007-react-router-7.md)): the last finding is fixed only from 7.18.3. The app uses the declarative router and
had already set both version 7 future flags, so the only code change is removing them. Version 7 needs Node 20 or later.

The frontend has no automated tests. Before and after, the check is `npm ci && npm run build`
(`npm-build-before.txt`, `npm-build-after.txt`), and after it, signed-out routes in headless Chrome. **The signed-in
pages have not been exercised in a browser.**
