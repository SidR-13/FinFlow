# Load test, 2026-12-17: laptop results

**These are laptop results, not production numbers.** The load generator (k6), the application, PostgreSQL and Redis
all ran on one Apple M5 laptop with 10 CPUs, and other programs were running (see `environment.txt`). Use them to
compare cases with each other. Nothing here says what production would do.

## What was run

- Command: `python3 -I bench/run.py bench/results/2026-12-17-laptop`. Code at the commit named in `environment.txt`
  (the harness is `bench/load.js` and `bench/run.py`; decision record `docs/decisions/0011-load-testing-with-k6.md`).
- One application instance on the host, with a pool of 10 database connections, 3 payments in flight per merchant,
  and the per-minute rate limit raised so that it does not decide the results. PostgreSQL 16 and Redis 7 in
  containers with no CPU or memory limits.
- Each run: a 15 s warm-up, a 5 s gap, then **45 s measured**, at a fixed number of requests started per second
  (k6 `constant-arrival-rate`, up to 400 concurrent requests). The JVM was warmed up beforehand with two discarded runs.
- Before each run the payment, ledger and webhook tables were emptied, Redis was flushed, and the scheduler's webhook
  queue was allowed to drain. Cases a to c start with 1,000 earlier payments per merchant. Case d starts empty.
- Fixed seed 42: which merchant, which key and which requests repeat depend only on the seed and the request number.
  Timing still differs between runs.
- **3 repetitions** of every case, interleaved. Cells show the median, then (smallest–largest).

| Case | What it does |
|---|---|
| a-unique | Create payments, every idempotency key new, 20 merchants |
| b-repeat20 | About 20% of requests repeat a key sent 1 to 20 requests earlier (same merchant and body), 20 merchants |
| c-mixed80read | 80% list payments (20 per page), 20% create, 20 merchants |
| d-hot1, d-many50 | The same creates sent to 1 merchant or spread over 50 merchants. `-apikey` authenticates with an API key, `-jwt` with a dashboard token |

The `-jwt` cases exist because API key authentication checks the key with bcrypt on every request. That check turned out
to dominate, and it hides the merchant lock. Cases a to c, and `d-*-apikey`, use API keys, which is how payment
clients are meant to call the API.

## Results

Runs: 72. Each cell: median (min–max) of the repetitions.

### Throughput and latency

| Case | Asked /s | Completed /s | Not started | p50 ms | p95 ms | p99 ms |
|---|---|---|---|---|---|---|
| a-unique | 25 | 25.0 | 0 | 62.4 (61.6–63.7) | 65.0 (64.3–81.3) | 67.1 (66.2–116.5) |
| a-unique | 50 | 50.0 | 0 | 60.5 (60.3–61.1) | 63.3 (63.1–67.6) | 66.6 (66.3–73.9) |
| a-unique | 100 | 100.0 | 0 | 72.3 (71.8–74.1) | 83.3 (80.8–516.3) | 91.9 (89.2–795.8) |
| a-unique | 200 | 133.3 (133.1–134.2) | 3000 (2960–3012) | 3015.7 (3000.7–3033.3) | 3576.7 (3575.6–3623.0) | 3929.4 (3864.4–3964.5) |
| b-repeat20 | 25 | 25.0 | 0 | 61.6 (61.4–61.9) | 65.1 (64.9–65.8) | 68.9 (66.1–71.1) |
| b-repeat20 | 50 | 50.0 | 0 | 60.2 (60.2–60.3) | 63.0 (62.8–63.9) | 65.8 (65.4–67.7) |
| b-repeat20 | 100 | 100.0 | 0 | 71.2 (71.1–71.4) | 83.2 (81.5–89.5) | 105.9 (102.7–311.8) |
| b-repeat20 | 200 | 129.7 (129.5–136.4) | 3163 (2863–3171) | 3121.4 (2975.3–3176.2) | 3645.6 (3429.8–3660.9) | 3863.0 (3760.8–3864.8) |
| c-mixed80read | 25 | 25.0 | 0 | 59.7 (59.6–59.7) | 64.3 (64.1–64.6) | 65.6 (65.5–66.5) |
| c-mixed80read | 50 | 50.0 | 0 | 57.6 (57.6–57.8) | 62.1 (61.1–62.9) | 71.0 (64.3–72.5) |
| c-mixed80read | 100 | 100.0 | 0 | 68.5 (68.3–69.4) | 80.9 (79.1–81.8) | 101.9 (98.0–158.4) |
| c-mixed80read | 200 | 136.1 (133.9–138.2) | 2874 (2779–2973) | 3003.6 (2947.6–3043.5) | 3362.5 (3272.7–3381.0) | 3517.2 (3427.5–3522.9) |
| d-hot1-apikey | 50 | 50.0 | 0 | 60.5 (60.4–61.0) | 63.7 (63.1–70.5) | 69.6 (66.2–89.0) |
| d-hot1-apikey | 100 | 100.0 | 0 | 72.5 (72.5–74.8) | 82.2 (82.0–107.0) | 102.6 (90.3–224.7) |
| d-hot1-apikey | 200 | 126.4 (121.9–128.3) | 3313 (3226–3513) | 3267.6 (3209.4–3346.3) | 3427.2 (3314.7–3701.4) | 3457.1 (3332.6–3766.5) |
| d-hot1-jwt | 100 | 100.0 | 0 | 4.3 (4.3–4.7) | 5.2 (5.1–5.7) | 7.1 (7.0–8.2) |
| d-hot1-jwt | 200 | 200.0 | 0 | 4.3 (4.0–4.8) | 5.5 (5.1–6.2) | 8.2 (7.2–8.8) |
| d-hot1-jwt | 400 | 314.9 (293.2–351.2) | 3830 (2195–4804) | 1159.9 (737.1–1278.8) | 1533.6 (1479.7–1828.0) | 1547.1 (1500.6–1914.6) |
| d-many50-apikey | 50 | 50.0 | 0 | 60.5 (60.3–60.8) | 63.4 (62.9–64.4) | 67.3 (67.2–72.4) |
| d-many50-apikey | 100 | 100.0 | 0 | 71.9 (71.6–72.2) | 81.1 (80.9–84.2) | 99.8 (90.8–114.3) |
| d-many50-apikey | 200 | 134.5 (131.0–134.8) | 2948 (2932–3104) | 3006.0 (2987.3–3075.5) | 3580.7 (3523.0–3635.9) | 3896.1 (3784.9–3963.8) |
| d-many50-jwt | 100 | 100.0 | 0 | 4.2 (4.1–4.6) | 5.1 (5.0–5.5) | 7.2 (6.9–7.4) |
| d-many50-jwt | 200 | 200.0 | 0 | 4.4 (3.8–4.9) | 5.5 (4.8–6.2) | 7.3 (6.3–8.2) |
| d-many50-jwt | 400 | 400.0 | 0 | 4.4 (4.0–6.3) | 7.4 (5.6–9.9) | 10.2 (8.1–12.4) |

### Errors and rejections (counts per run)

| Case | Asked /s | Error % | 409 | 429 busy | 429 other | Repeated keys sent |
|---|---|---|---|---|---|---|
| a-unique | 25 | 0.00 | 0 | 0 | 0 | 0 |
| a-unique | 50 | 0.00 | 0 | 0 | 0 | 0 |
| a-unique | 100 | 0.00 | 0 | 0 | 0 | 0 |
| a-unique | 200 | 0.00 | 0 | 0 | 0 | 0 |
| b-repeat20 | 25 | 0.00 | 0 | 0 | 0 | 237 |
| b-repeat20 | 50 | 0.00 | 0 | 0 | 0 | 450 |
| b-repeat20 | 100 | 0.00 | 9 (8–12) | 0 | 0 | 932 |
| b-repeat20 | 200 | 0.00 | 387 (380–608) | 0 | 0 | 1218 (1215–1270) |
| c-mixed80read | 25 | 0.00 | 0 | 0 | 0 | 0 |
| c-mixed80read | 50 | 0.00 | 0 | 0 | 0 | 0 |
| c-mixed80read | 100 | 0.00 | 0 | 0 | 0 | 0 |
| c-mixed80read | 200 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 50 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 100 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-apikey | 200 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-jwt | 100 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-jwt | 200 | 0.00 | 0 | 0 | 0 | 0 |
| d-hot1-jwt | 400 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-apikey | 50 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-apikey | 100 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-apikey | 200 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-jwt | 100 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-jwt | 200 | 0.00 | 0 | 0 | 0 | 0 |
| d-many50-jwt | 400 | 0.00 | 0 | 0 | 0 | 0 |

### Database connections and CPU (sampled every 250 ms and 1 s)

| Case | Asked /s | In use, mean | In use, max | Waiting on merchant lock, mean | max | Other lock waits, mean | App CPU % (100 = one core) | Webhook queue drain after run, s |
|---|---|---|---|---|---|---|---|---|
| a-unique | 25 | 0.22 (0.20–0.26) | 1 (1–2) | 0.00 | 0 | 0.00 | 134 (133–138) | 7 (7–8) |
| a-unique | 50 | 0.24 (0.22–0.53) | 2 | 0.00 | 0 | 0.00 | 271 (270–280) | 3 (3–4) |
| a-unique | 100 | 0.74 (0.73–1.32) | 4 (3–9) | 0.00 (0.00–0.01) | 0 (0–2) | 0.00 (0.00–0.01) | 636 (626–649) | 7 (7–10) |
| a-unique | 200 | 7.74 (7.73–7.87) | 10 | 0.47 (0.47–0.54) | 3 (3–4) | 0.10 (0.09–0.11) | 860 (841–861) | 30 |
| b-repeat20 | 25 | 0.18 (0.15–0.19) | 1 (1–2) | 0.00 | 0 | 0.00 | 134 (134–135) | 6 |
| b-repeat20 | 50 | 0.22 (0.09–0.23) | 2 | 0.00 | 0 | 0.00 | 270 (270–272) | 12 |
| b-repeat20 | 100 | 0.73 (0.73–0.78) | 7 (6–8) | 0.00 (0.00–0.01) | 0 (0–2) | 0.00 (0.00–0.01) | 628 (627–632) | 14 |
| b-repeat20 | 200 | 7.12 (6.99–7.78) | 10 | 0.45 (0.39–0.48) | 3 | 0.16 (0.14–0.22) | 835 (828–871) | 25 (25–26) |
| c-mixed80read | 25 | 0.09 (0.03–0.17) | 1 | 0.00 | 0 | 0.00 | 132 | 4 |
| c-mixed80read | 50 | 0.11 (0.06–0.33) | 1 | 0.00 | 0 | 0.00 | 269 | 5 |
| c-mixed80read | 100 | 0.37 (0.36–0.43) | 3 (2–6) | 0.00 | 0 | 0.00 | 621 (617–626) | 8 |
| c-mixed80read | 200 | 6.06 (5.99–6.36) | 10 | 0.04 (0.04–0.06) | 1 (1–2) | 0.31 (0.20–0.34) | 877 (859–889) | 14 |
| d-hot1-apikey | 50 | 0.45 (0.39–0.53) | 2 | 0.00 | 0 | 0.00 | 271 (270–273) | 3 (3–4) |
| d-hot1-apikey | 100 | 0.86 (0.83–1.14) | 5 (3–7) | 0.07 (0.06–0.07) | 1 (1–2) | 0.00 (0.00–0.01) | 630 (628–639) | 7 (7–15) |
| d-hot1-apikey | 200 | 3.79 (3.70–3.80) | 10 | 1.55 (1.51–1.56) | 2 | 0.21 (0.21–0.27) | 813 (770–828) | 23 (22–23) |
| d-hot1-jwt | 100 | 0.17 (0.13–0.17) | 1 (1–2) | 0.00 (0.00–0.01) | 0 (0–1) | 0.00 | 8 (8–9) | 10 |
| d-hot1-jwt | 200 | 1.23 (1.13–1.31) | 3 (2–3) | 0.00 (0.00–0.02) | 0 (0–2) | 0.00 | 11 | 15 (15–16) |
| d-hot1-jwt | 400 | 3.24 (2.97–3.32) | 4 | 1.62 (1.49–1.68) | 2 | 0.00 | 14 | 29 (27–34) |
| d-many50-apikey | 50 | 0.23 (0.12–0.46) | 2 (1–2) | 0.00 | 0 | 0.00 | 270 (270–271) | 3 |
| d-many50-apikey | 100 | 0.72 (0.68–0.72) | 3 (3–4) | 0.00 | 0 | 0.00 | 629 (627–629) | 8 (7–8) |
| d-many50-apikey | 200 | 7.72 (7.38–7.94) | 10 | 0.23 (0.21–0.23) | 2 (2–3) | 0.02 (0.01–0.04) | 859 (839–860) | 30 (29–30) |
| d-many50-jwt | 100 | 0.17 (0.13–0.95) | 2 (1–2) | 0.00 | 0 | 0.00 | 8 (8–10) | 10 (10–11) |
| d-many50-jwt | 200 | 1.08 (0.37–1.29) | 3 (2–3) | 0.00 | 0 | 0.00 | 11 (11–12) | 15 (15–16) |
| d-many50-jwt | 400 | 1.71 (1.44–2.48) | 4 (3–5) | 0.00 (0.00–0.02) | 0 (0–2) | 0.00 | 16 (15–16) | 43 (41–45) |

### Reads and writes in the mixed case

| Case | Asked /s | List p95 ms | Create p95 ms |
|---|---|---|---|
| c-mixed80read | 25 | 61.1 (60.8–61.2) | 65.4 (64.8–65.7) |
| c-mixed80read | 50 | 59.7 (58.9–61.0) | 63.9 (63.4–65.9) |
| c-mixed80read | 100 | 79.4 (78.0–80.1) | 84.7 (81.5–85.5) |
| c-mixed80read | 200 | 3345.3 (3262.5–3370.7) | 3400.5 (3302.0–3415.4) |

### Integrity, summed over all runs

- Duplicate (merchant, idempotency key) rows: 0
- Succeeded payments without exactly two ledger entries: 0
- Payment rows created: 453670
- Requests completed in the measured phases: 378751
- Requests answered with an error: 0

## What the numbers show

These are observations from this one machine and these runs, not explanations I have proven.

1. **API key authentication sets the ceiling and the latency floor.** At 25 requests a second a payment takes about
   60 ms; with a dashboard token the same payment code takes about 4 ms (`d-*-jwt`). The difference is the API key
   check, which I have not profiled. CPU use rose in step with the rate (5.4 to 6.4 cores per 100 requests a second),
   and the application completed only 126 to 136 requests a second when 200 were asked for. Beyond that, requests
   queued: p50 about 3 s, and 2,800 to 3,500 requests per run were never started by k6. No request returned an error,
   because the 10 s client timeout was not reached.
2. **Up to 100 requests a second (API key) nothing was rejected and tails were short**, except one run of `a-unique` at 100/s
   with p99 796 ms and p95 516 ms, while its two other runs had p99 of 89 to 92 ms. I did not find the cause.
3. **Repeated keys.** Over all runs there were no duplicate (merchant, key) rows, and every succeeded payment has exactly
   two ledger entries. A repeated key returned the stored payment, so the rows created are fewer than the requests.
   `409` (duplicate while the first was in flight) was 0 up to 50/s, 8 to 12 per run at 100/s, and 380 to 608 per run
   at 200/s, where requests were queued. With an API key, most of a request's time is spent before the payment code
   runs, so two copies rarely overlap inside it. This test never sent two copies at the same instant; the concurrency
   tests in `IdempotencyConcurrencyTest` and `MultiInstanceIdempotencyTest` cover that.
4. **One merchant against many.** With API keys the two cases were indistinguishable at 50 and 100/s (p99 70 and 103 ms
   against 67 and 100 ms) and both were limited by authentication at 200/s. With dashboard tokens, one merchant and 50
   merchants were identical at 100 and 200/s (p99 7 to 8 ms). At 400/s, 50 merchants completed all 400/s (p99 10 ms),
   while the single merchant completed 315/s (293 to 351), with p50 1.2 s (0.7 to 1.3 s) and 1.6 connections waiting on
   its lock on average. So the lock, the in-flight limit of 3 and the work done under the lock together limited one
   merchant to somewhere between 200 and about 350 payments a second on this machine. These runs do not separate the
   three; that is step 4.
5. **No `429 MERCHANT_BUSY` appeared in any run**, even with one merchant at 400/s: requests waited, but less than the 2 s
   permit wait and the 3 s lock wait. The 400 concurrent requests that k6 may keep open also limited that case: at
   about 1.2 s each, they can sustain only about 330 a second, so part of the shortfall comes from the test, not the
   server.
6. **Connections.** Below saturation the mean number of connections in use was under 1.5 of 10. At 200/s with API
   keys the pool was full at times (maximum 10, mean 6 to 8). Hot-merchant runs show connections waiting on the merchant
   lock (mean 1.55 at 200/s with API keys, 1.6 at 400/s with tokens); the many-merchant runs show far fewer.
7. **Webhooks pile up under load.** Each payment queues a webhook event, and the scheduler works through them one after
   another. After the busiest runs it took 23 to 45 s after the load stopped to clear the queue (column "drain"). That
   work ran at the same time as the load, so it is included in these figures.

## What these results do not cover

- Anything beyond one instance (step 3), the cost of the lock, limit and metrics stream measured on their own (step 4),
  and failures under load (step 5).
- The load generator and database competed with the application for the same CPUs; their share was not measured.
- Latency is as k6 measured it, from the same machine, over the loopback interface.
- Connection counts come from sampling `pg_stat_activity` every 250 ms; very short uses can be missed.
- `d-*` cases start with empty tables and `a-c` with 1,000 payments per merchant, so they are not comparable with each other.
- The 400/s cases used the same 400-request cap, so "not started" there is partly the test's limit.
- Per-request data was not kept; the files are k6's end-of-run summary (`runs/*.k6.json`), the sampled connection data
  (`runs/*.db-samples.csv`) and the run's own measurements and command (`runs/*.meta.json`).
- Payments authenticated with a dashboard token are not subject to the per-minute rate limit in the code I read
  (it lives in the API key filter). That was not tested here.
