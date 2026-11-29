#!/bin/sh
# What the schedule has due on main (docs/conventions.md, "Profile every sixteenth commit", "Due until taken"): a profile
# once main has reached a multiple of 16 that no commit marked `Schedule: profile` stands at or past, a refactor pass
# once it has reached a count 8 past one that no commit marked `Schedule: refactor-pass` stands at or past. Due counts
# don't stack, so each is said once, with the latest count that makes it due. Read from the commit given and its
# first-parent history: its count, and each message's trailers as git parses them (the last paragraph, unfolded).
# Usage: due.sh [commit, default origin/main]
rev="${1:-origin/main}"
count=$(git rev-list --count "$rev") || exit 1
# The count of the newest commit in rev's first-parent history marked `Schedule: <kind>`; 0 with none.
taken() {
  sha=$(git log --first-parent --format='%H%x09%(trailers:key=Schedule,valueonly,unfold,separator=%x1f)' "$rev" |
    awk -F'\t' -v kind="$1" '{ n = split($2, v, "\037")
      for (i = 1; i <= n; i++) { sub(/^[ \t]+/, "", v[i]); sub(/[ \t]+$/, "", v[i]); if (v[i] == kind) { print $1; exit } } }')
  if [ -n "$sha" ]; then git rev-list --count "$sha"; else echo 0; fi
}
profile=$((count - count % 16))
if [ "$profile" -gt 0 ] && [ "$(taken profile)" -lt "$profile" ]; then
  echo "commit $count: a profile is due, since commit $profile (docs/conventions.md, \"Profile every sixteenth commit\")"
fi
if [ "$count" -ge 8 ]; then
  pass=$((count - (count - 8) % 16))
  if [ "$(taken refactor-pass)" -lt "$pass" ]; then
    echo "commit $count: a refactor pass is due, since commit $pass (docs/conventions.md, \"Refactor every sixteenth commit, between profiles\"; sh tools/ops/hotspots.sh)"
  fi
fi
exit 0
