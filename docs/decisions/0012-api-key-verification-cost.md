# 0012: Do not repeat the bcrypt check of an API key on every request

## Problem

A payment sent with an API key took about 60 ms; the same payment sent with a dashboard token took about 4 ms
([load test](../../bench/results/2026-12-17-laptop/README.md)). Every request checked the key with bcrypt, and that
check set the ceiling: on this laptop the application completed about 130 API-key requests a second, whatever more was
asked.

## Evidence that bcrypt is the cost (laptop, not production)

- `BCryptPasswordEncoder.matches` on its own, one thread, strength 10 (the application's setting): **median 51.3 ms**
  (`bench/results/2026-12-17-profile/bcrypt-timing.txt`). Strength 12 took 205 ms and strength 4 took 0.9 ms.
- A Java Flight Recorder profile of the running application at 50 API-key requests a second: **98.6% of the samples of
  running Java code had bcrypt on the stack**; payment creation had 0.3%
  (`bench/results/2026-12-17-profile/jfr-summary-api-key-50rps.txt`). The recorder samples running Java code only, not
  time spent waiting for the database.
- Under load CPU use was 5.4 to 6.4 cores per 100 requests a second with API keys and under 0.2 with tokens.

## Options

| Option | How it works | For | Against |
|---|---|---|---|
| **(a) bcrypt, plus a short-lived memory of successful checks** | Keep the stored bcrypt hash. After a key matches its hash, remember `SHA-256(key) + hash` for 10 minutes in a bounded in-memory map. The key is still read from the database on every request | No migration, no new secret. Revocation is still immediate (the `active` flag is read each request). The stored format and its claim are unchanged | The first request with a key on each instance, and every request with a wrong key, still pay 50 ms. A SHA-256 digest of recently used keys sits in memory for up to 10 minutes. One cache per instance |
| (b) HMAC-SHA-256 with a server-side secret instead of bcrypt | Store `HMAC(secret, key)`; verify in microseconds | Fast for every request, wrong keys too. A stolen database alone does not allow checking guesses | Existing keys are bcrypt hashes and cannot be converted without the raw keys, so two formats would live side by side. A secret to store, rotate and keep identical on every instance; losing it invalidates all keys. A change to the stored-key claim |
| (c) Lower the bcrypt cost | Strength 4 takes 0.9 ms | One line | The same encoder hashes dashboard passwords, so they would be weakened too; keys would be 64 times cheaper to guess if the database leaked. **Rejected** |

Keys are 192 random bits, so bcrypt's slowness does not protect them from guessing the way it protects passwords.
That is why (b) would be safe in principle. It is not chosen because of the migration and the secret, which a
deployment would have to carry.

## Decision

Option (a): `VerifiedKeyCache`. Settings: `app.api-key.verified-cache-ttl` (10 minutes; `0` turns it off) and
`app.api-key.verified-cache-max-entries` (10,000, oldest dropped first).

## What it changes about the security claim

- Unchanged: keys are stored only as bcrypt hashes with a 16-character prefix; a wrong key is rejected; a revoked or
  replaced key is rejected on the next request (`ApiKeyTest.aKeyThatWorkedIsRejectedAtOnceWhenItIsRevoked`).
- New: while the application runs, a SHA-256 digest of each key used in the last 10 minutes is in memory. Someone who
  could read the process memory could already read the raw keys of requests in flight. The digest cannot be used to
  authenticate, because a request must present the key itself.
- Not improved: a flood of requests with wrong keys still costs 50 ms of CPU each. Nothing limits them, since the
  per-minute limit applies after the key is accepted. That was already so.

## Trade-offs and limits

- Each request still reads the key from the database and updates its `last_used_at`; these now matter more.
- A cold instance pays bcrypt once per key, so the first requests after a restart are slow.
- The measured effect is in `bench/results/2026-12-17-after/README.md` (laptop results, 3 runs each):

| 20 merchants, API key | Completed /s | p50 | p99 |
|---|---|---|---|
| 100 a second, before | 100 | 72 ms | 92 ms |
| 100 a second, after | 100 | 5.7 ms | 9.1 ms |
| 200 a second, before (saturated) | 133 | 3.0 s | 3.9 s |
| 200 a second, after | 200 | 4.9 ms | 9.8 ms |
| 800 a second, after (not saturated) | 800 | 10.5 ms | 31.5 ms |
