# Phase 0 evidence

Commit audited: `3e74f06`. Run on 2026-12-16, macOS (arm64), Temurin 21.0.12.1, Docker 29.7.2, Node 26.8.1.

## How to reproduce

```bash
git clone <repo> FinFlow && cd FinFlow
docker compose -p finflow-audit -f docker-compose.yml -f docs/audit/phase0/compose.audit.yml up -d
cp finflow-backend/src/main/resources/application-local.yml.example \
   finflow-backend/src/main/resources/application-local.yml
cd finflow-backend
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8081 sh mvnw -Dmaven.repo.local=<empty dir> spring-boot:run
# second shell, repo root
python3 -I docs/audit/phase0/probe.py
python3 -I docs/audit/phase0/burst.py
```

Deviations from the README steps: `sh mvnw` (the file is not executable), port 8081 (8080 was in use), and a
separate Compose project so existing volumes were not reused. `compose.audit.yml` is needed only if the
default FinFlow containers already exist. The clone at the path above must include this directory.
`burst.py` differs from the script that was run only in how it locates `probe.py`.

## Files

| File | Content |
|---|---|
| 01 | `./mvnw` permission failure |
| 02 | backend boot and migration excerpt, plus unique-constraint violations logged during the probes |
| 03 | `npm ci && npm run build` |
| 04 | `probe.py` output |
| 05 | 20 bursts of 100 same-key requests |
| 06 | cached payment id compared with database id for two broken keys |
| 07, 08 | `mvnw test` with and without Postgres and Redis |
| 09 | gitleaks over git history |
| 10 | `npm run dev` |

These are exploratory probes, not the acceptance tests. Race-dependent counts vary between runs.
