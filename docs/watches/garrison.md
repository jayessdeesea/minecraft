# The garrison watch

How an agent watches the running garrison toward goals the operator has set, pass after pass, with nobody at the
keyboard (operator, 2026-11-23: watch over the runtime for consistent goals). A run is started by hand, with a prompt
that names the goals and points here; this file is the standing procedure, the prompt only what's particular to the
run. A run from the schedule reads the PAGE assertions, and the whole set with the DIGs every four hours, keeps what
they find by fingerprint, and becomes a session - under the one cap - only for a finding new or doubled, which it
reports ("A run from the schedule", below); where it's going - sessions that build - is backlog/watches.md.

## What a run is given
- **The goals**, each with what "met" looks like in the world or the registers - "the tree farm mission at chunk
  (2, 3) DONE", not "improve farming". The watch stops when they're all met.
- **What it may order.** Orders to the garrison go through the operator's chat (`POST /chat`), and only for the goals.
- **What it may not touch.** `C:/mc-state/garrison/garrison.args` is the operator's: the assistant's settings deny
  editing it, and any shell command that names it. It's read as a file, never through a shell command.

## State between passes
A pass may begin in a new context with nothing remembered, so what a run knows is on disk, and a pass starts by
reading it - not by rediscovering it:
- **The goals** - `C:/mc-state/garrison/watch-goals.json`: each goal, what "met" is, its status (`open`, `met`), since
  when, and the evidence. A pass changes a goal's status and evidence, never its wording: the goals are the operator's.
- **The watch log** - `C:/mc-state/garrison/watch-log.md`, its last entries: what the last pass found, changed and left,
  read from the last watch pass's entries, the dispatcher's `[Dispatch]` entries between them passed over.
- **The repository** - `git log --oneline -8` and `git status`: what's committed, what's pushed, what's still in the tree.
- **The running build** - the last line of `C:/mc-state/garrison/runs.log` against `origin/main`.
- **The queue** - `landing audit` (docs/conventions.md, "Landing a change"): each `[Fault]` it prints goes in the watch
  log for the operator before anything is landed; a halted queue lands nothing until the operator resumes it.
Then a health check before any new work: the garrison answers (`GET /clock`), the Minecraft server is up, and the
build running is the one last deployed. A pass that finds the last one's work broken mends that first.

## A pass
1. **Stats first.** `GET /status`, the store's queries (each with its parameters in DEVELOPMENT.md, "The telemetry
   queries") and the latest hourly logs (`C:/mc-state/garrison/logs/`), against the last pass's numbers in the watch log:
   - **Deaths** - each soldier's `deaths` in its condition, and `telemetry.sh deaths run=<run>` (the store's death
     incidents; `death-before hours=1` the five minutes before each). A new death is dug into before anything else: who,
     where, what killed it, what it was ordered to do, whether a change of ours caused it.
   - **Each goal's progress and its rate** - `[Mission]` lines: columns, cells, fixtures left. A count that hasn't moved
     since the last pass is a stall, and a stall is dug into, whatever else is going on.
   - **Retries that aren't working** - `[Retry]` (a thing failed four times running at one target, said again at each
     doubling: `bot.supply.Setbacks`), `[Outcome] loop` (four trips running that moved nothing: `app.ErrandLedger`),
     `telemetry.sh stalled hours=1` (a task's count not falling), `couldn't` and `gives up` lines, crowding alerts
     (`telemetry.sh alerts run=<run>`). Each is somebody not
     accomplishing what it was sent to do: dug into from its count and its reason, not waited on.
   - **Orders, followed or not.** An order is followed down the chain: what was given (`[PL -> squad]`, the squad
     leader's FRAGO, a soldier's tasking - each issued under the one above it, `telemetry.sh orders run=<run>`),
     whether it was taken (WILCO, CANTCO, a decision
     that failed - by rules, `[Fault] PL's decision failed` or `[Fault] Alpha's squad leader's decision failed`, once with
     its stack, then an alarm a minute while it lasts (`telemetry.sh faults run=<run>`), and in the dawn review; by a
     model, "no decision - keeping
     the current objectives" or "no decision - squad keeps its last order" each time - a `[Guardrail]` putting a squad on
     something else), and how long from given to
     worked. Three things are dug into, each as a blocker is: an order **not followed** - given and never worked, or
     overridden every cycle; one that **takes too long** - given at dawn and its squad on it an hour later, a mission
     opened and nobody on it; and one **mangled or unclear** - cut short, over-long, naming a place or a thing that
     isn't there, or reading differently at the echelon below. A dropped decision can be silent but for what the squads
     do: squads standing where the hour's order wouldn't put them are an order to follow down.
   - **Transit against work.** `telemetry.sh errands hours=<n>` sums each routine's spells with the hands - the blocks
     walked and the items moved and used up - and `unpaid hours=<n>` names who walked far for little, from where and
     out to where (`app.ErrandLedger`). A routine walking more than it works - tens of blocks an
     item, spells that move nothing - is dug into like a stall, whatever its mission's count is doing: the walking is
     where the time went. The questions, each answered by an eval and not a guess (`PavingRateIT` is the pattern: the
     same job, the squad set up two ways, minutes and blocks-an-item for each): is it the pack (what it carries that
     the job doesn't want, what it lacks that it does), the stores (too far, full, the wrong thing in them), or the way
     the job is done?
   - **Anti-entropy, and why it ran.** Whenever a built site is put back to its template - a review reopening one, the
     conformance pass fixing a cell - the log says what was different and, where it can be told, who or what made it
     so (`act` rows name the routine and the tool: `telemetry.sh cell-acts x=<x> y=<y> z=<z> hours=<n>`, every act at
     the cell, and `soldier-acts run=<run> unit=<name>`). A difference that comes back, or one the force itself made, is a
     defect upstream of the repair: found and fixed there, not left to the repair to keep mending.
   - **Faults** (`[Fault]`, the first of each with its stack; `telemetry.sh faults run=<run>`, each one's life), STALLED
     and CANTCO soldiers, squads with no task, the night's ore.
2. **The biggest blocker to the goals, one.** Found from the stats, not from a list of ideas. What doesn't serve the
   goals goes to `backlog/`, not into code. A blocker that is held - waiting on the operator's word (step 4) or on the
   deploy of its landed fix (step 7) - is set aside, named in the watch log with what holds it, and the pass takes the
   next; a held fix isn't one of step 4's two that didn't move the goal. A pass with nothing but held blockers is one
   in which no goal's measure moved ("Stopping").
3. **Reproduce it first: a goal that isn't moving gets an eval, in that pass.** Not a reading of the log and a guess:
   a simulation or a unit test of the thing the goal is waiting on, written to fail for the reason seen live - and
   more than one where the cause isn't sure, each a different guess at it. An eval that passes has ruled its guess
   out, which is worth as much as the one that fails. The evals stay in the suite.
   **For a soldier that can't get somewhere, the eval is already half written.** Whenever a soldier stands stuck the
   garrison keeps the ground round it and drafts a case beside it (`garrison-state/worlds/<soldier>-<time>.json` and
   `.case.json`: where it stood, what it carried, where it was going). So the first move isn't a scenario built by
   hand: run `StuckTriageIT`, which replays the newest of those cases, each soldier alone on its recorded ground, and
   writes a table (`app/target/stuck-triage.txt`). REACHED: alone it gets there, so live it was held by something else -
   a crowd, its tasking, another soldier's block - and that is where to look. STUCK: a fault of the soldier's own, or a
   gap in the simulated server (both have been found this way); read its replay's log
   (`app/target/sim/triage-<case>.log`), fix it, and register the case under `app/src/test/resources/stuck/` so it
   holds the fix (docs/architecture.md, the stuck evals). BEYOND: its goal lay past the ground kept - no verdict. A
   pass that sees "no route", CANTCO or a soldier stationary reads the newest cases.
4. **Fix it at the root**, by the project's rules (AGENTS.md) and the way any change is made
   (docs/development-lifecycle.md): a fix that touches shared state is designed first, and a re-design is in scope.
   What a pass can't supply is the operator's word: where the fix needs a rule not written, or the design names a
   decision for the operator, the pass builds nothing of it until the operator has given it: the design and the
   question go in its backlog item (step 9), and the watch log points at it. A retry that repeats what failed is not a
   fix (docs/conventions.md, "A retry changes something") - and that holds for the watch itself: two fixes for one
   blocker that didn't move its goal, and the third isn't another patch. What was learned is written in the watch
   log, and the blocker is looked at afresh - its eval and its log handed to another agent with a clean context, told
   the facts and not the theory.
5. **Prove it before the verify.** `sh tools/ops/quick.sh`, then the slow simulations the change touches, by name: a
   verify takes 38 to 59 minutes, and one failed on a test that could have been run first is most of an hour lost.
6. **Land** with `sh tools/ops/commit.sh <message file>` - docs and backlog in the same change - and read its exit by
   the table (docs/conventions.md, "Landing a change"). One landing in flight; what is edited while it waits is the
   next landing's. Halted (4) or landing itself failed (6) is written in the watch log for the operator, and the pass
   goes on with what needs no landing.
7. **Deploy** with `sh tools/ops/deploy.sh`, which starts main as it stands: every commit landed since the build
   running goes out, not only the watch's. Not more than once in 45 minutes, and not while the watch's own landing is
   in flight: every restart takes the squads off their work, so fixes are batched into one restart where they can be,
   and one that must wait waits for a later pass. The watch deploys on its own (operator, 2026-11-28) when a fix of
   the watch's to an obvious defect has landed and isn't running - an eval reproduced its finding, failing before and
   passing after, nothing in it waits on a decision the operator hasn't given (step 4), and it passed review and
   landed with its verify green - or for the revert of step 8. The test decides what may start a deploy, not what
   goes out with it: whatever else reached main through the queue goes too - the watch's own commits, a fix of its
   that didn't meet the test among them, and other streams' changes alike (operator, 2026-11-28: "Yes, all ride
   along"). A commit on main from outside the queue holds the deploy for the operator, save step 8's revert, which
   goes out whatever main holds. Each fix the watch lands, and whether it met the test, is in the watch log, so a
   later pass deploys what an earlier one landed; a fix that didn't meet it starts no deploy of its own, the watch log
   naming it.
8. **Canary.** Read once the run is ten minutes old or more - earlier, the checks that need time (counts falling,
   reviews, orders) can't be judged yet: faults, loops, retries, deaths and each goal's rate against before
   it. Clearly worse, the deploy's commits are reverted (`git revert`) - the one that made it worse where that can be
   told, else each that changes what the garrison runs, never one that changes only docs, backlog or agent files -
   the revert landed the same way and redeployed, and why is written down; a reverted commit's backlog item goes to
   `rework` (backlog/README.md, "Lifecycle"). Every `landed` backlog item whose commit the running build holds is
   read against its In the field rows over its window: at the window's end the verdict and its evidence are appended
   to the item's History; when every row is mechanical and met (backlog/README.md), the watch deletes the item, else
   the operator accepts and the session they tell deletes it; a "Revert when" met is a revert as above, its commit
   keeping the item's record and setting `rework` (backlog/README.md, "Lifecycle").
9. **The watch log, and the goals.** One dated entry a pass, appended to `C:/mc-state/garrison/watch-log.md`: the
   stats, what was found, what was changed, what was deployed, deaths and their causes, and what needs the operator's
   decision (the question itself written in its backlog item, docs/conventions.md "Docs") - with the lines it rests
   on quoted, a test's pass or fail as its output said it, not as remembered. It's
   what the operator reads on coming back, so it says what's true, not what was tried. A goal is `met` in the goals
   file only on its own evidence - the register's row DONE and the thing seen standing in the world - never because
   progress is visible.

## Stopping
All the goals met; or three landings failed in a row (exit 1); or the garrison or the Minecraft server down and a restart not
bringing it back; or six passes running in which no goal's measure moved - the watch is then spending the operator's
time and money on nothing, and says what it tried and what holds each blocker. Stopped, the watch says why in the
watch log and to the operator.

## A run from the schedule
Every 30 minutes a run starts from the schedule (operator, 2026-11-29), in a worktree of its own detached at
`origin/main` - what runs is what landed; a tree with changes or on a branch is refused - and runs one command,
`tools/ops/launch.sh`, which moves to `origin/main` when it's behind, builds the `launcher` module's jar when
`launcher/` or the root `pom.xml` differs from what it was last built from, and runs the pass - after the dispatcher
in shadow, whose said lines reach the watch log as `[Dispatch]` (DEVELOPMENT.md, "The dispatcher, in shadow"). A fetch that fails or
takes over 30 s goes on with the tree it has, and the pass's line says so; a build that fails is the run's answer, with
its first error.
- **What it reads:** the build running (the last line of `C:/mc-state/garrison/runs.log`), `GET /status` - asked again
  45 s later before the garrison is called down - and, through `telemetry.sh`, the PAGE assertions of
  `tools/ops/telemetry/assert/page/` (a death, a fault, the sink stopped) with `assert/live.sql`, the control, and once
  4 hours have passed since the last whole set, the DIGs of `assert/dig/` too (a soldier stuck or churning, a squad
  idle with work open, a task overdue, a soldier disconnected again, a table gone silent). Their contract is `tools/ops/telemetry/assert/README.md`. Each query reads to a minute ago from the end of the last window
  the store answered it for, however long ago, or, never answered, from the `since` it was first asked with, or would
  have been had the store not stopped (its watermark in `C:/mc-state/garrison/watch/pass.json`), so a skipped
  slot, a closed app, the store down or a query refused leaves no stretch unread and reads none twice. A query with no
  watermark yet - the first pass's, or one added later - reads the window its set last read, so its counts are on the
  scale of the windows after it: a DIG from the last whole set, or, none run, 4 hours back but not before the first
  pass's start; a PAGE from the last pass the control answered, else the first pass's start - the last pass the passes
  log shows reading the whole store, within 7 days, else the build's start.
- **Quiet** is proven, never assumed: `/status` answered with a soldier listed, every query answered, the control read
  status rows of the build running, and nothing found. A quiet run prints nothing and ends. A run whose build started
  under 3 minutes ago with no rows, no soldier or no answer from the garrison yet - a deploy in flight - is young: no
  finding, the next run decides. Every pass is one line in `C:/mc-state/garrison/watch/passes.log`, a pass that can't
  be made (no build in runs.log, a `/status` that isn't the garrison's, a state file it can't read) an `error` line; a
  launcher that refuses its tree (changed, on a branch) runs no pass and writes none, and the run answers with its
  refusal.
- **A finding** - an assertion's row, the garrison or the store not answering, the garrison listing no soldier, a query
  refused, or no rows read - is kept by its fingerprint, the assertion or probe, the unit and the cause, in
  `C:/mc-state/garrison/watch/findings.json`, with its count, the build it was first seen in and the rows it was last
  seen with. It is due when it is new, or its count has doubled since a session last dug it: a death, or a fault's first
  failure, is read by one answered pass of its query and paged when first due - held, it waits for the cap, never paged
  twice; a standing one - the garrison down, the sink stopped - again at each doubling. A PAGE no session has dug -
  due (never given, doubled since it was dug, or taken up again after its session went stale), or given to a session
  still open - is kept however long unseen, as a death is read in one pass only and a hold or a stalled session would
  otherwise lose it (operator, 2026-12-01); once dug and not doubled since - its session ended `done`, or it was given
  up when its retry went stale too - it is dropped 4 hours unseen. A DIG absent from two answered passes of its query
  running - counted in answers, not hours, so a set run late, a query refused or the store down drops nothing - is
  dropped. Each is new when it returns. A run whose findings are all dug and not doubled is known: a line, and it
  ends. A quiet, known or held run still closes any session gone stale (below) in the ledger.
- **The one cap and the session lock.** Due findings ask the one cap on sessions, shared with the dispatcher, whose
  ledger is `C:/mc-state/launcher/sessions.jsonl`: one session at a time - an open one is the lock - except that a PAGE
  preempts a DIG's lock (operator, 2026-12-01): a DIG is held while any session is open, a PAGE only while a PAGE
  session is, so at most one DIG session and one PAGE session are open at once, each ending by its own `done` or going
  stale on its own; 29 minutes apart, eight in a rolling 24 hours, two of them kept for a PAGE, which skips the spacing
  but not the count, a preempting PAGE included. Held, the run writes its line and ends, its findings counted and still
  due. Admitted, it writes the session's start, then the findings and `pass.json`, then prints a brief - every due
  finding in one, or, beside an open DIG session, the due PAGEs alone, a DIG due listed as waiting and briefed once no
  session is open; the rows fenced as data (a finding this run didn't see, held or taken up again, with the rows it was
  last seen with), kept as
  `watch/briefs/<token>.md` - and the run is that session: it follows steps 1 to 4 and 9 for those findings alone, as a
  report (the shadow week, backlog/watches.md, Question 4) - it builds, writes, deploys and orders nothing, and what step
  4 would fix and step 9 would write go in its answer and in the watch log, outside any repo; the launcher's worktree
  stays clean. It ends by running the brief's last line, `launch.sh done <token> "<what was found>"`. A session with no
  `done` in 3 hours went stale: the next run closes it and its findings are due once more, the brief saying the first
  died - once, never a third time.
- **The token cap.** A session's spend is its own context at its last turn plus each of its agents' at theirs - the
  measure an agent's completion reports and the agent ledger keeps (backlog/watches.md, Questions 19 to 21) - read by
  the launcher, never reported by the session: from Claude Code's transcripts, the session's
  `<projects>/<project>/<id>.jsonl` - exactly one, holding its brief's `This session is <token>.` in it or under
  `<id>/tool-results/` - and its agents' `<id>/subagents/agent-*.jsonl`, an agent's own agents among them, each read at
  its last assistant entry's usage, the API errors Claude Code writes as entries of their own passed over; `<id>` is
  the Claude Code session the run is, kept in the session's start. Before each agent, the brief has the session run
  `launch.sh spend <token>`: `go` while the spend is under 1,500,000, else `stop`, and anything but `go` - a
  transcript not found or not read, or launch.lock not got, among it - is stop: it starts no agent, writes what it
  found and that line in the watch log, and runs `done`. An agent can't be stopped part-way, so a session may overrun
  by one. Its end, at `done` or a stale close, records the spend (`spent`) beside how it ended, so a session that
  closed at the cap is one whose `spent` is 1,500,000 or more; one that can't be read then is said in the end's line,
  and never holds the close.
- **The one restart.** With the garrison not answering, a brief may restart it once a finding with `deploy.sh` from the
  main checkout, brought to `origin/main` first (`merge --ff-only`); a checkout with changes or that can't come to main
  holds it for the operator, as does a commit on main since the build running with no `Landing-Id` (step 7). It's
  offered only when the build running started 45 minutes or more before, so a garrison that starts and won't stay up is
  restarted at most once in 45 minutes; a brief that says it's too soon offers nothing, and the garrison down still not
  offered its restart is due at the first run its build is old enough, doubled or not. Once offered (`findings.json`
  says when), a later brief for the same finding - its count doubled - says so and restarts nothing; the restart comes
  again only for the finding new after 4 hours unseen, or taken up after its session went stale. A run that restarts
  and finds the garrison still not answering reports it and doesn't try again.

## Pacing
A pass ends by scheduling the next: when a landing's answer or a deploy's canary is due, else in 20 to 30 minutes. A
background job finishing wakes it sooner. The run lasts only while its session and the machine stay up, and isn't
restored when the session is resumed: it's started again.

## Where this comes from
The project's own failures, and Anthropic's guidance for long-running agents (its engineering notes on harnesses for
long-running agents, on building agents and on context engineering, and Claude Code's best practices and scheduled
tasks pages, read 2026-11-23): state kept in files and git and read at the start of each session; a structured goals
list whose status alone changes; a check that the last session's work still stands before new work; one thing an
iteration; ground truth from the environment at each step; done defined up front; a stop condition; and a fresh
context after two failed corrections.
