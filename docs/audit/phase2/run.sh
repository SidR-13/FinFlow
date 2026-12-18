#!/usr/bin/env bash
# Usage (repo root): docs/audit/phase2/run.sh <output-name> <test-selector>
# Saves the Maven test summary, so that each red and green run is on record.
cd "$(dirname "$0")/../../../finflow-backend" || exit 1
out="../docs/audit/phase2/$1.txt"
{ echo "\$ ./mvnw test -Dtest='$2'   # HEAD $(git rev-parse --short HEAD), $(git status --porcelain -- src | wc -l | tr -d ' ') uncommitted source path(s)"
  ./mvnw test -Dtest="$2" 2>&1 | grep -E '^\[(INFO|ERROR|WARNING)\] +(Tests run:|[A-Za-z]+Test\.|Failures:|Errors:)|^\[ERROR\] +[A-Za-z]+Test|expected|Expecting|but |MEASURE|Two requests|BUILD|COMPILATION' | cut -c1-240
} | tee "$out"
