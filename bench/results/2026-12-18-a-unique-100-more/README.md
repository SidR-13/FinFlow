# a-unique at 100 requests/s: five more runs

Laptop results (Apple M5, 10 CPUs, 16 GiB), not production numbers. See `environment.txt`.

Why: in the first campaign (`../2026-12-17-laptop`) one of three runs of `a-unique` at 100/s was slow
(p95 516 ms, p99 796 ms, against 80–83 ms and 89–92 ms in the other two). These five runs repeat that case on
the same code (commit 7128322, before the API-key cache), same settings, same seed.

All eight runs, none dropped (latency in ms, 4,500 requests each, every one answered successfully):

| Run | p50 | p95 | p99 | max |
|---|---|---|---|---|
| first campaign, rep 1 | 72.3 | 83.3 | 91.9 | 114 |
| first campaign, rep 2 | 71.8 | 80.8 | 89.2 | 134 |
| first campaign, rep 3 (the slow one) | 74.1 | 516.3 | 795.8 | 965 |
| this rerun, rep 1 | 71.9 | 83.3 | 106.1 | 295 |
| this rerun, rep 2 | 71.6 | 83.5 | 124.5 | 279 |
| this rerun, rep 3 | 71.2 | 79.8 | 88.7 | 108 |
| this rerun, rep 4 | 71.3 | 80.2 | 89.1 | 108 |
| this rerun, rep 5 | 71.3 | 80.5 | 89.6 | 114 |

Over all eight: p50 min 71.2 / median 71.7 / max 74.1; p95 79.8 / 82.0 / 516.3; p99 88.7 / 90.7 / 795.8.

The slow run did not recur in five attempts. Its cause is **unexplained**. Two other runs here had a
p99 of 106 and 124 ms with a max near 290 ms, which is above the quiet runs but nowhere near the slow one.
No cause was isolated, and none is claimed.
