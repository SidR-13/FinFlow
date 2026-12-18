# 0001: Testcontainers for tests

Date: 2026-12-16. Status: accepted.

## Limitation
The only test, `contextLoads`, needed PostgreSQL and Redis already running on the default ports, and proved no guarantee.

## Evidence
`mvnw test` failed with the containers stopped ([output](../audit/phase0/08-mvn-test-no-infra.txt)). The guarantees
depend on real database behaviour (unique index, row locks, read-committed visibility, commit-time failures) and on
real Redis behaviour (`SET NX`, expiry, being unreachable). The Phase 0 bugs D1 to D3 would not appear against mocks.

## Decision
Testcontainers 1.21.4 (version managed by Spring Boot 3.5.14) with `postgres:16-alpine` and `redis:7-alpine`, the same
images as `docker-compose.yml`. Host ports are random, so tests do not collide with other containers. The app under
test also listens on a random port.

Real Flyway migrations run, then the demo seed rows are truncated, so no test depends on seed data and the scheduler
never calls the seeded external webhook URL.

## Alternatives considered
- **H2 and an in-memory Redis fake:** different locking and SQL; the schema uses PostgreSQL enum types.
- **Reusing `docker-compose.yml`:** fixed ports and persistent volumes; results depend on leftover data.
- **Mocks:** cannot show a race.

## Trade-offs
Docker is required to run tests, and the first run downloads images. Containers are shared across test classes for
speed, so each test creates its own merchant instead of assuming an empty database.
