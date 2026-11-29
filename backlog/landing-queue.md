---
status: landed
priority: P1
---

# Landing many streams of work: the local merge queue's last two pieces

## Why
The queue is how a change lands (docs/conventions.md, "Landing a change"). Its last two pieces made it sturdier: thread
dumps before the verify watchdog's kill, and a reinstall that never waits for an empty queue - with several streams the
queue is rarely empty, and every waiting `land` held the one installed jar open. What stays open about the queue is
backlog/landing-queue-open.md.

## Done when
1. Every commit on main past the cutover carries one `Landing-Id` and the journal's `Verified` for it on its parent
   (`landing audit` clean, nothing noted as unchecked).
2. A verify the watchdog ends has a thread dump of each JVM in its tree in `verify.killed.log`.
3. An install never waits for the queue: `landing-<sha>.jar` beside the others, `landing.args` the one home of which
   is installed, a waiter on an older jar that meets a line it cannot read answering 5.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| The audit | `java @C:/mc-state/landing/landing.args audit` | exit 0, nothing noted as unchecked | each install | a violation the change caused |
| What is installed | `C:/mc-state/landing/landing.args` | names `landing-<main's sha at the install>.jar`, the file there | each install | `land.sh` answers 6 "not installed" or "did not start" |
| An install with the queue busy | install-landing.sh's output | 0 with an entry verifying; never "an integrator holds" | the next install with an entry queued | 4, or a waiter answering 6 at a line it cannot read |
| `landing.jar` retired | install-landing.sh's output | "pruned ...landing.jar" at an install after `task.xml` exists | before landing-batches commit 5 installs | - (commit 5 waits for it) |
| Dumps before a kill | `C:/mc-state/landing/verify.killed.log` | "--- before the kill: n JVM(s)" and a "Full thread dump" each | the next stalled or capped verify | the kill not following the dumps |

## Proven
1. proven: `landing audit` after the install (History).
2. proven: ShellPartsTest.aStalledVerifysJvmsAreDumpedBeforeTheKill, aStalledVerifyWithNoLogKeepsItsDumpsAlone,
   aJvmIsAJavaLauncherByName; IntegratorTest's budget rows with the dumps' minute.
3. proven: InstalledJarTest, ReinstallTest, PruneTest; InstallerTest (two installs, two jars; install.lock; args not in
   form prunes nothing; landing.jar only once the task runs on the args; a held jar kept; `java @args` with a space);
   ReviewRowsTest (a waiter on an older jar answers 5, its entry queued; the push names its own jar); ScriptsTest
   (land.sh and the hook on `@args`). not proven: Task Scheduler leaving a running instance at a re-registration - the
   install's survival check says so the first time.

## History
- 2026-11-27 agreed: thread dumps after the watchdog; the reinstall to design, the operator's best guesses taken.
- 2026-11-28 thread dumps: built, reviewed twice (6 findings, all fixed or accepted), landed.
- 2026-11-28 the reinstall: designed (install.lock, not the integrator's, which a run holds its whole budget; the
  jar named by built-from; the superseded jar kept to the next install; landing.jar pruned only after the cutover),
  built, reviewed twice (6 findings, all fixed), submitted.
