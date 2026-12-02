#!/bin/sh
# Starts a shell script so it outlives the shell that ran this: the caller killed - a Bash call timed out - with its
# MSYS process group or its tree of parent PIDs, or its console closed - a terminal tab shut - leaves it running.
# nohup and & don't do that on Windows: the script stays in the caller's process group and console, and a SIGKILL to
# the group reaches the stub an exec of a native program leaves, and so the program (DetachShTest). Here PowerShell's
# Start-Process starts it in a hidden console of its own; sh started by a native parent is a process group of its
# own, and PowerShell, its parent, exits at once, so no walk of parent PIDs from the caller reaches it either. It runs
# in the caller's directory with the caller's environment, its output its own business (start-garrison.sh writes its
# own files). The environment passes through a native program, so MSYS rewrites a value that looks like a POSIX path
# (/c/x arrives as C:/x): a value that must arrive byte for byte isn't one to pass this way.
# Usage: detach.sh <script> - a path of letters, digits and _ . / : - only, as Start-Process passes it on unquoted.
[ $# -eq 1 ] || { echo "usage: detach.sh <script>" >&2; exit 2; }
case "$1" in
  '' | *[!A-Za-z0-9_./:-]*) echo "detach.sh: '$1' - a script's path of letters, digits and _ . / : - only" >&2; exit 2 ;;
esac
[ -f "$1" ] || { echo "detach.sh: no script $1" >&2; exit 2; }
SH=$(cygpath -w "$(command -v sh)")
DIR=$(cygpath -w "$(pwd)")
# A quote would end PowerShell's string; Start-Process reads [ and ] as wildcards, and so another directory.
case "$SH$DIR" in *"'"* | *\[* | *\]*) echo "detach.sh: a quote or bracket in '$SH' or '$DIR'" >&2; exit 2 ;; esac
powershell -NoProfile -NonInteractive -Command \
  "Start-Process -WindowStyle Hidden -FilePath '$SH' -ArgumentList '$1' -WorkingDirectory '$DIR' -ErrorAction Stop" \
  < /dev/null || { echo "detach.sh: Start-Process didn't start $1" >&2; exit 1; }
