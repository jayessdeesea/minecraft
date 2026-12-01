#!/bin/sh
# The scheduled task's one entry, run in a worktree of its own detached at origin/main (C:/mc-worktrees/launcher):
# every commit there passed the queue, so what runs is what landed, never a tree mid-change. A tree with changes, or
# on a branch, is refused. It fetches main and, behind it, moves to it and runs itself again once - the body is
# main(), so sh has read all of it before the checkout replaces the file. A fetch that fails or takes over 30 s goes on
# with the tree it has, said in the pass's line: a PAGE check doesn't die with the network. Then the launcher's jar -
# built again only when launcher/ or the root pom.xml differs from what it was last built from, recorded beside it
# under target/, outside git's files - runs the garrison watch's pass.
# `done <token> "<line>"` ends a session the pass started, and `spend <token>` says its spend so far against the token
# cap, `go` or `stop`: neither refuses the tree nor fetches, so a session asks and ends whatever it left. Each runs the
# jar that is there, built only when there is none: the pass is what builds, and a build beside a pass that has the jar
# open would fail on Windows and stop the session that asked.
# LAUNCH_MVN and LAUNCH_JAVA (default mvn, java) name the programs, for tests.
# Usage: launch.sh | launch.sh spend <token> | launch.sh done <token> "<what was found>"
main() {
  top=$(git -C "$(dirname "$0")" rev-parse --show-toplevel) || { echo "launch.sh: $(dirname "$0") is in no git tree" >&2; exit 1; }
  cd "$top" || exit 1
  if [ "${1:-}" = done ] || [ "${1:-}" = spend ]; then
    jar=$(ls launcher/target/launcher-*-app.jar 2>/dev/null | head -1)
    [ -n "$jar" ] || build
    exec "${LAUNCH_JAVA:-java}" -jar "$jar" "$@"
  fi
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
  build
  exec "${LAUNCH_JAVA:-java}" -jar "$jar" pass
}

# Sets $jar: the shaded jar, built first when what it's built from changed. A failed build exits 1 with its first ERROR.
build() {
  from=$(git rev-parse HEAD:launcher HEAD:pom.xml) || { echo "launch.sh: no launcher/ or pom.xml at HEAD in $top" >&2; exit 1; }
  from=$(echo $from)
  record=launcher/target/built-from
  jar=$(ls launcher/target/launcher-*-app.jar 2>/dev/null | head -1)
  [ -n "$jar" ] && [ "$(cat "$record" 2>/dev/null)" = "$from" ] && return 0
  if ! out=$("${LAUNCH_MVN:-mvn}" -o -q -pl launcher clean package -DskipTests 2>&1); then
    echo "launch.sh: the launcher's build failed: $(echo "$out" | grep -m1 'ERROR')" >&2
    exit 1
  fi
  jar=$(ls launcher/target/launcher-*-app.jar 2>/dev/null | head -1)
  [ -n "$jar" ] || { echo "launch.sh: the launcher built, and no launcher/target/launcher-*-app.jar" >&2; exit 1; }
  echo "$from" > "$record"
}
main "$@"
