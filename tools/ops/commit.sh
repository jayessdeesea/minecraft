#!/bin/sh
# Lands the change of the worktree this is run in through the landing queue: the installed land.sh, whose exit is this
# script's (docs/conventions.md, "Landing a change"). The tool commits the tracked changes with the message - `git add`
# new files first - squashes the branch onto main, and waits while the queue verifies and pushes it. Landed with nothing
# more here (0), this then says the commit count on main, what the schedule has due there (due.sh), and the last
# verify's slowest tests; detached (--detach: queued, the tool returning at once) it says nothing more. No landing
# installed is 6, as land.sh's own.
# A message naming backlog items (`Backlog-Item:` trailers, as git reads them) is checked first, before anything is
# committed or queued: each names an item under backlog/ that is at the commit - in the index, or at HEAD and deleted by
# this change - whose front matter (the lines between a first line `---` and the next) has a one-word `status:` of
# backlog/README.md's lifecycle and, while in-progress, a `stream:`. One that is not, an empty value, or a
# `Backlog-Item:` line git does not read as a trailer, is 7: nothing committed, nothing queued. `--detach` with no item is usage, 2: a detached entry with no item has no one to hear it.
# Usage: commit.sh <message file, outside the repo> [--timeout <minutes> | --detach]
LAND="${LANDING_LAND:-C:/mc-state/landing/land.sh}"
if [ ! -f "$LAND" ]; then
  echo "landing is not installed: no $LAND (sh tools/ops/install-landing.sh)" >&2
  exit 6
fi
[ -z "${VERIFY_WORKTREE:-}" ] || echo "VERIFY_WORKTREE is not read: the queue verifies in a worktree of its own" >&2

# the message file is the first argument that is neither a flag nor --timeout's value; the tool parses them again
message="" detach=no after=""
for a in "$@"; do
  if [ "$after" = --timeout ]; then after=""; continue; fi
  case "$a" in
    --detach) detach=yes ;;
    --timeout) after=--timeout ;;
    -*) ;;
    *) [ -n "$message" ] || message=$a ;;
  esac
done
items="" named=0 lines=0
if [ -n "$message" ] && [ -f "$message" ] && [ -r "$message" ]; then
  trailers=$(tr -d '\r' < "$message" | git interpret-trailers --parse --no-divider | grep -i '^backlog-item:')
  items=$(printf '%s\n' "$trailers" | sed -n 's/^[^:]*:[[:space:]]*//; s/[[:space:]]*$//; /./p')
  [ -z "$trailers" ] || named=$(printf '%s\n' "$trailers" | grep -c .)
  lines=$(tr -d '\r' < "$message" | grep -ci '^backlog-item[[:space:]]*:')
  if [ "$lines" -gt "$named" ]; then
    echo "a Backlog-Item: line git does not read as a trailer (one above the message's last paragraph, or a last paragraph that is not all trailers): not fit to hand over, nothing committed, nothing queued" >&2
    exit 7
  fi
  if [ "$named" -gt 0 ] && [ "$(printf '%s\n' "$items" | grep -c .)" -lt "$named" ]; then
    echo "a Backlog-Item: trailer names nothing: not fit to hand over, nothing committed, nothing queued" >&2
    exit 7
  fi
fi
if [ "$detach" = yes ] && [ -z "$items" ]; then
  echo "--detach lands only a message that names its item (Backlog-Item: backlog/<slug>.md): nothing committed, nothing queued" >&2
  exit 2
fi
unfit=0
top=$(git rev-parse --show-toplevel 2>/dev/null)
unfit() {
  echo "$1: $2" >&2
  unfit=1
}
# a key's value is one word, quoted or not, a comment allowed after it
value() {
  printf '%s\n' "$front" | sed -n "s/^$1:[[:space:]]*[\"']\{0,1\}\([^[:space:]\"'#]*\)[\"']\{0,1\}[[:space:]]*\(#.*\)\{0,1\}$/\1/p" | head -n 1
}
# one item a line, taken as written: never split on spaces or expanded as a glob, and a path git is given is literal
while IFS= read -r item; do
  [ -n "$item" ] || continue
  case "$item" in
    *[![:alnum:]/._-]* | backlog/README.md | backlog/*/*) unfit "$item" "not a backlog item (backlog/<slug>.md)"; continue ;;
    backlog/*.md) ;;
    *) unfit "$item" "not a backlog item (backlog/<slug>.md)"; continue ;;
  esac
  # at the commit: in the index, or at HEAD and deleted by this change (git rm, or gone from the worktree)
  if [ -z "$top" ]; then
    unfit "$item" "not in a repository"
    continue
  fi
  if ! git -C "$top" --literal-pathspecs ls-files --error-unmatch -- "$item" > /dev/null 2>&1; then
    if git -C "$top" cat-file -e "HEAD:$item" 2> /dev/null && [ ! -e "$top/$item" ]; then
      continue
    fi
    unfit "$item" "not tracked: git add it"
    continue
  fi
  [ -f "$top/$item" ] || continue
  # the front matter: the lines after a first line `---` up to the next `---`; one never closed is none
  front=$(tr -d '\r' < "$top/$item" | awk 'NR == 1 { if ($0 != "---") exit 1; next } $0 == "---" { closed = 1; exit } { print } END { if (!closed) exit 1 }') || {
    unfit "$item" "no front matter: a first line --- and a closing ---"
    continue
  }
  status=$(value status)
  case "$status" in
    proposed | ready | in-progress | blocked | needs-decision | landed | rework) ;;
    "") unfit "$item" "no status: of one word in its front matter"; continue ;;
    *) unfit "$item" "status: $status is none of the lifecycle's (backlog/README.md, \"Item format\")"; continue ;;
  esac
  if [ "$status" = in-progress ]; then
    case "$(value stream)" in
      "" | "~" | null | Null | NULL) unfit "$item" "in-progress with no stream: naming its branch" ;;
    esac
  fi
done << EOF
$items
EOF
if [ "$unfit" -ne 0 ]; then
  echo "not fit to hand over: nothing committed, nothing queued" >&2
  exit 7
fi

sh "$LAND" "$@"; landed=$?
[ "$landed" -eq 0 ] || exit "$landed"
# detached (--detach), 0 is queued, not landed: the branch is at its source, so there is no count on main to say
[ "$detach" = no ] || exit 0
git rev-list --count HEAD && sh "$(dirname "$0")/due.sh" HEAD
sh "$(dirname "$0")/hotspots.sh" --slowest
exit 0
