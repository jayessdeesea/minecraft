#!/bin/sh
# Lands a backlog item's change alone, by named edits to main's copy as it is when run (backlog/README.md, "Lifecycle";
# DEVELOPMENT.md, record.sh): its status, its stream, History entries appended, its Questions or one Notes subsection
# replaced. Edits, not a copy: main's copy moves under a stream - the operator answers, another session appends - and
# an edit names only what this run changes, so what main gained since is kept: History, Questions and Notes are never
# reverted. `status:` and `stream:` are set as given, over whatever main holds - unguarded, the last writer's
# (operator). Questions and a Notes subsection are whole texts someone else may have changed: they are written only
# while main's still match the copy read (--read, the sha `show` printed), else 8, never overwritten unseen. A History
# entry main holds, or one the file names twice, is appended once. The edits are tools/ops/record-edit.awk's.
# Nothing is written in the caller's worktree or on its branch: a branch holding code takes the recorded item by rebase
# onto a main that holds it, so an edit recorded is never made on the branch too - both would conflict there.
# Main is fetched into FETCH_HEAD alone (--refmap=): refs/remotes/origin/main is the integrator's. The new copy is put in
# a temporary worktree at that main and landed from there by commit.sh --detach, whose exit is this script's; the
# worktree, its branch and the temporary directory are removed on every exit. The known limit: with the branch gone,
# the queued request's Landing-Source commit is reachable only until git prunes it (two weeks by default).
# Exits: 0 queued, or nothing to record (main holds every edit); 2 usage or a refusal of form, nothing made; 5 a request
# in refs/queue/ names the item, nothing made; 6 a step of this script's own failed; 8 Questions or the Notes
# subsection changed on main since --read, nothing made; any other is commit.sh's, passed through as it is (6 its own
# or land's, 7 the item unfit to hand over).
# Usage: record.sh show <backlog/<slug>.md>
#      | record.sh <backlog/<slug>.md> <message file> [--read <sha>] [--status <word>] [--stream <branch>]
#          [--history <file>] [--questions <file>] [--notes '### <title>' <file>] [--whole <file>]
set -f
usage() {
  echo "usage: record.sh show <backlog/<slug>.md>" >&2
  echo "     | record.sh <backlog/<slug>.md> <message file> [--read <sha>] [--status <word>] [--stream <branch>]" \
    "[--history <file>] [--questions <file>] [--notes '### <title>' <file>] [--whole <file>]" >&2
  exit 2
}
refuse() {
  echo "record.sh: $1" >&2
  exit "${2:-2}"
}
form() {
  case "$1" in
    *[![:alnum:]/._-]* | backlog/README.md | backlog/*/*) refuse "$1: not a backlog item (backlog/<slug>.md)" ;;
    backlog/*.md) ;;
    *) refuse "$1: not a backlog item (backlog/<slug>.md)" ;;
  esac
}
readable() {
  { [ -f "$1" ] && [ -r "$1" ]; } || refuse "$1: no file to read"
}
top=$(git rev-parse --show-toplevel 2> /dev/null) || refuse "not in a repository"
here=$(cd "$(dirname "$0")" && pwd)
g() { git -C "$top" "$@"; }
fetch() {
  g fetch -q --refmap= origin refs/heads/main || refuse "git fetch origin main failed: nothing made" 6
  main=$(g rev-parse -q --verify 'FETCH_HEAD^{commit}') || refuse "the fetched main not read: nothing made" 6
  short=$(printf %.12s "$main")
}

if [ "${1:-}" = show ]; then
  [ $# -eq 2 ] || usage
  form "$2"
  fetch
  g cat-file -e "$main:$2" 2> /dev/null || refuse "$2: not on main $short"
  echo "read $main"
  g cat-file blob "$main:$2" || refuse "$2: main's copy not read" 6
  exit 0
fi

[ $# -ge 2 ] || usage
item=$1 message=$2
shift 2
form "$item"
read="" status="" stream="" history="" questions="" qset="" heading="" notes="" whole="" given=""
while [ $# -gt 0 ]; do
  case " $given " in *" $1 "*) refuse "$1 given twice" ;; esac
  case "$1" in
    --read | --status | --stream | --history | --questions | --whole) [ $# -ge 2 ] && [ -n "$2" ] || usage ;;
    --notes) [ $# -ge 3 ] && [ -n "$2" ] && [ -n "$3" ] || usage ;;
    *) usage ;;
  esac
  given="$given $1"
  case "$1" in
    --read) read=$2 ;;
    --status) status=$2 ;;
    --stream) stream=$2 ;;
    --history) history=$2 ;;
    --questions) questions=$2 qset=1 ;;
    --whole) whole=$2 ;;
    --notes) heading=$2 notes=$3; shift ;;
  esac
  shift 2
done
case "$status" in
  "" | proposed | ready | in-progress | blocked | needs-decision | landed | rework) ;;
  *) refuse "--status $status: none of the lifecycle's (backlog/README.md, \"Item format\")" ;;
esac
if [ -n "$stream" ]; then
  case "$stream" in *[!A-Za-z0-9/._-]*) refuse "--stream $stream: not a branch name" ;; esac
  git check-ref-format --branch "$stream" > /dev/null 2>&1 || refuse "--stream $stream: not a branch name"
fi
if [ -n "$heading" ]; then
  case "$heading" in
    *"
"*) refuse "--notes: a heading of one line, ### <title>" ;;
    "### "?*) ;;
    *) refuse "--notes $heading: not a subsection heading (### <title>)" ;;
  esac
fi
for f in "$history" "$questions" "$notes" "$whole"; do
  [ -z "$f" ] || readable "$f"
done
[ -n "$status$stream$history$qset$heading$whole" ] || refuse "no edit: name at least one of --status, --stream, --history, --questions, --notes, --whole"
if [ -n "$whole" ] && [ "$given" != " --whole" ]; then
  refuse "--whole is the item entire: no other flag with it"
fi
if [ -n "$qset$heading" ] && [ -z "$read" ]; then
  refuse "--questions and --notes need --read <sha>: the main you read them at (record.sh show)"
fi
readable "$message"
# the message is read from the temporary worktree: a relative path is made the caller's
case "$message" in
  /* | [A-Za-z]:*) ;;
  *) message="$(pwd)/$message" ;;
esac
# the message names the item, and only it, as a trailer, as commit.sh and git read it
named=$(tr -d '\r' < "$message" | git interpret-trailers --parse --no-divider | grep -i '^backlog-item:' \
  | sed 's/^[^:]*:[[:space:]]*//; s/[[:space:]]*$//; /^$/d')
[ "$named" = "$item" ] || refuse "the message must name $item, and only it, by a trailer Backlog-Item: $item: nothing made"

fetch
if [ -n "$read" ]; then
  { at=$(g rev-parse -q --verify "$read^{commit}") && g merge-base --is-ancestor "$at" "$main"; } \
    || refuse "--read $read: not a main you read (no ancestor of origin/main $short): show the item again"
fi
# a request still queued that names the item: its copy is not yet main's, so an edit now would be read against a
# main about to move under it
tab=$(printf '\t')
queued=$(g for-each-ref --format='%(refname:strip=2)%09%(trailers:key=Backlog-Item,valueonly,separator=%x20)' refs/queue/ \
  | while IFS=$tab read -r id names; do
    for n in $names; do
      if [ "$n" = "$item" ]; then echo "$id"; exit 0; fi
    done
  done)
if [ -n "$queued" ]; then
  refuse "landing $queued names $item and is still queued: run again once it settles (\`landing state $queued\`) - \
a settled entry's ref may linger until the integrator's next run: nothing made" 5
fi
if g cat-file -e "$main:$item" 2> /dev/null; then
  [ -z "$whole" ] || refuse "$item: on main $short already - --whole is only for an item never on main: name its edits"
elif [ -n "$(g log -1 --format=%H "$main" -- "$item")" ]; then
  refuse "$item: deleted from main: nothing to edit"
elif [ -z "$whole" ]; then
  refuse "$item: not on main: it lands with its code, or --whole"
fi

slug=${item#backlog/}
slug=${slug%.md}
tmp=$(mktemp -d "${TMPDIR:-/tmp}/record.XXXXXX") || refuse "no temporary directory: nothing made" 6
tree="$tmp/tree"
rbranch="record/$slug-$(date -u +%Y%m%dT%H%M%SZ)-$$"
# the temporary worktree, its branch and directory removed whole; what is not removed is said, the exit kept
clean() {
  if [ -d "$tree" ] && ! g worktree remove --force "$tree"; then
    echo "record.sh: the temporary worktree $tree not removed" >&2
  fi
  if g rev-parse -q --verify "refs/heads/$rbranch" > /dev/null && ! g branch -q -D "$rbranch"; then
    echo "record.sh: the temporary branch $rbranch not removed" >&2
  fi
  rm -rf "$tmp" || echo "record.sh: $tmp not removed" >&2
}
trap clean EXIT
trap 'exit 6' HUP INT TERM

if [ -n "$whole" ]; then
  cp "$whole" "$tmp/new.md" || refuse "$whole not copied: nothing made" 6
else
  g cat-file blob "$main:$item" > "$tmp/main.md" || refuse "main's $item not read: nothing made" 6
  absent=1
  if [ -n "$read" ] && g cat-file blob "$at:$item" > "$tmp/read.md" 2> /dev/null; then absent=""; fi
  STATUS=$status STREAM=$stream HISTORY=$history QSET=$qset QUESTIONS=$questions NOTES_HEADING=$heading NOTES=$notes \
    READ="$tmp/read.md" READ_ABSENT=$absent awk -f "$here/record-edit.awk" "$tmp/main.md" > "$tmp/new.md"
  edited=$?
  case "$edited" in
    0) ;;
    2 | 8) exit "$edited" ;;
    *) refuse "record-edit.awk failed (exit $edited): nothing made" 6 ;;
  esac
  if cmp -s "$tmp/main.md" "$tmp/new.md"; then
    echo "nothing to record: origin/main $short holds every edit"
    exit 0
  fi
fi

g worktree add -q -b "$rbranch" "$tree" "$main" || refuse "no temporary worktree at main $short: nothing made" 6
{ mkdir -p "$tree/backlog" && cp "$tmp/new.md" "$tree/$item" && git -C "$tree" add -- "$item"; } \
  || refuse "$item not put in the temporary worktree: nothing made" 6
changed=$(git -C "$tree" status --porcelain)
[ "$(printf '%s\n' "$changed" | cut -c4-)" = "$item" ] \
  || refuse "more than $item differs from main in the temporary worktree: nothing made
$changed" 6
(cd "$tree" && sh "$here/commit.sh" "$message" --detach)
landed=$?
[ "$landed" -ne 0 ] || git -C "$tree" diff --no-color "$main" -- "$item"
exit "$landed"
