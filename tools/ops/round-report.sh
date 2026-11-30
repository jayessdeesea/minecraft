#!/bin/sh
# A live round's digest of the garrison's log and the telemetry store: what to dig into first, counted, with the first
# few of each - the alerts by kind, the deaths, blocks the tables don't know (the store's incidents), the missions and
# objectives, who was taken off a task most often, the changes of activity, who stood idle in the last hour, and what
# was thrown away - then the chat probe (chatprobe.sh). Reads only; the run's lines are gathered into
# $S/round-<run>.log (run-log.sh) for looking further.
# Usage: round-report.sh [run-name, default the last; or a log file] [--no-chat]
S="${GARRISON_RUNS:-C:/mc-state/garrison}"
RUN=""; CHAT=yes
for a in "$@"; do
  case "$a" in --no-chat) CHAT=no ;; *) RUN="$a" ;; esac
done
if [ -f "$RUN" ]; then
  L="$RUN"
else
  [ -n "$RUN" ] || RUN=$(tail -1 "$S/runs.log" 2>/dev/null | cut -d' ' -f1)
  L="$S/round-$RUN.log"
  sh "$(dirname "$0")/run-log.sh" "$RUN" > "$L" || exit 2
fi
# The message of a log line: what follows the logger's name.
msg() { sed -E 's/^[^ ]+ +[A-Z]+ [0-9]+ --- \[[^]]*\] [^ ]+ +: //' | cut -c1-200; }
section() { echo; echo "== $1"; }
echo "$(basename "$L" .log): $(head -1 "$L" | cut -d' ' -f1) to $(tail -1 "$L" | cut -d' ' -f1), $(grep -c "" "$L") lines"

T="$(dirname "$0")/telemetry.sh"
if [ -f "$RUN" ]; then
  section "alerts, deaths, unknown blocks: they're incidents of the store, read by run - give round-report.sh a run's name, not a log file"
else
  section "alerts (telemetry.sh), by kind and soldier"
  sh "$T" alerts run="$RUN" | head -18
  section "deaths (telemetry.sh); the five minutes before each: telemetry.sh death-before hours=N"
  sh "$T" deaths run="$RUN" | tail -10
  section "unknown blocks (telemetry.sh): add each to the block tables"
  sh "$T" unknown-blocks run="$RUN" | head -22
fi

section "[Mission]"
grep "\[Mission\]" "$L" | msg | tail -10
section "[Objectives]"
grep "\[Objectives\]" "$L" | msg | tail -10

if [ -f "$RUN" ]; then
  section "taskings taken off, changes of activity: they're rows of the store, read by run - give round-report.sh a run's name, not a log file"
else
  section "taskings taken off unfinished (telemetry.sh), by soldier and task: how many were churn, how many stalled"
  sh "$T" taken-off run="$RUN" | head -14
  set -- $(TELEMETRY_FORMAT=TabSeparated sh "$T" activity-totals run="$RUN")
  section "changes of activity: ${1:-?}, returns ${2:-?} (telemetry.sh); by soldier, then the commonest"
  sh "$T" activity-changes run="$RUN"
  sh "$T" activity-transitions run="$RUN"
fi

section "idle in the last hour (telemetry.sh): under orders the soldier's, without work the chain of command's, no task beside; the orders before a spell: idle-before"
sh "$T" idle hours=1 | head -14

section "throws away: $(grep -c "throws away" "$L"), by soldier and item"
grep "throws away" "$L" | msg | sed -E 's/^([A-Za-z]+) throws away [0-9]+ of (item [0-9]+).*/\1 \2/' | sort | uniq -c | sort -rn | head -10

if [ "$CHAT" = yes ]; then
  section "chat probe: each answer reads above 0, names what's true, gives no command"
  sh "$(dirname "$0")/chatprobe.sh"
fi
