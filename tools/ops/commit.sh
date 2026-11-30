#!/bin/sh
# Lands the change of the worktree this is run in through the landing queue: the installed land.sh, whose exit is this
# script's (docs/conventions.md, "Landing a change"). The tool commits the tracked changes with the message - `git add`
# new files first - squashes the branch onto main, and waits while the queue verifies and pushes it. Landed with nothing
# more here (0), this then says the commit count on main, what the schedule has due there (due.sh), and the last
# verify's slowest tests; detached (--detach: queued, the tool returning at once) it says nothing more. No landing
# installed is 6, as land.sh's own.
# Usage: commit.sh <message file, outside the repo> [--timeout <minutes> | --detach]
LAND="${LANDING_LAND:-C:/mc-state/landing/land.sh}"
if [ ! -f "$LAND" ]; then
  echo "landing is not installed: no $LAND (sh tools/ops/install-landing.sh)" >&2
  exit 6
fi
[ -z "${VERIFY_WORKTREE:-}" ] || echo "VERIFY_WORKTREE is not read: the queue verifies in a worktree of its own" >&2
sh "$LAND" "$@"; landed=$?
[ "$landed" -eq 0 ] || exit "$landed"
# detached (--detach), 0 is queued, not landed: the branch is at its source, so there is no count on main to say
case " $* " in *" --detach "*) exit 0 ;; esac
git rev-list --count HEAD && sh "$(dirname "$0")/due.sh" HEAD
sh "$(dirname "$0")/hotspots.sh" --slowest
exit 0
