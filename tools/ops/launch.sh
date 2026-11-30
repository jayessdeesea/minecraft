#!/bin/sh
# The scheduled task's one entry, run in a worktree of its own detached at origin/main (C:/mc-worktrees/launcher):
# every commit there passed the queue, so what runs is what landed, never a tree mid-change. A tree with changes, or
# on a branch, is refused. It fetches main and, behind it, moves to it and runs itself again once - the body is
# main(), so sh has read all of it before the checkout replaces the file. A fetch that fails or takes over 30 s goes on
# with the tree it has, said in the pass's line: a PAGE check doesn't die with the network. Then the garrison watch's
# pass.
# Usage: launch.sh
main() {
  top=$(git -C "$(dirname "$0")" rev-parse --show-toplevel) || { echo "launch.sh: $(dirname "$0") is in no git tree" >&2; exit 1; }
  cd "$top" || exit 1
  changes=$(git status --porcelain) || { echo "launch.sh: git status failed in $top - its state unknown: refused" >&2; exit 1; }
  if [ -n "$changes" ]; then
    echo "launch.sh: $top has changes - the launcher runs only what landed: refused" >&2
    echo "$changes" >&2
    exit 1
  fi
  if branch=$(git symbolic-ref -q --short HEAD); then
    echo "launch.sh: $top is on branch $branch - the launcher runs detached at origin/main: refused" >&2
    exit 1
  fi
  if [ -z "${LAUNCH_UPDATED:-}" ]; then
    if ! timeout 30 git fetch -q origin main; then
      LAUNCH_STALE="fetch failed"
      export LAUNCH_STALE
    elif [ "$(git rev-parse HEAD)" != "$(git rev-parse origin/main)" ]; then
      git checkout -q --detach origin/main || { echo "launch.sh: couldn't move $top to origin/main" >&2; exit 1; }
      LAUNCH_UPDATED=1 exec sh "$top/tools/ops/launch.sh" "$@"
    fi
  fi
  exec sh tools/ops/watch-pass.sh
}
main "$@"
