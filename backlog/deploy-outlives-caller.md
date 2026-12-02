---
status: ready
priority: P1
---

# A garrison deploy.sh starts outlives the shell that ran it

## Why
deploy.sh starts the garrison with `nohup sh tools/ops/start-garrison.sh &`. On Windows, nohup doesn't take java
out of the caller's process tree, so a deploy run through an agent's Bash tool dies when that call times out.
field757 went silent at 09:01:59Z on 2026-12-01, exactly 600 s after its deploy started: no shutdown hook ran and no
hs_err was written.

The garrison watch's one restart (docs/watches/garrison.md) runs from a Claude session, so it is exposed in the same
way: the brief's restart line (`launcher` `Briefs`) says to run deploy.sh. The operator left the choice to the stream
on 2026-12-01: keep the restart and fix the launch, rather than hold the restart. Until the fix lands, a session
deploys from a terminal tab, never through its Bash tool.

## Done when
1. A test starts a stand-in process through deploy's launch line from a child shell, kills the parent shell's tree,
   and finds the stand-in still alive. Today it dies.
2. deploy.sh launches java outside the caller's job, for example with `Start-Process` or `cmd //c start /b`. The PID
   file and log stay as they are today.
3. A scheduled session's restart brings the garrison back and it is still answering 15 minutes later.
