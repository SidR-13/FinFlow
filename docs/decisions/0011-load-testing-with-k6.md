# 0011: Load test with k6

## Problem

Nothing about throughput or latency had been measured. The test has to send payments at a chosen rate, repeat some
idempotency keys on purpose, mix in reads, and report p50, p95 and p99.

## Options

| Option | For | Against |
|---|---|---|
| **k6** | An arrival-rate mode starts requests on schedule even when the server slows down, so queueing shows in the latency. The request logic (which key, which merchant) is a short script. One binary | A new tool; scripts are JavaScript in a Java project; its own CPU use competes with the application on one machine |
| Gatling | Scenarios can be written in Java and run from Maven; detailed HTML reports | A second JVM on the same laptop, with its own warm-up and garbage collection; more setup |
| Vegeta or wrk2 | Very small; fixed request rate | The repeated-key and mixed-read logic would need generated target files or Lua |
| JMeter | Widely known | Test plans are XML edited through a GUI, which is hard to review |

## Decision

k6, run natively. `bench/run.py` starts throwaway PostgreSQL and Redis containers and one application instance, and
runs the matrix. Distributed load generation is not needed at these rates.

## Trade-offs and limits

- The load generator, application, database and Redis share one laptop. Results compare cases with each other; they are
  not capacity figures for production.
- Levels are stated in requests started per second. Requests that k6 could not start are reported, not hidden.
- Each request's merchant and key depend only on the seed and the request number, so repetitions send the same
  sequence. Timing still differs between runs.
- No pass or fail thresholds are set.
