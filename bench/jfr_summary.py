#!/usr/bin/env python3
"""Summarises a Java Flight Recorder file: where the application's running (on-CPU) Java threads spend their samples.

    python3 -I bench/jfr_summary.py FILE.jfr
Counts execution samples whose stack contains a given class, and the most common top frames.
"""
import collections, os, re, shutil, subprocess, sys

text = subprocess.run([os.path.join(os.environ.get("JAVA_HOME") or subprocess.run(["/usr/libexec/java_home", "-v", "21"], capture_output=True, text=True).stdout.strip(), "bin", "jfr"), "print", "--events", "jdk.ExecutionSample", "--stack-depth", "96", sys.argv[1]],
                      capture_output=True, text=True, check=True).stdout
events = text.split("jdk.ExecutionSample")[1:]
total = len(events)
stacks = []
for e in events:
    frames = re.findall(r"^\s+([\w.$<>]+)\(", e.split("stackTrace = [", 1)[-1], re.M)
    stacks.append(frames)
print(f"execution samples: {total}")
for label, needle in [("BCrypt (Spring Security)", "org.springframework.security.crypto.bcrypt.BCrypt"),
                      ("API key filter", "com.finflow.security.ApiKeyAuthFilter.doFilterInternal"),
                      ("payment creation", "com.finflow.service.PaymentService.createPayment"),
                      ("JDBC driver", "org.postgresql"), ("Hibernate", "org.hibernate"),
                      ("Redis client", "io.lettuce")]:
    n = sum(1 for s in stacks if any(f.startswith(needle) for f in s))
    print(f"  stacks containing {label}: {n} ({100 * n / total:.1f}%)")
print("most common top frames:")
for frame, n in collections.Counter(s[0] for s in stacks if s).most_common(8):
    print(f"  {n:6d} ({100 * n / total:4.1f}%)  {frame}")
