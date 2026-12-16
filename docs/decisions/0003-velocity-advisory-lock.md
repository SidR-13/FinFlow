# 0003: Per-merchant advisory lock for the velocity rule

Date: 2026-12-16. Status: accepted.

## Limitation
The velocity rule counts committed payments, so simultaneous payments did not see each other and slipped past it.

## Evidence
30 simultaneous $10,000 payments: more than the allowed 10 succeeded, up to 15 in five trials
([run 22](../audit/phase2/22-velocity-race-red.txt)).

## Decision
Take `pg_advisory_xact_lock` on a hash of the merchant id before counting. PostgreSQL releases it at commit or
rollback, so payments of one merchant are scored and inserted one at a time. Other merchants are not affected.

## Alternatives considered
- **Counter in Redis:** atomic and faster, but velocity would stop being enforced when Redis is down or hung.
- **`SELECT ... FOR UPDATE` on the merchant row:** same effect, but it ties fraud scoring to the merchant record.
- **SERIALIZABLE isolation:** needs retry handling for serialization failures.

## Trade-offs
- One merchant's payment throughput is limited to one transaction at a time. Phase 4 has to measure this.
- Waiting requests hold a database connection (pool of 10), so a burst from one merchant can delay others.
- Two merchants whose hashes collide would share a lock: slower, still correct.
