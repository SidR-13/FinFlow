#!/usr/bin/env python3
"""Turns raw result files into tables.

    python3 -I bench/report.py DIR                       tables for one result directory
    python3 -I bench/report.py compare LABEL=DIR ...     the same cases side by side, one label per directory
    python3 -I bench/report.py all DIR [DIR ...]         every run of the same cases in several directories pooled

Every cell is the median of the repetitions, followed by their smallest and largest value."""
import glob, json, os, statistics, sys


def load(label, directory):
    runs = []
    for path in glob.glob(f"{directory}/runs/*.meta.json"):
        meta = json.load(open(path))
        k6 = json.load(open(path.replace(".meta.json", ".k6.json")))
        value = lambda name, key="count": k6.get(name, {}).get("values", {}).get(key, 0)
        done, seconds = value("n_done"), meta["duration_s"]
        copies = meta.get("copies", 1)
        errors = value("n_c5xx") + value("n_c4xx_other") + value("n_no_response")
        asked = meta["rate"] * copies  # requests a second
        meta.update(
            label=label, asked=asked, completed_per_s=done / seconds, not_started=max(0, asked * seconds - done),
            p50=value("lat_all", "p(50)"), p95=value("lat_all", "p(95)"), p99=value("lat_all", "p(99)"),
            read_p95=value("lat_list", "p(95)"), write_p95=value("lat_create", "p(95)"),
            error_pct=100 * errors / done if done else 0,
            c201=value("n_ok"), c409=value("n_c409"), c429_busy=value("n_c429_busy"), c429_other=value("n_c429_other"),
            errors=errors, done=done, repeats=value("n_repeats_sent"),
            keys=value("n_keys"), keys_ok=value("n_keys_ok"), keys_no_success=value("n_keys_no_success"),
            keys_bodies_differ=value("n_keys_bodies_differ"))
        meta["rows_minus_keys_ok"] = meta["payment_rows_from_measure"] - meta["keys_ok"] if copies > 1 else None
        runs.append(meta)
    return runs


def cell(group, key, digits=0):
    values = [r[key] for r in group if r.get(key) is not None]
    if not values:
        return "-"
    lo, mid, hi = min(values), statistics.median(values), max(values)
    f = lambda x: f"{x:.{digits}f}"
    return f(mid) if f(lo) == f(hi) else f"{f(mid)} ({f(lo)}–{f(hi)})"


def table(runs, columns, only=lambda name: True):
    cases = sorted({(r["scenario"], r["asked"]) for r in runs if only(r["scenario"])}, key=lambda c: (c[0], c[1]))
    print("| Case | Asked /s | Runs | " + " | ".join(c[0] for c in columns) + " |")
    print("|---|---|---|" + "---|" * len(columns))
    for name, asked in cases:
        group = [r for r in runs if r["scenario"] == name and r["asked"] == asked]
        print(f"| {name} | {asked:g} | {len(group)} | " + " | ".join(cell(group, c[1], c[2]) for c in columns) + " |")
    print()


def standard(runs):
    print(f"Runs: {len(runs)}. Each cell: median (min–max) of the repetitions.\n")
    print("### Throughput and latency\n")
    table(runs, [("Completed /s", "completed_per_s", 1), ("Not started", "not_started", 0), ("p50 ms", "p50", 1),
                 ("p95 ms", "p95", 1), ("p99 ms", "p99", 1)])
    print("### Errors and rejections (counts per run)\n")
    table(runs, [("Error %", "error_pct", 2), ("201/200", "c201", 0), ("409", "c409", 0), ("429 busy", "c429_busy", 0),
                 ("429 other", "c429_other", 0), ("Repeated keys sent", "repeats", 0)])
    dup = [r for r in runs if r.get("copies", 1) > 1]
    if dup:
        print("### Simultaneous duplicates (per run)\n")
        table(dup, [("Keys", "keys", 0), ("Keys with a 201", "keys_ok", 0), ("Keys with no 201", "keys_no_success", 0),
                    ("Keys whose 201 bodies differ", "keys_bodies_differ", 0),
                    ("Payment rows − keys with a 201", "rows_minus_keys_ok", 0), ("Duplicate keys in DB", "duplicate_keys", 0)])
    print("### Database connections and CPU (sampled every 250 ms and 1 s)\n")
    table(runs, [("In use, mean", "in_use_mean", 2), ("In use, max", "in_use_max", 0),
                 ("Waiting on merchant lock, mean", "advisory_waits_mean", 2), ("max", "advisory_waits_max", 0),
                 ("Other lock waits, mean", "other_lock_waits_mean", 2),
                 ("App CPU % (100 = one core)", "app_cpu_percent_mean", 0),
                 ("Webhook queue drain after run, s", "webhook_drain_seconds_after", 0)])
    mixed = [r for r in runs if r["scenario"].startswith("c-")]
    if mixed:
        print("### Reads and writes in the mixed case\n")
        table(mixed, [("List p95 ms", "read_p95", 1), ("Create p95 ms", "write_p95", 1)])
    print("### Integrity (committed query `bench/integrity.sql`), summed over these runs\n")
    for label, key in [("Duplicate (merchant, idempotency key) rows", "duplicate_keys"),
                       ("Succeeded payments without exactly two ledger entries", "succeeded_without_two_ledger_entries"),
                       ("Succeeded payments without exactly one debit", "succeeded_without_one_debit"),
                       ("Payment rows created", "payment_rows_created"),
                       ("Requests completed in the measured phases", "done"), ("Requests answered with an error", "errors")]:
        print(f"- {label}: {sum(r.get(key, 0) for r in runs)}")


def compare(labelled):
    runs = [r for label, d in labelled for r in load(label, d)]
    labels = [label for label, _ in labelled]
    cases = sorted({(r["scenario"], r["asked"]) for r in runs}, key=lambda c: (c[0], c[1]))
    metrics = [("Completed /s", "completed_per_s", 1), ("p50 ms", "p50", 1), ("p95 ms", "p95", 1), ("p99 ms", "p99", 1),
               ("CPU %", "app_cpu_percent_mean", 0)]
    print("Each cell: median (min–max) of the runs. A dash means that label has no runs of the case.\n")
    for title, key, digits in [(m[0], m[1], m[2]) for m in metrics]:
        print(f"### {title}\n")
        print("| Case | Asked /s | " + " | ".join(f"{l} (runs)" for l in labels) + " |")
        print("|---|---|" + "---|" * len(labels))
        for name, asked in cases:
            cells = []
            for label in labels:
                group = [r for r in runs if r["label"] == label and r["scenario"] == name and r["asked"] == asked]
                cells.append(f"{cell(group, key, digits)} ({len(group)})" if group else "-")
            print(f"| {name} | {asked:g} | " + " | ".join(cells) + " |")
        print()


args = sys.argv[1:]
if args and args[0] == "compare":
    compare([a.split("=", 1) for a in args[1:]])
elif args and args[0] == "all":
    standard([r for d in args[1:] for r in load(os.path.basename(d), d)])
else:
    standard(load(os.path.basename(args[0]), args[0]))
