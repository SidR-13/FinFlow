# API-key requests before and after decision 0012: laptop results

**These are laptop results, not production numbers.** k6, the application, PostgreSQL and Redis shared one Apple M5
laptop (see `environment.txt`). Compare the two columns with each other; do not read either as capacity.

## What was compared

- **Before:** the 72 runs in `bench/results/2026-12-17-laptop/`: bcrypt checked on every API-key request.
- **After:** the 30 runs in this directory, on commit `6efe6c8` and later (`environment.txt`): a successful bcrypt check
  is remembered for 10 minutes ([decision 0012](../../../docs/decisions/0012-api-key-verification-cost.md)).
- Same harness, merchants, seed, history per case, warm-up (15 s), measured phase (45 s) and 3 repetitions, with two
  differences: the load generator may now keep up to 2,000 requests open (was 400), and the integrity query is the
  committed `bench/integrity.sql`. The 200 a second "before" runs queued more requests than 400 so the old cap
  held some back ("not started" in the earlier README); the server's CPU was also saturated then (860% of 1,000%), so
  its completed rate is a limit of the server.
- Only cases that API-key authentication affects were rerun: `a-unique` at 100 to 800 a second (25 and 50 were flat
  before), and the one-merchant and 50-merchant cases at 100 to 400. `b-repeat20` and `c-mixed80read` were not rerun,
  so there is no "after" for them.
- The "after" levels 400 and 800 have no "before", because the old code could not complete them.

## Before and after

Each cell: median (min–max) of the runs. A dash means that label has no runs of the case.

### Completed /s

| Case | Asked /s | before (runs) | after (runs) |
|---|---|---|---|
| a-unique | 100 | 100.0 (3) | 100.0 (3) |
| a-unique | 200 | 133.3 (133.1–134.2) (3) | 200.0 (3) |
| a-unique | 400 | - | 400.0 (3) |
| a-unique | 800 | - | 800.0 (798.7–800.0) (3) |
| d-hot1-apikey | 100 | 100.0 (3) | 100.0 (3) |
| d-hot1-apikey | 200 | 126.4 (121.9–128.3) (3) | 200.0 (3) |
| d-hot1-apikey | 400 | - | 350.7 (344.7–370.6) (3) |
| d-many50-apikey | 100 | 100.0 (3) | 100.0 (3) |
| d-many50-apikey | 200 | 134.5 (131.0–134.8) (3) | 200.0 (3) |
| d-many50-apikey | 400 | - | 400.0 (3) |

### p50 ms

| Case | Asked /s | before (runs) | after (runs) |
|---|---|---|---|
| a-unique | 100 | 72.3 (71.8–74.1) (3) | 5.7 (5.6–5.7) (3) |
| a-unique | 200 | 3015.7 (3000.7–3033.3) (3) | 4.9 (4.8–5.0) (3) |
| a-unique | 400 | - | 5.9 (5.8–6.0) (3) |
| a-unique | 800 | - | 10.5 (10.2–12.3) (3) |
| d-hot1-apikey | 100 | 72.5 (72.5–74.8) (3) | 5.7 (5.7–5.9) (3) |
| d-hot1-apikey | 200 | 3267.6 (3209.4–3346.3) (3) | 6.6 (5.4–6.6) (3) |
| d-hot1-apikey | 400 | - | 3841.6 (1515.8–3947.0) (3) |
| d-many50-apikey | 100 | 71.9 (71.6–72.2) (3) | 5.9 (5.5–5.9) (3) |
| d-many50-apikey | 200 | 3006.0 (2987.3–3075.5) (3) | 5.0 (4.7–5.1) (3) |
| d-many50-apikey | 400 | - | 5.7 (5.5–7.7) (3) |

### p95 ms

| Case | Asked /s | before (runs) | after (runs) |
|---|---|---|---|
| a-unique | 100 | 83.3 (80.8–516.3) (3) | 6.9 (6.9–7.0) (3) |
| a-unique | 200 | 3576.7 (3575.6–3623.0) (3) | 6.9 (6.7–7.1) (3) |
| a-unique | 400 | - | 9.3 (9.2–9.4) (3) |
| a-unique | 800 | - | 18.0 (18.0–54.5) (3) |
| d-hot1-apikey | 100 | 82.2 (82.0–107.0) (3) | 7.0 (6.8–7.2) (3) |
| d-hot1-apikey | 200 | 3427.2 (3314.7–3701.4) (3) | 9.1 (8.3–9.2) (3) |
| d-hot1-apikey | 400 | - | 6806.6 (5409.2–7549.9) (3) |
| d-many50-apikey | 100 | 81.1 (80.9–84.2) (3) | 7.2 (7.1–7.2) (3) |
| d-many50-apikey | 200 | 3580.7 (3523.0–3635.9) (3) | 7.0 (6.7–7.7) (3) |
| d-many50-apikey | 400 | - | 9.2 (9.0–12.4) (3) |

### p99 ms

| Case | Asked /s | before (runs) | after (runs) |
|---|---|---|---|
| a-unique | 100 | 91.9 (89.2–795.8) (3) | 9.1 (9.0–9.4) (3) |
| a-unique | 200 | 3929.4 (3864.4–3964.5) (3) | 9.8 (9.3–9.8) (3) |
| a-unique | 400 | - | 12.4 (11.9–12.5) (3) |
| a-unique | 800 | - | 31.5 (23.9–289.7) (3) |
| d-hot1-apikey | 100 | 102.6 (90.3–224.7) (3) | 9.5 (8.8–9.6) (3) |
| d-hot1-apikey | 200 | 3457.1 (3332.6–3766.5) (3) | 13.1 (12.7–17.4) (3) |
| d-hot1-apikey | 400 | - | 7225.6 (5808.8–8144.0) (3) |
| d-many50-apikey | 100 | 99.8 (90.8–114.3) (3) | 9.6 (9.5–9.8) (3) |
| d-many50-apikey | 200 | 3896.1 (3784.9–3963.8) (3) | 9.7 (9.1–11.7) (3) |
| d-many50-apikey | 400 | - | 12.2 (12.0–16.5) (3) |

### CPU %

| Case | Asked /s | before (runs) | after (runs) |
|---|---|---|---|
| a-unique | 100 | 636 (626–649) (3) | 12 (12–16) (3) |
| a-unique | 200 | 860 (841–861) (3) | 14 (13–16) (3) |
| a-unique | 400 | - | 21 (21–29) (3) |
| a-unique | 800 | - | 74 (66–79) (3) |
| d-hot1-apikey | 100 | 630 (628–639) (3) | 16 (15–16) (3) |
| d-hot1-apikey | 200 | 813 (770–828) (3) | 20 (19–21) (3) |
| d-hot1-apikey | 400 | - | 19 (18–21) (3) |
| d-many50-apikey | 100 | 629 (627–629) (3) | 12 (12–13) (3) |
| d-many50-apikey | 200 | 859 (839–860) (3) | 15 (14–16) (3) |
| d-many50-apikey | 400 | - | 21 (21–27) (3) |

## What these results show

1. **The API-key check no longer decides the result.** With 20 merchants, 200 requests a second went from 133
   completed with p50 3.0 s to 200 completed with p50 4.9 ms and p99 9.8 ms. At 100 a second, p50 fell from 72 to 5.7 ms.
   CPU use fell from 636% to 12% at 100 a second.
2. **Not saturated up to 800 a second** (20 merchants, API keys): all 800 a second completed, p50 10.5 ms, p99 31.5 ms
   (24–290 ms over three runs). The limit of this setup was not reached; the 800 a second case has the connection
   pool full (maximum 10, mean 6.5), the first sign of strain.
3. **One merchant saturates; 50 merchants did not (at 400 a second).** With one merchant, 200 a second was fine (p99
   13 ms) but 400 a second **saturated**: about 351 completed a second (345–371), p50 3.8 s (1.5–3.9 s), p99 7.2 s. With 50
   merchants the same 400 a second completed in full with p99 12 ms. CPU was 19%, so the server was not CPU bound; on
   average 1.6 connections waited on the merchant's lock. The single-merchant limit therefore comes from work that is
   serialised per merchant, and this test does not say which part. That is step 4. No request was answered 429 or
   with an error, although many waited longer than the 2 s permit wait; I have not found where that time was spent.
   The generator's cap was not the limit this time (the 400 a second case needed about 1,500 open requests of 2,000).
4. **Webhooks pile up faster than they are sent.** After the 800 a second runs the webhook queue took 114 to 117 s
   to clear, and 32 to 49 s after 400 a second runs.
5. **Integrity held.** Over the 30 runs: no duplicate keys, and every succeeded payment has exactly two ledger entries
   (one debit).

## Limits

- One machine, three repetitions, one seed. The load generator and database used the same CPUs.
- One run at 800 a second had p99 290 ms and p95 54 ms against 24 and 18 ms in the other two. Not investigated.
- Revocation: the cache does not delay it; that is covered by `ApiKeyTest`, not by these runs.
- The first request with each key after a restart still takes about 50 ms; the harness warms the JVM and these
  runs include a 15 s warm-up at the same rate, so a cold start is not measured here.

## All "after" results

Runs: 30. Each cell: median (min–max) of the repetitions.

### Throughput and latency

| Case | Asked /s | Runs | Completed /s | Not started | p50 ms | p95 ms | p99 ms |
|---|---|---|---|---|---|---|---|
| a-unique | 100 | 3 | 100.0 | 0 | 5.7 (5.6–5.7) | 6.9 (6.9–7.0) | 9.1 (9.0–9.4) |
| a-unique | 200 | 3 | 200.0 | 0 | 4.9 (4.8–5.0) | 6.9 (6.7–7.1) | 9.8 (9.3–9.8) |
| a-unique | 400 | 3 | 400.0 | 0 | 5.9 (5.8–6.0) | 9.3 (9.2–9.4) | 12.4 (11.9–12.5) |
| a-unique | 800 | 3 | 800.0 (798.7–800.0) | 0 (0–59) | 10.5 (10.2–12.3) | 18.0 (18.0–54.5) | 31.5 (23.9–289.7) |
| d-hot1-apikey | 100 | 3 | 100.0 | 0 | 5.7 (5.7–5.9) | 7.0 (6.8–7.2) | 9.5 (8.8–9.6) |
| d-hot1-apikey | 200 | 3 | 200.0 | 0 | 6.6 (5.4–6.6) | 9.1 (8.3–9.2) | 13.1 (12.7–17.4) |
| d-hot1-apikey | 400 | 3 | 350.7 (344.7–370.6) | 2217 (1321–2490) | 3841.6 (1515.8–3947.0) | 6806.6 (5409.2–7549.9) | 7225.6 (5808.8–8144.0) |
| d-many50-apikey | 100 | 3 | 100.0 | 0 | 5.9 (5.5–5.9) | 7.2 (7.1–7.2) | 9.6 (9.5–9.8) |
| d-many50-apikey | 200 | 3 | 200.0 | 0 | 5.0 (4.7–5.1) | 7.0 (6.7–7.7) | 9.7 (9.1–11.7) |
| d-many50-apikey | 400 | 3 | 400.0 | 0 | 5.7 (5.5–7.7) | 9.2 (9.0–12.4) | 12.2 (12.0–16.5) |

### Errors and rejections (counts per run)

| Case | Asked /s | Runs | Error % | 201/200 | 409 | 429 busy | 429 other | Repeated keys sent |
|---|---|---|---|---|---|---|---|---|
| a-unique | 100 | 3 | 0.00 | 4501 | 0 | 0 | 0 | 0 |
| a-unique | 200 | 3 | 0.00 | 9000 (9000–9001) | 0 | 0 | 0 | 0 |
| a-unique | 400 | 3 | 0.00 | 18001 | 0 | 0 | 0 | 0 |
| a-unique | 800 | 3 | 0.00 | 36000 (35941–36001) | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 100 | 3 | 0.00 | 4501 (4500–4501) | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 200 | 3 | 0.00 | 9001 (9000–9001) | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 400 | 3 | 0.00 | 15783 (15510–16679) | 0 | 0 | 0 | 0 |
| d-many50-apikey | 100 | 3 | 0.00 | 4501 (4500–4501) | 0 | 0 | 0 | 0 |
| d-many50-apikey | 200 | 3 | 0.00 | 9001 (9000–9001) | 0 | 0 | 0 | 0 |
| d-many50-apikey | 400 | 3 | 0.00 | 18001 (18000–18001) | 0 | 0 | 0 | 0 |

### Database connections and CPU (sampled every 250 ms and 1 s)

| Case | Asked /s | Runs | In use, mean | In use, max | Waiting on merchant lock, mean | max | Other lock waits, mean | App CPU % (100 = one core) | Webhook queue drain after run, s |
|---|---|---|---|---|---|---|---|---|---|
| a-unique | 100 | 3 | 0.19 (0.18–0.59) | 2 (1–3) | 0.00 | 0 | 0.00 | 12 (12–16) | 8 (8–10) |
| a-unique | 200 | 3 | 1.11 (0.61–1.26) | 2 (2–3) | 0.00 | 0 | 0.00 (0.00–0.01) | 14 (13–16) | 16 |
| a-unique | 400 | 3 | 1.86 (1.76–2.19) | 5 (4–5) | 0.02 | 1 | 0.00 | 21 (21–29) | 45 (45–46) |
| a-unique | 800 | 3 | 6.45 (6.39–7.34) | 10 | 0.37 (0.31–0.50) | 3 (3–4) | 0.00 (0.00–0.01) | 74 (66–79) | 116 (114–117) |
| d-hot1-apikey | 100 | 3 | 1.07 (1.03–1.13) | 2 | 0.00 | 0 | 0.00 | 16 (15–16) | 10 (8–10) |
| d-hot1-apikey | 200 | 3 | 0.96 (0.83–1.11) | 4 (4–5) | 0.03 (0.01–0.03) | 2 (1–2) | 0.00 | 20 (19–21) | 17 (16–17) |
| d-hot1-apikey | 400 | 3 | 3.44 (3.24–3.46) | 5 | 1.64 (1.55–1.67) | 2 | 0.00 | 19 (18–21) | 32 (32–37) |
| d-many50-apikey | 100 | 3 | 0.26 (0.17–0.43) | 2 (1–4) | 0.00 | 0 | 0.00 | 12 (12–13) | 10 |
| d-many50-apikey | 200 | 3 | 1.12 (0.63–1.27) | 2 (2–4) | 0.00 | 0 | 0.00 | 15 (14–16) | 16 (16–17) |
| d-many50-apikey | 400 | 3 | 1.62 (1.62–2.48) | 5 (5–9) | 0.01 (0.00–0.03) | 1 (0–2) | 0.00 | 21 (21–27) | 46 (45–49) |

### Integrity (committed query `bench/integrity.sql`), summed over these runs

- Duplicate (merchant, idempotency key) rows: 0
- Succeeded payments without exactly two ledger entries: 0
- Succeeded payments without exactly one debit: 0
- Payment rows created: 515586
- Requests completed in the measured phases: 385431
- Requests answered with an error: 0
