---
status: landed
priority: P1
---

# A garrison deploy.sh starts outlives the shell that ran it

## Why
deploy.sh started the garrison with `nohup sh tools/ops/start-garrison.sh &`. On Windows that leaves the garrison in
the caller's MSYS process group and console: a SIGKILL to the group reaches the stub that start-garrison.sh's `exec
java` leaves, and so java. field757 went silent at 09:01:59Z on 2026-12-01, about 600 s after its deploy started from a
Bash call: no shutdown hook ran and no hs_err was written.

The garrison watch's one restart (docs/watches/garrison.md) runs from a Claude session, so it was exposed in the same
way: the brief's restart line (`launcher` `Briefs`) says to run deploy.sh. The operator left the choice to the stream
on 2026-12-01: keep the restart and fix the launch, rather than hold the restart.

## Done when
1. A test starts a stand-in process through deploy's launch line from a child shell, kills the parent shell's tree,
   and finds the stand-in still alive. Today it dies.
2. deploy.sh launches java outside the caller's job, for example with `Start-Process` or `cmd //c start /b`. The PID
   file and log stay as they are today.
3. A scheduled session's restart brings the garrison back and it is still answering 15 minutes later.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| A garrison a session's `deploy.sh` started still answers | `GET /status`, 15 minutes after a launcher session's restart or a deploy run through a Bash call, and runs.log's PID still a java process | answers | the next such deploy | it dies with the call or session that ran deploy.sh |

## Proven
1. proven: `DetachShTest` - the old `nohup ... &` line's stand-in dies with the caller's process group; `detach.sh`'s
   lives through that and through `taskkill /T` of the caller, in the caller's directory and environment. The old
   line lives through a tree kill too (an MSYS exec breaks the parent chain), so the kill that tells them apart, and
   the likelier account of field757 (the field check settles it), is the process group's, not the tree's that this
   item first named.
2. proven in part: `DetachShTest` runs `detach.sh`, the line deploy.sh now runs. Not by a test: start-garrison.sh is
   unchanged, so garrison.pid and the logs are as they were; and the garrison stays in the Claude desktop app's job,
   which nothing kills by - its limit flags are 0, no kill on close (read with QueryInformationJobObject from a Bash
   call, 2026-12-01). Leaving the caller's group, parent chain and console is what "outside the caller" needed.
3. not proven: a field check - the next scheduled restart or Bash-run deploy, read 15 minutes on (In the field).

## Notes
In the desktop app on 2026-12-01, the old line's child outlived every end a main session's Bash call was seen to
have: a timeout (the call moves to the background), TaskStop, a normal exit, and a background call run 900 s. What
ended field757 is so not reproduced; a subagent's Bash call is the one kind not tried. The field row is the check.

## History
- 2026-12-01 written from field757's death, from the operator's answer to a dig session.
- 2026-12-02 submission 1 (20261202T052850Z-67d904c3) withdrawn: DetachShTest's @TempDir, still held by a dying
  stand-in, failed to delete under a loaded verify, and batch 20261202T073936Z-5cec414b charged another member for it;
  the cleanup now waits until the directory is free.
- 2026-12-02 submission 2 from claude/keen-leakey-7168cf: `tools/ops/detach.sh` (a hidden `Start-Process`), deploy.sh's
  launch line through it, `DetachShTest`; landed, waiting on the field.
