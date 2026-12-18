#!/usr/bin/env bash
# Breaks one mechanism at a time and checks that the matching test fails.
# Run in a throwaway clone: docs/audit/phase2/mutations.sh
set -u
cd "$(dirname "$0")/../../../finflow-backend" || exit 1
git diff --quiet -- src || { echo "src has uncommitted changes; refusing"; exit 1; }
M=src/main/java/com/finflow

mutate() { # description, file, perl substitution, test
  perl -0pi -e "$3" "$2"
  if git diff --quiet -- "$2"; then echo "ERROR   mutation did not apply: $1"; return; fi
  if ./mvnw test -Dtest="$4" >/dev/null 2>&1; then echo "SURVIVED  $1  ($4 still passed)"
  else echo "caught    $1  ($4 failed)"; fi
  git checkout -q -- "$2"
}

mutate "ledger writes no longer require a transaction" $M/service/LedgerService.java \
  's/Propagation\.MANDATORY/Propagation.REQUIRED/g' LedgerIntegrityTest
mutate "API key hash not checked" $M/security/ApiKeyAuthFilter.java \
  's/passwordEncoder\.matches\(rawKey, k\.getKeyHash\(\)\)/true/' ApiKeyTest
mutate "rate limit never applies" $M/service/RateLimitService.java \
  's/count <= limit/true/' RateLimitTest
mutate "signature ignores the secret" $M/service/WebhookService.java \
  's/secret\.getBytes/"constant".getBytes/' WebhookTest
mutate "all endpoints are public" $M/config/SecurityConfig.java \
  's/anyRequest\(\)\.authenticated\(\)/anyRequest().permitAll()/' ApiKeyTest
