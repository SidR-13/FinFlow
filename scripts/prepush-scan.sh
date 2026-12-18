#!/usr/bin/env bash
# Scan the current branch and, only if every check passes, optionally push it.
#
#   scripts/prepush-scan.sh                   scan only
#   scripts/prepush-scan.sh --push [remote]   scan, then push (default remote: origin)
#
# Extra private patterns (your name, and so on) go one regular expression per line in
# .git/info/prepush-patterns, which is never committed.
set -euo pipefail

fail() { echo "prepush-scan: BLOCKED: $*" >&2; exit 1; }

push=false
remote=origin
case "${1:-}" in
  "") ;;
  --push) push=true; remote="${2:-origin}" ;;
  *) fail "unknown argument: $1" ;;
esac

cd "$(git rev-parse --show-toplevel)"
branch=$(git symbolic-ref --quiet --short HEAD) || fail "detached HEAD"
[[ "$branch" != master ]] || fail "refusing to push master; open a pull request"
sha=$(git rev-parse HEAD)

work=$(mktemp -d "${TMPDIR:-/tmp}/scan.XXXXXX")
trap 'rm -rf "$work"' EXIT

# 1. Secrets, over the whole history of this branch. A standalone clone, because scanning a
#    mounted working repository has hit a git permission error and still exited 0.
git clone -q --no-local . "$work/repo"
git -C "$work/repo" checkout -q --detach "$sha"
chmod -R a+rX "$work"
status=0
docker run --rm -v "$work/repo":/repo:ro ghcr.io/gitleaks/gitleaks:v8.30.1 \
  git /repo --log-opts="HEAD" --no-banner --no-color --redact --verbose --exit-code 1 \
  >"$work/gitleaks.log" 2>&1 || status=$?
cat "$work/gitleaks.log"
[[ $status -eq 0 ]] || fail "gitleaks exited $status"
! grep -q ' ERR ' "$work/gitleaks.log" || fail "gitleaks logged an error, so the scan is not trustworthy"

# 2. The scan must have covered every commit that changes text.
expected=$(git log "$sha" --no-merges --format=%x40 --numstat |
  awk '/^@/{if(n)c++; n=0; next} $1+$2>0{n=1} END{if(n)c++; print c+0}')
grep -q " $expected commits scanned" "$work/gitleaks.log" || fail "expected $expected commits scanned"

# 3. Local paths and personal strings in what would be new on the remote: added lines in every
#    commit, and commit messages. The [x] brackets stop this file from matching itself.
#    Names of private local files go in .git/info/prepush-patterns (one regex per line, never committed).
git log "$sha" --not --remotes=origin --format='%B' -p --no-color >"$work/outgoing"
grep -v '^-' "$work/outgoing" >"$work/added" || true
{
  echo '/Users/[A-Za-z]'
  echo '/var/[f]olders/'
  cat "$(git rev-parse --git-dir)/info/prepush-patterns" 2>/dev/null || true
} | grep -v '^[[:space:]]*$' >"$work/patterns"
status=0
grep -n -i -E -f "$work/patterns" "$work/added" >"$work/hits" || status=$?
if [[ $status -eq 0 ]]; then
  # Commit trailers carry addresses on purpose; show what matched so it can be judged.
  cat "$work/hits"
  fail "local path or personal string in outgoing commits"
fi
[[ $status -eq 1 ]] || fail "the personal-string check itself failed (grep exit $status)"

echo "prepush-scan: PASSED for $branch at ${sha:0:7} ($expected commits scanned)"

if $push; then
  # Push exactly the commit that was scanned.
  git push "$remote" "$sha:refs/heads/$branch"
else
  echo "prepush-scan: nothing pushed (run with --push to push)"
fi
