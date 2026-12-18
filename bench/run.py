#!/usr/bin/env python3
"""Runs the load-test matrix against one application instance on this machine.

    python3 -I bench/run.py bench/results/NAME            all scenarios, 3 repetitions
    python3 -I bench/run.py bench/results/NAME --smoke    one short run of each, to check the harness

Needs Docker, k6 and a built jar (cd finflow-backend && ./mvnw -DskipTests package).
"""
import glob, json, os, shutil, subprocess, sys, threading, time, urllib.request, uuid

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)
OUT = sys.argv[1]
SMOKE = "--smoke" in sys.argv
FLAGS = dict(a[2:].split("=", 1) for a in sys.argv[2:] if a.startswith("--") and "=" in a)
BASE = "http://127.0.0.1:18080"
SEED, WARMUP, DURATION, REPS = 42, 15, 45, 3
REPS = int(FLAGS.get("reps", REPS))
if SMOKE:
    WARMUP, DURATION, REPS = 3, 8, 1
HISTORY = 1000  # payments per merchant already in the table (scenarios a to c)
APP_ARGS = ["--server.port=18080", "--server.address=127.0.0.1",
            "--spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/finflow",
            "--spring.data.redis.host=127.0.0.1", "--spring.data.redis.port=56379",
            # Raised so that the per-minute limit does not decide the results.
            "--app.rate-limit.payments-per-minute=100000000"]

# name, k6 scenario, merchants, auth, rates (keys a second for scenario "dup"), history per merchant, copies
MAIN = [
    ("a-unique", "unique", 20, "apikey", [25, 50, 100, 200], HISTORY, 1),
    ("b-repeat20", "repeat", 20, "apikey", [25, 50, 100, 200], HISTORY, 1),
    ("c-mixed80read", "mixed", 20, "apikey", [25, 50, 100, 200], HISTORY, 1),
    ("d-hot1-apikey", "unique", 1, "apikey", [50, 100, 200], 0, 1),
    ("d-many50-apikey", "unique", 50, "apikey", [50, 100, 200], 0, 1),
    ("d-hot1-jwt", "unique", 1, "jwt", [100, 200, 400], 0, 1),
    ("d-many50-jwt", "unique", 50, "jwt", [100, 200, 400], 0, 1),
]

# Added after reviewing the first results; run with --matrix=extra.
EXTRA = [
    # Simultaneous copies of one key: 10 or 100 at once, many keys. Asked requests a second = keys a second x copies.
    ("e-dup10-apikey", "dup", 20, "apikey", [5, 10], 0, 10),
    ("e-dup100-apikey", "dup", 20, "apikey", [1, 2], 0, 100),
    ("e-dup10-jwt", "dup", 20, "jwt", [20, 40], 0, 10),
    ("e-dup100-jwt", "dup", 20, "jwt", [2, 4], 0, 100),
    # The single-merchant case again with the generator's request cap raised from 400 to 2000.
    ("d-hot1-jwt", "unique", 1, "jwt", [400, 800], 0, 1),
    ("d-many50-jwt", "unique", 50, "jwt", [400, 800], 0, 1),
]
# The API-key cases again after decision 0012: the same cases and levels as in MAIN, then levels above the old limit.
APIKEY = [m for m in MAIN if m[3] == "apikey"]
AFTER = APIKEY + [
    ("a-unique", "unique", 20, "apikey", [400, 800], HISTORY, 1),
    ("d-hot1-apikey", "unique", 1, "apikey", [400], 0, 1),
    ("d-many50-apikey", "unique", 50, "apikey", [400], 0, 1),
]
# The smaller set actually used for the before and after of decision 0012.
AFTER_LITE = [
    ("a-unique", "unique", 20, "apikey", [100, 200, 400, 800], HISTORY, 1),
    ("d-hot1-apikey", "unique", 1, "apikey", [100, 200, 400], 0, 1),
    ("d-many50-apikey", "unique", 50, "apikey", [100, 200, 400], 0, 1),
]
DUP_APIKEY = [m for m in EXTRA if m[0].endswith("-apikey")]
# Simultaneous duplicates, one load level for each case: 100 requests a second with API keys, 400 with tokens.
DUP_FINAL = [
    ("e-dup10-apikey", "dup", 20, "apikey", [10], 0, 10),
    ("e-dup100-apikey", "dup", 20, "apikey", [1], 0, 100),
    ("e-dup10-jwt", "dup", 20, "jwt", [40], 0, 10),
    ("e-dup100-jwt", "dup", 20, "jwt", [4], 0, 100),
]
MATRIXES = {"dup-final": DUP_FINAL, "main": MAIN, "extra": EXTRA, "after": AFTER, "after-lite": AFTER_LITE, "dup-apikey": DUP_APIKEY}
MATRIX = MATRIXES[FLAGS.get("matrix", "main")]
if "only" in FLAGS:  # --only=a-unique:100,a-unique:200
    wanted = {tuple(x.split(":")) for x in FLAGS["only"].split(",")}
    MATRIX = [(n, s, u, a, [r for r in rs if (n, str(r)) in wanted], h, c) for n, s, u, a, rs, h, c in
              [m for m in MAIN + EXTRA if any(m[0] == w[0] for w in wanted)]]


def sh(*cmd, **kw):
    return subprocess.run(cmd, check=True, capture_output=True, text=True, **kw).stdout


def psql(sql):
    return sh("docker", "exec", "-i", "finflow-bench-postgres", "psql", "-U", "finflow", "-d", "finflow",
              "-v", "ON_ERROR_STOP=1", "-qAt", "-F", ",", input=sql).strip()


def post(path, body, headers={}):
    req = urllib.request.Request(BASE + path, data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", **headers})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)


def make_merchants():
    out = []
    for n in range(50):
        r = post("/api/auth/register", {"name": f"Bench {n}", "email": f"bench-{uuid.uuid4()}@test.example",
                                        "password": "bench-password-123"})
        key = post("/api/v1/keys", {}, {"Authorization": "Bearer " + r["token"]})["apiKey"]
        out.append({"id": r["merchantId"], "jwt": r["token"], "apiKey": key})
    with open("bench/.fixture.json", "w") as f:  # credentials of throwaway merchants; not committed
        json.dump(out, f)
    return out


def drain():
    """Waits until the webhook scheduler has dealt with every event. Returns the seconds it took."""
    start = time.time()
    while int(psql("SELECT count(*) FROM webhook_events WHERE status <> 'DELIVERED';")):
        if time.time() - start > 600:
            sys.exit("webhook events still unprocessed after 10 minutes")
        time.sleep(1)
    time.sleep(1)  # let the scheduler's last pass finish
    return round(time.time() - start, 1)


def reset(merchants, used, history):
    psql("TRUNCATE webhook_events, refunds, ledger_entries, payments;")
    if history:
        ids = ",".join(f"'{m['id']}'" for m in merchants[:used])
        psql(f"""INSERT INTO payments (merchant_id, amount, currency, status, idempotency_key, created_at, updated_at)
                 SELECT m, 1000, 'USD', 'SUCCEEDED', 'seed-' || g, now() - interval '1 hour' - g * interval '1 second', now()
                 FROM unnest(ARRAY[{ids}]::uuid[]) m, generate_series(1, {history}) g;""")
    psql("VACUUM ANALYZE payments; VACUUM ANALYZE webhook_events; VACUUM ANALYZE ledger_entries;")
    psql("CHECKPOINT;")
    sh("docker", "exec", "finflow-bench-redis", "redis-cli", "FLUSHALL")


class Sampler:
    """Every 250 ms: what the application's database connections are doing. Every second: its CPU use."""

    def __init__(self, app_pid):
        psql("CREATE TABLE IF NOT EXISTS bench_samples (at timestamptz, total int, in_use int, "
             "advisory_waits int, other_lock_waits int); TRUNCATE bench_samples;")
        self.proc = subprocess.Popen(["docker", "exec", "-i", "finflow-bench-postgres", "psql", "-U", "finflow",
                                      "-d", "finflow", "-q"], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL,
                                     stderr=subprocess.DEVNULL, text=True)
        self.proc.stdin.write(
            "INSERT INTO bench_samples SELECT clock_timestamp(), count(*), count(*) FILTER (WHERE state <> 'idle'), "
            "count(*) FILTER (WHERE wait_event_type = 'Lock' AND wait_event = 'advisory'), "
            "count(*) FILTER (WHERE wait_event_type = 'Lock' AND wait_event <> 'advisory') FROM pg_stat_activity "
            "WHERE application_name = 'PostgreSQL JDBC Driver' \\watch 0.25\n")
        self.proc.stdin.flush()
        self.cpu, self.stop_flag = [], threading.Event()
        self.thread = threading.Thread(target=self._cpu, args=(app_pid,))
        self.thread.start()

    def _cpu(self, pid):
        while not self.stop_flag.wait(1):
            self.cpu.append((time.time(), float(sh("ps", "-o", "%cpu=", "-p", str(pid)).strip())))

    def stop(self):
        self.stop_flag.set()
        self.thread.join()
        psql("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name = 'psql' "
             "AND pid <> pg_backend_pid();")
        self.proc.wait(timeout=10)


def environment():
    def one(*cmd):
        r = subprocess.run(cmd, capture_output=True, text=True)
        return (r.stdout + r.stderr).strip()
    lines = [
        "LAPTOP RESULTS. Not production measurements.",
        f"date: {time.strftime('%Y-%m-%d %H:%M %Z')}",
        f"git commit: {one('git', 'rev-parse', 'HEAD')}",
        f"uncommitted files outside bench/: {one('git', 'status', '--porcelain', '--', ':!bench') or 'none'}",
        f"machine: {one('sysctl', '-n', 'machdep.cpu.brand_string')}, {one('sysctl', '-n', 'hw.ncpu')} CPUs, "
        f"{int(one('sysctl', '-n', 'hw.memsize')) // 2**30} GiB memory, macOS {one('sw_vers', '-productVersion')}",
        f"power: {one('pmset', '-g', 'batt').splitlines()[0]}",
        "docker VM: " + one("docker", "info", "--format", "{{.NCPU}} CPUs, {{.MemTotal}} bytes, server {{.ServerVersion}}"),
        "container limits: none set (each may use the whole Docker VM)",
        f"java: {one('java', '-version').splitlines()[0]} (JVM flags: {os.environ.get('BENCH_JVM_ARGS') or 'default'})",
        f"k6: {one('k6', 'version')}",
        f"application built from: {os.environ.get('BENCH_JAR_FROM') or 'the working tree (see git commit above)'}",
        "application: one instance, run on the host, not in a container; arguments: " + " ".join(APP_ARGS),
        "database pool: 10 connections; per-merchant in-flight limit: 3; lock wait 3 s; permit wait 2 s",
        "postgres settings: " + psql("SELECT string_agg(name || '=' || setting || coalesce(unit,''), ', ') FROM pg_settings "
                                     "WHERE name IN ('shared_buffers','max_connections','synchronous_commit','fsync');"),
        "",
        "Other containers running:",
        one("docker", "ps", "--format", "  {{.Names}} ({{.Image}})"),
        "",
        "Container CPU and memory before the runs:",
        one("docker", "stats", "--no-stream", "--format", "  {{.Name}}: cpu {{.CPUPerc}}, mem {{.MemUsage}}"),
        "",
        "Busiest host processes before the runs (%CPU, program name):",
    ]
    procs = []
    for row in one("ps", "-Ao", "%cpu=,comm=").splitlines():
        cpu, name = row.strip().split(None, 1)
        procs.append((float(cpu), os.path.basename(name)))
    lines += [f"  {c:5.1f}  {n}" for c, n in sorted(procs, reverse=True)[:12]]
    return "\n".join(lines) + "\n"


def run(name, scenario, used, auth, rate, history, copies, rep, merchants, app_pid):
    run_id = f"{name}-r{rate}-rep{rep}"
    reset(merchants, used, history)
    env = {"SCENARIO": scenario, "RATE": rate, "SEED": SEED, "AUTH": auth, "BASE_URL": BASE, "MERCHANTS": used,
           "WARMUP_S": WARMUP, "DURATION_S": DURATION, "COPIES": copies, "MAX_VUS": 2000, "RUN_ID": run_id, "OUT": f"{OUT}/runs/{run_id}.k6.json"}
    cmd = ["k6", "run", "--quiet", "--no-usage-report"]
    for k, v in env.items():
        cmd += ["-e", f"{k}={v}"]
    cmd.append("bench/load.js")
    sampler = Sampler(app_pid)
    time.sleep(0.5)
    t0 = float(psql("SELECT extract(epoch FROM clock_timestamp());"))
    host0 = time.time()
    k6 = subprocess.run(cmd, capture_output=True, text=True)
    sampler.stop()
    if k6.returncode != 0:
        sys.exit(f"k6 failed for {run_id}:\n{k6.stdout}\n{k6.stderr}")
    start, end = WARMUP + 5, WARMUP + 5 + DURATION
    db = psql(f"SELECT round(extract(epoch FROM at)::numeric - {t0}, 2), total, in_use, advisory_waits, other_lock_waits "
              "FROM bench_samples ORDER BY at;")
    with open(f"{OUT}/runs/{run_id}.db-samples.csv", "w") as f:
        f.write("seconds_since_k6_start,connections,in_use,waiting_on_advisory_lock,waiting_on_other_lock\n" + db + "\n")
    window = [list(map(float, r.split(","))) for r in db.splitlines()]
    window = [r for r in window if start <= r[0] <= end]
    cpu = [c for t, c in sampler.cpu if start <= t - host0 <= end]
    counts = psql("""SELECT count(*) FILTER (WHERE idempotency_key LIKE '%-measure-%'),
        count(*) FILTER (WHERE idempotency_key NOT LIKE 'seed-%'),
        (SELECT count(*) FROM webhook_events WHERE status <> 'DELIVERED') FROM payments;""").split(",")
    # The same query as scripts/check-integrity.sh, on the load test's database.
    with open("bench/integrity.sql") as f:
        integrity = sh("docker", "exec", "-i", "finflow-bench-postgres", "psql", "-U", "finflow", "-d", "finflow",
                       "-qAt", "-F", ",", "-v", "ignore_prefix=seed-", input=f.read()).strip().split(",")
    meta = {"run_id": run_id, "scenario": name, "rate": rate, "rep": rep, "auth": auth, "merchants": used, "copies": copies,
            "history_per_merchant": history, "warmup_s": WARMUP, "duration_s": DURATION, "seed": SEED,
            "command": " ".join(cmd),
            "db_samples_in_window": len(window),
            "in_use_mean": sum(r[2] for r in window) / len(window), "in_use_max": max(r[2] for r in window),
            "advisory_waits_mean": sum(r[3] for r in window) / len(window), "advisory_waits_max": max(r[3] for r in window),
            "other_lock_waits_mean": sum(r[4] for r in window) / len(window),
            "app_cpu_percent_mean": sum(cpu) / len(cpu) if cpu else None,
            "payment_rows_created": int(counts[1]), "payment_rows_from_measure": int(counts[0]),
            "duplicate_keys": int(integrity[0]), "succeeded_without_two_ledger_entries": int(integrity[1]),
            "succeeded_without_one_debit": int(integrity[2]),
            "webhook_events_not_yet_processed": int(counts[2]), "webhook_drain_seconds_after": drain()}
    with open(f"{OUT}/runs/{run_id}.meta.json", "w") as f:
        json.dump(meta, f, indent=1)
    m = json.load(open(f"{OUT}/runs/{run_id}.k6.json"))
    v = lambda n: m.get(n, {}).get("values", {})
    print(f"{run_id}: done={v('n_done').get('count', 0)} ok={v('n_ok').get('count', 0)} "
          f"p50={v('lat_all').get('p(50)', 0):.0f}ms p99={v('lat_all').get('p(99)', 0):.0f}ms "
          f"cpu={meta['app_cpu_percent_mean'] or 0:.0f}%", flush=True)


def main():
    os.makedirs(f"{OUT}/runs", exist_ok=True)
    jar = [os.environ["BENCH_JAR"]] if os.environ.get("BENCH_JAR") else glob.glob("finflow-backend/target/*.jar")
    if len(jar) != 1:
        sys.exit("build the jar first: cd finflow-backend && ./mvnw -DskipTests package")
    sh("docker", "compose", "-f", "bench/docker-compose.yml", "up", "-d", "--wait")
    log = open("bench/.app.log", "w")
    app = subprocess.Popen(["java", *os.environ.get("BENCH_JVM_ARGS", "").split(), "-jar", jar[0], *APP_ARGS], stdout=log, stderr=subprocess.STDOUT)
    try:
        for _ in range(120):
            try:
                urllib.request.urlopen(BASE + "/api/v1/payments", timeout=2)
            except urllib.error.HTTPError:
                break
            except OSError:
                time.sleep(0.5)
            if app.poll() is not None:
                sys.exit("application did not start; see bench/.app.log")
        merchants = make_merchants()
        with open(f"{OUT}/environment.txt", "w") as f:
            f.write(environment())
            f.write(f"\ncommand: python3 -I bench/run.py {' '.join(sys.argv[1:])}\n")
        print("warming the JVM (discarded)", flush=True)
        os.makedirs("bench/.discard/runs", exist_ok=True)
        real = globals()["OUT"]
        globals()["OUT"] = "bench/.discard"
        for auth in (("apikey", "jwt") if not os.environ.get("BENCH_SKIP_JVM_WARMUP") else ()):
            run("jvm-warmup-" + auth, "mixed", 20, auth, 100, HISTORY, 1, 0, merchants, app.pid)
        globals()["OUT"] = real
        # Repetitions are the outer loop, so that slow drift in the machine is spread over all cases.
        for rep in range(1, REPS + 1):
            for name, scenario, used, auth, rates, history, copies in MATRIX:
                for rate in (rates[:1] if SMOKE else rates):
                    run(name, scenario, used, auth, rate, history, copies, rep, merchants, app.pid)
        with open(f"{OUT}/environment.txt", "a") as f:
            f.write(f"finished: {time.strftime('%Y-%m-%d %H:%M %Z')}\n")
            errors = sum(1 for line in open("bench/.app.log") if " ERROR " in line)
            f.write(f"application ERROR log lines over all runs: {errors}\n")
    finally:
        app.terminate()
        app.wait(timeout=30)
        sh("docker", "compose", "-f", "bench/docker-compose.yml", "down", "-v")
        shutil.rmtree("bench/.discard", ignore_errors=True)
        if os.path.exists("bench/.fixture.json"):
            os.remove("bench/.fixture.json")


main()
