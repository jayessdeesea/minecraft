#!/bin/sh
# The suite as the commit gate runs it - from clean classes, every module, offline - printing only failures and the
# build result. Four test threads (junit-platform.properties), so the dev server and the garrison keep their CPU.
# VERIFY_SCOPE says how much: unset (or empty) or "whole" the whole suite; "build" every module built, its tests compiled
# and none run; "tests" every module still built, and only the test classes VERIFY_TESTS names run (comma-separated,
# simple or fully qualified, as surefire's -Dtest takes them), a module naming none of them not failed for it. Any other
# scope, or "tests" naming no class, is a misuse: said on stderr and in $VERIFY_LOG, exit 2, before anything is cleaned -
# a gate asked for what it cannot run must not answer as if it had run something, and the queue reads only the log.
# Maven writes its whole output to $VERIFY_LOG and runs to its end - no reader of its output can exit early and leave
# it running on, its classes deleted under it by the next verify's clean. What is printed is read from the log after:
# the first 20 failure lines and the BUILD line. The exit is Maven's, or 2 on a misused scope: the landing queue's
# verifier reads the log and the exit, never this printing. With no VERIFY_LOG the log is a temp file, gone when this
# exits.
cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)" || exit 1
misuse() {
  echo "verify.sh: $1" >&2
  if [ -n "$VERIFY_LOG" ]; then
    echo "verify.sh: $1" > "$VERIFY_LOG"
  fi
  exit 2
}
case "${VERIFY_SCOPE:-whole}" in
  whole) set -- ;;
  build) set -- -DskipTests ;;
  tests)
    if [ -z "$(printf '%s' "$VERIFY_TESTS" | tr -d ', \t')" ]; then
      misuse "VERIFY_SCOPE=tests needs VERIFY_TESTS to name a test class, got '$VERIFY_TESTS'"
    fi
    set -- "-Dtest=$VERIFY_TESTS" -Dsurefire.failIfNoSpecifiedTests=false ;;
  *) misuse "VERIFY_SCOPE=$VERIFY_SCOPE is not a scope (whole, build or tests)" ;;
esac
if [ -n "$VERIFY_LOG" ]; then
  log="$VERIFY_LOG"
else
  log=$(mktemp) || exit 1
  trap 'rm -f "$log"' EXIT
fi
rm -rf */target/classes */target/test-classes
mvn -o verify -fae "$@" > "$log" 2>&1; status=$?
grep -E "Tests run:.*(Fail|Err)[a-z]*: [1-9]|BUILD|ERROR\]" "$log" | awk 'NR <= 20 || /BUILD/'
exit "$status"
