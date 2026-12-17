#!/usr/bin/env python3
"""Turns the raw files of one result directory into tables: python3 -I bench/report.py bench/results/NAME

Every cell is the median of the repetitions, followed by their smallest and largest value."""
import glob, json, os, statistics, sys

out = sys.argv[1]
runs = []
for path in glob.glob(f"{out}/runs/*.meta.json"):
    meta = json.load(open(path))
    k6 = json.load(open(path.replace(".meta.json", ".k6.json")))
    value = lambda name, key="count": k6.get(name, {}).get("values", {}).get(key, 0)
    done, seconds = value("n_done"), meta["duration_s"]
    errors = value("n_c5xx") + value("n_c4xx_other") + value("n_no_response")
    meta.update(
        completed_per_s=done / seconds,
        not_started=max(0, meta["rate"] * seconds - done),
        p50=value("lat_all", "p(50)"), p95=value("lat_all", "p(95)"), p99=value("lat_all", "p(99)"),
        read_p95=value("lat_list", "p(95)"), write_p95=value("lat_create", "p(95)"),
        error_pct=100 * errors / done if done else 0,
        c409=value("n_c409"), c429_busy=value("n_c429_busy"), c429_other=value("n_c429_other"),
        errors=errors, done=done, repeats=value("n_repeats_sent"))
    runs.append(meta)


def cell(group, key, digits=0):
    values = [r[key] for r in group if r[key] is not None]
    if not values:
        return "-"
    lo, mid, hi = min(values), statistics.median(values), max(values)
    f = lambda x: f"{x:.{digits}f}"
    return f(mid) if f(lo) == f(hi) else f"{f(mid)} ({f(lo)}–{f(hi)})"


def table(columns, cases):
    print("| Case | Asked /s | " + " | ".join(c[0] for c in columns) + " |")
    print("|---|---|" + "---|" * len(columns))
    for name, rate in cases:
        group = [r for r in runs if r["scenario"] == name and r["rate"] == rate]
        print(f"| {name} | {rate} | " + " | ".join(cell(group, c[1], c[2]) for c in columns) + " |")
    print()


cases = sorted({(r["scenario"], r["rate"]) for r in runs})
print(f"Runs: {len(runs)}. Each cell: median (min–max) of the repetitions.\n")
print("### Throughput and latency\n")
table([("Completed /s", "completed_per_s", 1), ("Not started", "not_started", 0), ("p50 ms", "p50", 1),
       ("p95 ms", "p95", 1), ("p99 ms", "p99", 1)], cases)
print("### Errors and rejections (counts per run)\n")
table([("Error %", "error_pct", 2), ("409", "c409", 0), ("429 busy", "c429_busy", 0), ("429 other", "c429_other", 0),
       ("Repeated keys sent", "repeats", 0)], cases)
print("### Database connections and CPU (sampled every 250 ms and 1 s)\n")
table([("In use, mean", "in_use_mean", 2), ("In use, max", "in_use_max", 0),
       ("Waiting on merchant lock, mean", "advisory_waits_mean", 2), ("max", "advisory_waits_max", 0),
       ("Other lock waits, mean", "other_lock_waits_mean", 2), ("App CPU % (100 = one core)", "app_cpu_percent_mean", 0),
       ("Webhook queue drain after run, s", "webhook_drain_seconds_after", 0)], cases)
print("### Reads and writes in the mixed case\n")
table([("List p95 ms", "read_p95", 1), ("Create p95 ms", "write_p95", 1)],
      [c for c in cases if c[0].startswith("c-")])
print("### Integrity, summed over all runs\n")
for label, key in [("Duplicate (merchant, idempotency key) rows", "duplicate_keys"),
                   ("Succeeded payments without exactly two ledger entries", "succeeded_without_two_ledger_entries"),
                   ("Payment rows created", "payment_rows_created"), ("Requests completed in the measured phases", "done"),
                   ("Requests answered with an error", "errors")]:
    print(f"- {label}: {sum(r[key] for r in runs)}")
