---
status: in-progress
priority: P1
depends-on: [landing-queue]
stream: claude/compassionate-hugle-3805d5
---

# Watches on a clock that spin off work

## Why
The operator (2026-11-26): the refactor pass should "wake up periodically, and see if/where a refactor should happen"
rather than fire on the commit count; Java Flight Recorder should run periodically to find runtime hotspots; the logs
should be read periodically "and find stuff like soldiers sitting idle, looping, getting hurt or killed in battle, or
being unable to accomplish missions. We want these loops to run and to spin of work"; and "I wonder if we need a
periodic task to re assess our evals, are they duplicate, overlapping." A watch's run is a stream of work like any
other: in a worktree of its own, serial within, landing through the queue ([landing-queue.md](landing-queue.md)).
Today only the garrison watch exists, one session pacing itself pass after pass (docs/watches/garrison.md), and the
profile and refactor passes fire on the commit count.

## Decided (operator, 2026-11-28)
- **A run starts from a desktop-app scheduled task**, one launcher shared with the dispatcher - not an OS launcher
  starting a headless session, whose runs the operator can't open in the app. A launcher run runs the assertions as
  one plain command; **a fresh session is started only for a finding**, never one session pacing itself, whose context
  grows pass after pass. The procedure already keeps its state on disk and reads it at the start of a pass, so a
  session needs nothing from the last but its files. Local, not in the cloud: it reads the garrison on loopback and
  the state directory.
- **Every four hours, and a PAGE at once** (Question 2): the whole set of assertions every four hours; those whose
  finding is a PAGE - a death, a fault, the garrison down - at every launcher run, a new one starting a session at
  once from the PAGE reserve: a PAGE skips the spacing, not the cap (operator, 2026-11-28, as
  backlog/objective-lifecycle.md says).
- **Its sessions are under the one cap** for the watches and the dispatcher: one at a time, 30 minutes apart, eight a
  day, two reserved for a PAGE (backlog/objective-lifecycle.md, "Decided"). A launcher run that finds nothing starts no
  session and isn't one of them, so a quiet day leaves the dispatcher its six.
- **What a run looks for is exceptional circumstances, precomputed as assertions** - soldiers stuck, churning, idle
  with work open, dead, a task not completing in its time - not goals the operator sets. Goals stay an optional input.
  A run never stops the watch; it ends.
- **An assertion is a query over the force's telemetry that returns rows only when it fails**: a file under
  `tools/ops/telemetry/assert/`, its rule and reason in its head comment, run as one plain command. No rows from any is
  a quiet run: a line in the watch log and the run ends, having read no hours (operator: "Yes, that's fine").
- **A finding is fingerprinted by assertion, unit and cause**; a session digs a fingerprint not seen before, or one
  whose count has doubled since it was last dug. The watch's running records - findings, verdicts, heartbeat, briefs,
  digest - are in `C:/mc-state/garrison/watch/`, with what runs, not the store's: the store is the force's record.
- **What is decided lives in git** (docs/conventions.md, "Docs"): a question a session raises is written in its backlog
  item, and an item made for one with none - never a decision register under `C:/mc-state`. Wherever the design below
  says the decision register or `decisions.md`, read that.
- **One session at a time**: a lock in the watch's state, stale after a set age, so a session that died blocks the
  next for no longer than that.
- **The canary goes**: a deploy that makes things worse shows as new findings in the next launcher run's assertions. A
  finding first seen after a deploy names that deploy as a suspect.
- **A session may build and deploy on its own** by the rules now in docs/watches/garrison.md (steps 4 and 7): a change
  that touches shared state is designed first, as any is; a session stops only where the design or the rule needs the
  operator's word. Anything landed through the queue goes out with its deploy (Question 1).
- **No watch posts to /chat**: orders are the operator's, the chat probe attended only; **a squad with no task and no
  mission open is a DIG at the platoon leader**; and **a week's shadow** - sessions that file findings and build
  nothing - before the first that builds (Question 4).
- **A session has a token cap** beside the one cap, which counts sessions: 1.5M agents' tokens plus the session's own
  (Question 3). An agent can't be stopped part-way, so a session may overrun by one agent's cost. One that would pass
  it stops, writes the finding and what was spent in the watch log for the operator, and lands nothing half done.
- **The name** is "watch" for the duty, docs/watches/ its home; the mechanism (the schedule, a session) only in
  CLAUDE.md and DEVELOPMENT.md (Question 5).

## Done when
1. The garrison watch runs from the scheduled-task launcher, a fresh session only for a finding, and the session's own
   pacing (docs/watches/garrison.md, "Pacing") is gone. No hours are read with a model unless an assertion fires (the
   operator, 2026-11-26: "Yes, detectors first").
2. A session's spend can be told apart: what each agent cost is kept by session, with the session's own tokens in it,
   so the cap is summed over that session alone. The agent ledger today has neither a run's column nor the session's
   tokens until it ends.
3. Each assertion has a fixture test - rows it must flag and rows it must pass - run in the quick tier with no store
   (`clickhouse-local`), its tables built from the store's own schema files, so a change of the schema that breaks an
   assertion fails that change's verify.
4. A run calls itself quiet only once it has shown the assertions read live data: rows in the window from the build
   running. A garrison down, a sink failing or a store empty returns no rows from any assertion too.
5. A suspect deploy that is clearly worse is reverted as docs/watches/garrison.md's step 8 does now; a fingerprint
   whose fix has landed and waits for a deploy isn't dug again; the lock goes stale after the longest a session takes
   and before the next four-hour run is due.
6. Assertions cover a soldier stuck, churning, idle with work open, dead, and a task not completing in its time.
7. The canary (docs/watches/garrison.md, step 8; CLAUDE.md; docs/development-lifecycle.md; the garrison-checker brief)
   is retired in the same change that puts the assertions on the schedule, never before. Step 8's reading of landed
   items against their In the field rows stays (backlog/objective-lifecycle.md, "Acceptance in the field"), done by the
   assertions where a row is mechanical and by a session where it is a judgement: a window ending with a judgement row
   is a finding, which starts one under the cap.
8. The eval watch's design is asked of `designer` once the garrison watch's assertions run, reusing its findings and
   fingerprints: duplicate rows, overlapping tests, knownFailure rows that now pass, tests nothing else needs, the
   slowest (Question 6).
9. Refactor, profile, backlog and eval watches each run on a clock, decide from their own measures whether a pass is
   due, and file or land at most one thing a run.
10. The commit-count triggers in docs/conventions.md are retired in the same change that puts the refactor and profile
    watches on their clocks, never before.
11. Each watch's procedure is a file under docs/watches/, what they share is its README, and docs/ names no tool in an
    instruction.
12. The garrison watch's own orders through `POST /chat` (docs/watches/garrison.md, "What a run is given") and the
    garrison-checker brief's unattended chat probe are retired in the same change that schedules the watch
    (Question 4).

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| A launcher run each scheduled slot | `C:/mc-state/garrison/watch/passes.log` | a line a run: quiet with live rows read, young, or a page naming what it found | a day | none: the watch is how the field is read |
| A death or fault met | `telemetry.sh deaths`, `faults` against the watch's findings | each one a finding at the next launcher run | a week | a death or fault the store holds and no finding names |
| No session for nothing | the scheduled task's runs | a session only for a new or doubled fingerprint, under the one cap | a week | a session started on a quiet run |

## Proven
2. proven in the launcher's rows: a session's spend - its own context at its last turn and each agent's, read from
   Claude Code's transcripts - kept in its `Ended`, and `launch.sh spend` saying `go` under 1.5M and `stop` at it
   (`SpendTest`, `TranscriptsTest`, `MainTest`, `WatchPassTest`); live once a launcher session's brief runs it.
3. proven for the PAGE set (`death`, `fault`, `sink-stopped`), the DIG set (`stuck`, `churning`,
   `idle-with-work-open`, `task-overdue`, `disconnect-repeat`, `table-silent`) and the control `live`:
   `AssertionFixturesTest`, in clickhouse-local from the app's schema files, a case each assertion flags and one it
   passes, none reading the clock, each flagged row the six columns. Each rule's boundary is a row: 599/600 s, a
   spell reaching 600 s while without work counted at its next span and once; `returns_lately` 7/8/9/16; one order
   stalled twice one; `done` at the deadline and a millisecond past it, a deadline at `since` or `at` counted in the
   window holding the run's first status row at or after it, never in two; 1,199/1,200 s, a span counted whole in the
   window it ends, one ending exactly at `since` not counted and at `at` counted; a disconnect exactly at `since` or
   `at`; status 29/30 min, from `since` + 1 ms.
4. proven for the PAGE set: `launcher`'s `WatchPassTest` - quiet only with `/status` answering a soldier on, every
   query answered, the control's rows read and nothing found; the store down, the garrison down or listing no soldier,
   a query refused, a row not the six columns and no rows read of a run past 3 minutes each a PAGE; a young run no
   finding.
5. proven in part: a session's lock goes stale at 3 hours, under the four-hour slot, and its findings are taken up once
   more, never a third time (`SessionCapTest`, `FindingsTest`, `WatchTest`, `WatchPassTest`). Left: `STALE` from the
   longest session the ledger shows, a fix that waits for a deploy not dug again, and the suspect deploy's revert (L4).
6. proven in the store's rows: `death` (PAGE) and the DIG set's `stuck`, `churning`, `idle-with-work-open` (a squad's
   soldiers without work; a squad on no task while the platoon has work open waits on missions in the store) and
   `task-overdue`, their rows in `AssertionFixturesTest`; on the schedule from the next whole set after they land.

## Notes

### The scheduled watch that pages, and the landings after it - the design (2026-11-29)

By `designer` (Opus), from the operator's words of 2026-11-29: the garrison is unwatched, no `/loop` running, so a
minimal scheduled watch that pages lands first, the rest after. The operator's answers are Questions 7 to 14. Ran:
V001-V008 unedited in `docker run --rm -i clickhouse/clickhouse-server:26.8.36.3 clickhouse local --multiquery`
(accepted whole, 3.5 to 4.3 s); the assertions below against fixtures there and read-only against the live store.

#### Readings
- **The run digs its own brief; it starts no other session.** A scheduled run is already a session and nothing in one
  starts another; "a fresh session only for a finding" holds because the run has loaded only the fixed prompt and one
  command's output. A quiet run prints nothing and ends; one that prints a brief is that finding's session, under the
  cap from then. It hands tracing to `field-tracer` and `garrison-checker` (CLAUDE.md, Delegating).
- Done when 7 and 12 wait for landing 5: until then a launcher session's brief forbids `POST /chat` and any order.
- A hand-started `/loop` is outside the cap and the lock until Pacing is retired.
- **Garrison down** includes a garrison that answers with no soldier listed.
- **TTL eats old fixtures**: a row dated in the past is dropped by the tables' TTL within seconds in clickhouse-local,
  so every fixture is dated `2099-01-01` and its rows relative to that.
- `telemetry.sh` sends a GET, which ClickHouse serves read-only: nothing run through it writes.

#### C1: the PAGE assertions, their fixtures, the launcher, a report-only pass - built
What it is now lives with it: the pass in docs/watches/garrison.md ("A run from the schedule"), the assertions' contract
in `tools/ops/telemetry/assert/README.md`, the task's prompt in `.claude/launcher.md`, the worktree, the passes log and
the parameters in DEVELOPMENT.md.

#### C2: module `launcher` - fingerprints, the one cap, the session lock, the dig brief - built
What it is now lives with it: the module in docs/architecture.md, the pass, the cap, the lock and the brief in
docs/watches/garrison.md ("A run from the schedule"), its state files, `launch.sh done` and the parameters in
DEVELOPMENT.md, each decision's rows in the module's tests (`SessionCapTest`, `FindingsTest`, `WatchTest`,
`BriefsTest`; the pass over a state directory of its own, `WatchPassTest`; `launch.sh`, `LaunchShTest`). It registers a
module in the root `pom.xml`, as the local branch `objectives-commit1` does, so the second to land rebases. Where the
build settled what the design left open: findings.json is a list of findings, each carrying its fingerprint and the
rows it was last seen with (twelve at most, so a held or retried brief shows them); `Ended` carries the session's line
(`said`); `pass.json` keeps a watermark a query, moved by that query's answer alone, seeded at the first pass from the
passes log's last whole C1 pass within 7 days; the restart is offered once a finding (`restartOfferedAt`), a too-soon
brief offering nothing and the garrison down not yet offered due once its build is 45 minutes old, and again after a
stale session; `launch.sh done` neither refuses the tree nor fetches, so a session ends whatever it left; the build is
`clean package`, so a class deleted from `launcher/` leaves the jar with it; the shadow line has a session write no
repo, not even a backlog item - its question and findings go in its answer and the watch log, outside any repo.

#### The landings after
| # | Landing | Waits on |
|---|---|---|
| L4 | Done when 5: `Finding.fixedBy` (`launch.sh fixed <key> <sha>`), not due while the running commit lacks it; a finding first seen after a deploy and clearly worse gives step 8's revert; `STALE` from the longest session the ledger shows, under 3 h 30 min | L3, the shadow week |
| L5 | Done when 1, 7, 12: Pacing, Stopping's pass counts and the orders through `POST /chat` leave docs/watches/garrison.md; `.claude/loop.md` and its row go; the canary goes from step 8, CLAUDE.md, docs/development-lifecycle.md and the garrison-checker brief with its unattended chat probe; step 8's reading of landed items stays; the watch log moves under `watch/`; the shadow line leaves the brief | L2, L4, the operator's word on the shadow week |
| later | Done when 8 to 11 | L5 |

The dispatcher joins by `launch.sh` asking `objectives`' command for its candidate and passing it to
`SessionCap.admit`: objective-lifecycle's commit 7 becomes "the dispatcher as a source of the launcher".
Question 23 changes the cap both share: a PAGE is admitted beside an open DIG session, so at most one DIG and one PAGE
are open; backlog/objective-lifecycle.md's "Decided" (stream claude/recursing-solomon-408615) still says one at a time,
for that stream to take up - the rule's home is docs/watches/garrison.md's one-cap bullet once L3 lands.

#### L3: a session's spend, and a PAGE past a DIG's lock - built
By `designer` (Opus); the operator's answers are Questions 19 to 21 and 23. What it is now lives with it: the token cap
and the one cap in docs/watches/garrison.md ("A run from the schedule"), `launch.sh spend` and its exits in
DEVELOPMENT.md, the reader in docs/architecture.md; each decision's rows in `SpendTest`, `TranscriptsTest`,
`SessionCapTest`, `WatchTest`, `WatchPassTest`, `BriefsTest`, `MainTest` and `LaunchShTest`. Where the build settled
what the design left open: a session's spend is its transcript's last assistant entry, an API error's synthetic entry
skipped; `capped` is not kept but read from `spent` against the cap, so `how` stays `done` or `stale`; a PAGE briefed
beside an open DIG session carries the PAGEs alone, a due DIG listed as waiting and briefed once no session is open.

Left, none blocking:
- A scheduled session's own `CLAUDE_CODE_SESSION_ID` is unverified until a launcher session's `Started` shows it; an
  empty one makes `spend` stop, the safe way.
- Right after a landing that touches `launcher/`, the pass's `clean package` and a session's `spend` or `done` can meet
  on the jar: the session's call stops it, or the pass fails its build and the next pass, 30 minutes on, retries.
- For L4, from the PAGE expiry's review: a finding given up at its second stale session leaves `findings.json` in that
  pass with nothing saying so (AGENTS.md: give it up and say so) - its cause is only in the stale session's `Started`
  keys, and `assertion|unit` doesn't tell two faults or two of a squad's deaths apart; a PAGE dug at n and seen again
  short of 2n isn't due, so it can still expire undug; a session stopped at the token cap ends `done`, so what it was
  given counts as dug; a `findings.json` write that fails after the ledger's append fails the pass loud, and the next
  pass can drop that pass's PAGE.

#### L2: the DIG set - built
By `designer` (Opus) on a555d05e; the operator's answers are Questions 15 to 18. What it is now lives with it: the six
assertions under `tools/ops/telemetry/assert/dig/`, each rule, threshold and its source in the head comment, their rows
in `AssertionFixturesTest`; a query's first read, the pin and a DIG's expiry in docs/watches/garrison.md ("A run from
the schedule") and `tools/ops/telemetry/assert/README.md`, their rows in `WatchTest`, `FindingsTest` and
`WatchPassTest`. Backtested read-only over 2026-11-29T15:48Z to 11-30T15:48Z in 4 h windows: `churning` flags all four
squads every live window (1,100 to 1,300 loops, `fighting <-> no task` most), `idle-with-work-open` Bravo, Charlie and
Delta every window (1,000 to 2,800 soldier-s an hour), `stuck` and `task-overdue` 3 to 6 fingerprints a window,
`disconnect-repeat` and `table-silent` none; so the first whole set briefs about twenty standing findings, each due
again only when it doubles.

Where the build settled what the design left open:
- A query with no watermark that isn't answered - refused, unanswered, or not asked once the store stopped - is pinned
  at the `since` it was, or would have been, asked with, so its set's window moving on loses no row; no fresh start is
  after `at`.
- A DIG is dropped when its query is answered without it and was already answered once since it was last seen - counted
  in answers, not hours, so a set run late, a query refused or the store down drops nothing; a refusal finding by its
  query's answers likewise.
- `stuck` counts a spell at its first span of the kinds at or past 600 s, so a spell without work past 600 s and then
  under orders counts there; `idle-with-work-open` counts a span whole in the window it ends in; `task-overdue` counts
  stalled orders, not stalls, and an open tasking in the window holding its run's first status at or after its 30 min.

Left, none blocking:
- A run that writes no status for a whole window after a tasking's deadline loses that tasking from `task-overdue`; a run
  silent that long is `sink-stopped`'s PAGE.
- A DIG whose `dig/` file is deleted or renamed is never answered again, so its findings stay open in every brief.
- A detached soldier's idle time is charged to the squad on its row, as `idle.sql` does; the dawn tally charges the
  detachment.
- Still spells are written twice by a clock race in `SoldierRunner` until the telemetry stream's fix is deployed, so
  `stuck`'s n runs high till then.

**Asked of the telemetry stream**, none blocking L2: one home for a spell's definition - the queries read
`now64() - hours`, so the assertions restate stuck.sql's kinds, idle.sql's `without work` and never-done's ends; a
`since`/`at` form, or parameterised views both select from, would end that; `loops` in the activity row's detail, so
`churning` stops restating 8; a tasking's `done` with `age_ms` 0 while `taken_off` runs to minutes, and no task-level
`done` at all - seen in the store, not traced.

### With the telemetry stream
The store is the telemetry stream's (docs/architecture.md, "Telemetry"): its tables, schema, sink, `telemetry.sh` and
the operator's views. Which assertions exist, their thresholds and their rules are this
item's. The fixture tests are the seam between them; a schema change on that side is a new numbered file, never an
edit.

What each assertion reads, and when it can be written:

| Assertion | Reads | When |
|---|---|---|
| Stuck: on a task, its position unchanged a while | `activity`: x, y, z, `held_ms` | Now |
| Churning: activities left and returned to | `activity.returned` | Now |
| Idle with work open | `activity`, and the missions open | Gap: missions are the registers', not the store's (backlog/authority-and-missions.md); written with the gap stated until a mission's work is known beside the store |
| A task not completing in its time | `order_event`: a tasking `stalled`, or given with no `done` past an age | Now |
| Dead, alerts, contacts, faults, disconnects | `incident`: `kind`, `what`, `cause`, `detail.phase` for a fault; `activity.ended_by = 'death'` | Now |
| A soldier's kit, health and order over time | `status`, a row every 5 s | Now |

What the rows hold: `activity.kind` is `task`, `hands` or `still`, `task` and `still` written (`hands` later, by the
telemetry stream's word, 2026-11-28); `ended_by` is `change`, `segment` or, with `incident`, `death`;
`held_ms` may be negative after the wall clock steps back, so an assertion over it guards that and its fixture has the
row; a spell is the rows grouped by unit and `started`. `order_event`'s taskings carry `order_id` (S-n) and
`parent_id`.

### What the 2026-11-28 decisions take from the design below
Its section 11, decision by decision:
- 1, the seam, and 2, a Java `watch` module over log lines: replaced by assertions in SQL over the telemetry store,
  their fixture tests the contract test. As each kind of line leaves the log, its row in section 1 reads from the
  store (`[Alert]`, `[Casualty]`, the death and disconnect lines and `[Fault]`'s alarms are `force.incident`).
- 3, how a session starts: decided otherwise - a desktop-app scheduled task, none of its (a) to (c).
- 4, the caps: the session cap taken; its pass every ten minutes replaced by every four hours and a PAGE at once.
- 5, deploys: replaced by docs/watches/garrison.md's step 7.
- 7, the decision register: overtaken - backlog items, as Decided says.
- 8, what a triggered session may build: replaced by docs/watches/garrison.md's step 4.
- 6 and 9, and the shadow period of section 10's step 7: taken, (a) each and a week (Question 4).
Its silent-detector check (section 8) is Done when 4.

### What any watch design must hold
- **Deploy from the checkout whose state the garrison keeps.** `deploy.sh` and `start-garrison.sh` start the garrison
  from their own repository's toplevel, and `minecraft.state-dir` (`garrison-state`) is relative to it: a deploy from a
  per-run worktree starts on empty state in a directory the run then removes.
- **Stuck triage reads `../garrison-state/worlds`** (`StuckTriageIT`) and is skipped where it isn't: a watch in a fresh
  worktree needs that path given to it.
- **A "due" measure is since the watch's last pass**, kept in its own state: `hotspots.sh` windows on commits (8, 64),
  so two runs with no commit between read the same list and "returned to twice running" fires on no new evidence.
- **Nothing a dead run leaves blocks the next for long**: a lock held, a finding marked taken.
- **A priority is the operator's** (backlog/README.md): a triage watch proposes demotions, it doesn't make them.
- **One home each** for a finding's expiry, the profile's due rule, the lock and stop files, each cadence.

### The garrison watch as detectors on a clock, a model only on a trigger - the design (2026-11-26)

By `designer` (fable), from the operator's words: "look at the logs periodically and find stuff like soldiers sitting
idle, looping, getting hurt or killed in battle, or being unable to accomplish missions. We want these loops to run and
to spin of work" and, asked whether the watch should be scripted detectors with a model only on a trigger, "Yes,
detectors first". Status: awaiting the operator's decisions (section 11).

Read, not run: no test, Maven or script; one GET /status, one GET /clock, greps of the 20Z hour of 2026-11-26 (30,343
lines). Sizes are estimates. Unsure: [Contact] shapes beyond bot/ContactLog.java:53,71,81; WILCO's emitter; whether
`command` may depend on log4j-api; how a headless session is launched here and what the classifier allows; [Overrun]
has no emitter in main code; a disconnect is the untagged "{} disconnected unexpectedly ({}) - reconnecting"
(SoldierRunner:7548), none on 11-26.

#### 1. What the code and the log already say
Sensing is already in the app, mostly pure:

| Signal | Where | Threshold |
|---|---|---|
| `[Alert] stationary` | app/IdleWatch.java:95-107, called SoldierRunner:7137 | 60 s inside 2 blocks |
| `[Alert] without work` | second IdleWatch at SoldierRunner:7161; IdleWatch.withoutWork:47 | same |
| `[Alert] crowded` | app/CrowdWatch | 10 s |
| `still` spans (`telemetry.sh idle`) | app/StoodStill, a row in `force.activity` | a spell a row: under orders, without work, at work, in contact |
| `[Outcome] loop` | app/ErrandLedger.java:163-167 (LOOP_TRIPS = 4), SoldierRunner:7081 | 4 unpaid trips running |
| `hands` spans (`telemetry.sh errands`, `unpaid`) | app/ErrandLedger, a row in `force.activity` | a spell a row: blocks walked, items moved and used up |
| `[Retry]` | bot/supply/Setbacks.java:66-71 (SAID_FROM = 4) | 4, then each doubling |
| `[Loop]` | app/LoopReports.java:31-35, 40-53; bot/ActivityTrack:23-25 | 8 returns in 5 min; one cell 3 times in 10 min |
| `[Outcome] ... no progress` | app/FarmMissions.java:832-842 (STALL_MILLIS) | 20 min |
| `[Alarm]` | command/ShareWatch.java:79,110,149 | 180 s |
| `[Verify]` | command/TaskRegister.java:132,140 | 120 s |
| `[Fault]` | app/Faults.java:74-90; signature() is a stable fingerprint | first, then a minute |
| deaths | SoldierRunner:6012, [Casualty] at 6096 | each |

Nothing aggregated then (the log lines `[Idle]`, `[Errand]`, `[Productivity]` and `[Ledger]` are rows now, above), which
is why a model was needed every pass. The 20Z hour: 282 [Alert] (117 "without work"); the chain of command took
3,024 s in ten minutes on the chain of command, 1,749 Bravo's; 270 [Loop], 196 from Alpha's four on one cause
(fighting <-> task, phantoms overhead); 277 [Guardrail], each repeated ~46 times; Charlie's three repeated one CANTCO
~28 times each. One cause is tens to hundreds of lines: the missing piece is group, dedupe, remember.

Constraints: SoldierRunner.java is at its cap (7,554 lines, ArchitectureTest:88) - no step adds a line to it.
backlog/one-home.md A2 names "reasons compared as text" a fault (home: a kind as a type; the words stay for the log) - a
watch that regexes prose adds an instance unless the seam is pinned. watch-goals.json's "about" points at docs/loop.md.

#### 2. Where detectors live
Both, split by what each side knows. Rule for the docs: what only the tick knows is sensed in the app and said as a
line; a judgement over minutes, over a run or across deploys is the watch's.

| Option | For | Against |
|---|---|---|
| All in the app (pure Java, GET /findings) | Richest context; tested in the suite | Can't notice its own JVM down or silent; state dies at each deploy; every threshold change a restart; pushes on SoldierRunner's cap |
| Shell or awk over the log | Cheapest to start | Outside mvn verify: no gate, rows or replay; a reworded line breaks it silently; A2 again |
| App senses; a new pure-Java `watch` module judges (recommended) | Gated by verify and review; replayable; survives deploys; redeployed without a garrison restart; sees a dead garrison | A seam, which needs a control |

The seam (decision 1):
- 2a, prose plus a contract test: `watch.LogLine` parses today's lines; a test in `app` feeds the strings the pure
  emitters return (IdleWatch.update, StoodStill, ErrandLedger.tick, ShareWatch, TaskRegister, MissAnswer,
  Faults.signature) through the parser and fails the build when wording drifts. Lines formatted inline (death,
  disconnect, [Casualty], Setbacks, LoopReports, ContactLog) are pinned only by replay.
- 2b, typed signals: each watched line a `Signal` record implementing log4j's `Message`; getFormattedMessage() is
  today's prose byte for byte; a second RollingFile appender writes the fields as JSON lines. An emit site stays one
  line (`LOG.warn(Signal.retry(...))`), no injected sink, no new global. A2's stated home.
- Recommended: 2a now, migrating tag by tag to 2b behind a ratchet - the count of prose-parsed tags in `watch` only
  falls, enforced in ArchitectureTest.

Module rules: `watch` depends on no project module; no main code depends on `watch`; `app` depends on it in test scope.
Where a guard needs context a line lacks, the fix is a field on the app's line, never reconstruction in the watch.
Known gaps: [Retry] doesn't name its soldier; a disconnect has no tag; a pause restored from the register says nothing.

#### 3. The unit and its state (all in `watch`, pure)
```
record Event(Instant at, int pid, String thread, Level level, String tag, String text, Map<String,String> fields)
record Snapshot(Instant at, List<SquadNow> squads, Clock clock)        // GET /status + /clock; empty = no answer
record Window(Run run, Instant from, Instant to, List<Event> events, Optional<Snapshot> now, Optional<Snapshot> before)
record Finding(String detector, String fingerprint, Severity severity, String subject,
               String summary, List<String> evidence /* <= 12 lines verbatim */, Map<String,Long> measure)
enum Severity { PAGE, DIG, NOTE }
interface Detector<S> { Result<S> detect(Window w, S prior); }          // Result = (findings, next S)
```
- Fingerprint: detector, cause-shaped subject and cause kind; never a run name, a time or a count; where one cause hits
  many soldiers, never a soldier's name.
- Windows: a pass every 10 minutes over a sliding 30 minutes; some detectors keep longer counts in S.
- No singleton: `Run` (name, commit, PID, started) is an argument everywhere; the log filtered to its PID.

#### 4. The detectors
One class, one table test, one or more replay expectations each.

| # | Detector | Inputs | Rule | Fingerprint | Guard |
|---|---|---|---|---|---|
| 1 | idle.squad | `still` without work (`idle`), [Alert] without work, [Alarm] holds without a share, snapshot | chain-of-command seconds >= 600 in each of 3 tallies running, by day | idle.squad\|squad\|task | Dark by /clock; StoodStill drops resting |
| 2 | idle.soldier | `still` under orders (`idle`, `stuck`), [Alert] stationary without "moving again", snapshot seconds | under orders idle 300 of 600 s in 3 tallies running, or stationary >= 10 min | idle.soldier\|squad\|report kind\|order kind | In contact -> 5; a job holding a soldier in place isn't idle |
| 3 | loop.cell | [Loop] breaks/puts (x,y,z) | one cell >= 6 in 10 min, or both breaks and puts, any soldiers | loop.cell\|x,y,z | None: the force undoing its own work |
| 4 | loop.activity, loop.errand | [Loop] A <-> B, [Outcome] loop | a pair in 3 of 6 ten-minute buckets; any errand loop | loop.activity\|squad\|{A,B}; loop.errand\|routine\|farthest to 8 | A pair with "fighting" is 5's contact.churn |
| 5 | casualty, hurt, contact.churn | "is dead - respawning", [Casualty], [Contact] hurt/nothing in contact/out of contact, health | any death; hurt-with-nothing-in-contact >= 5 from one hostile position (4 blocks); a squad >= 20 out-of-contact in 30 min; health <= 8 in two snapshots | casualty\|killer\|place to 16; hurt\|hostile\|place; contact.churn\|squad\|hostile | Deaths within 16 blocks and 5 min are one finding; a fight won, health back, is nothing |
| 6 | mission.stall, .flap, .unstaffed | [Outcome] no progress SHORT, other SHORT, [Mission], [Feedback] kept STALLED, [Guardrail] no squad to put on, goals | any stall line; measure alternating two values >= 10 in 30 min; STALLED kept >= 3 in 30 min; unstaffed 60 min while those ahead stall or their squads idle | mission.stall\|mission\|waits on; .flap\|mission; .unstaffed\|mission | Unstaffed with those ahead moving is by design: NOTE |
| 7 | retry, cantco, verify | [Retry], [Request] CANTCO reason, [Verify] hasn't fallen | >= 16 tries one target, or >= 8 in one chunk from 2 soldiers; same CANTCO >= 10 in 30 min; same task unverified >= 5 | retry\|chunk\|why; cantco\|squad\|reason digits stripped | [Verify] again clears; CANTCO answered by a changed order is nothing |
| 8 | order.unworked, .overridden, .undecided, .slow | [PL -> squad] OPORD/FRAGO, [Register] on, [Guardrail] put on X not Y, "no decision", [Request] answered in N s | order by day with no [Register] on from its squad in 15 min; a guardrail on one squad in >= 80% of cycles for 60 min; any "no decision"; an answer > 30 s | order.kind\|squad\|mission | Guardrail with X = Y is a NOTE filed once (log noise); dark |
| 9 | transit | `hands` spans (`errands`, `unpaid`) | a routine with >= 5 spells and > 30 blocks an item in 3 summaries running, or half or more unpaid | transit\|routine\|place | Routines whose yield isn't items excluded by a table (unsure which; CLEARER 8 blocks/0.1 items is fine) |
| 10 | fault, error | [Fault] except "runs again"; ERROR lines | any | fault\|what\|Faults.signature; error\|logger\|message digits stripped | None |
| 11 | garrison.down, soldier.missing, disconnect, build.stale | /clock, garrison.pid, newest line's age, roster, disconnect line, runs.log vs origin/main | no answer and no line 3 min; roster short 2 passes; >= 2 disconnects one soldier one run | garrison.down; disconnect\|server's reason | A deploy within 3 min |
| 12 | drift.recurring, unknown.block | [Mission] reviewed - gone, [Alert] unknown block | same site reopened >= 3 in 6 h; any unknown block | drift\|site\|what; unknown.block\|block | None |

Severity: PAGE - casualty, fault, garrison.down, order.undecided; NOTE - as marked; DIG - all else.

Rows for idle.squad (the pattern for all):

| Case | Answer |
|---|---|
| Bravo 1,749 s, Dana and Eli "holds without a share of the TREE_FARM", by day | DIG, both lines as evidence |
| Same with clock.dark | Nothing |
| A squad with task None and no mission open | DIG at the platoon leader, idle.squad\|squad\|none |
| A squad idle while "no squad to put on '<mission>'" in the same window | DIG, joined with mission.unstaffed into one finding |
| 600 s in one tally only | Nothing |
| Two of four idle, the plan gave them no rectangle ("done, waiting for the level") | NOTE |
| Same fingerprint already open | No new finding; count and last-seen updated |

Every detector runs per subject; two missions stalled are two findings. The chat probe is kept out (it's a POST).

#### 5. The trigger
`Trigger.decide(findings, register, decisions, budget, queueDepth, now) -> Optional<Brief>`, pure, with rows.
Fires: a fingerprint new at DIG or above; an open one doubled since last briefed; an answered decision with findings
waiting on it. Never: `known` (names its backlog item), `waiting-operator` (names its decision), `taken`, a NOTE,
anything while a session runs, anything to build while three changes are in flight (it may still file and trace).
Caps: one session at a time, 30 min apart; eight a day, two reserved for PAGE (PAGE skips the spacing, not the cap); a
spent budget is the digest's first line; six sessions running that close nothing writes watch-garrison.stopped.

The brief, facts not theory: the detector's rule and thresholds; the finding's lines verbatim (40 at most); the run
(name, commit, PID, minutes in); the subject's snapshot rows; other open findings on the same squad or place; the known
fingerprints and what each names; the newest stuck-case files for that soldier; what the session may do.

The session may, in order: write the cause into the finding; trace with field-tracer; where a written rule or an
existing row gives the answer and the code contradicts it, pin the row, build in a worktree, review, queue with
commit.sh; where there's no rule, get rule-designer's proposal and enter it in the decision register. Never: deploy,
POST /chat, change a goal's wording, change the threshold of or mark `known` the detector that woke it.

Start (decision 3): (a) an OS-scheduled launcher starts a headless session only when a brief exists; (b) a scheduled
model task every 30 min that ends with no brief (48 context loads a day); (c) briefs queue for the operator's session.
Recommended (a) if permitted, else (c).

#### 6. State between runs
All under C:/mc-state/garrison/watch/, written atomically.

| File | Only writer | Holds |
|---|---|---|
| state.json | the pass | each detector's S, last pass, the run seen |
| findings/<fingerprint>.json | the pass (counts, evidence); a session (cause, status) | open/taken/known/waiting-operator/closed; first/last seen; count; briefed-at |
| heartbeat.json | the pass | per detector: events examined and findings, this pass and 24 back |
| briefs/ | the pass writes, the launcher consumes | one brief each |
| verdicts.log | sessions and the operator | a line per closed finding: held, false positive, by design, duplicate |
| digest.md | the pass, whole | garrison up/down and run; decisions waiting with age; open findings by severity; sessions today; silent detectors |
| C:/mc-state/garrison/decisions.md | watches append; only the operator writes `answer:` | the decision register |

The decision register: numbered entries - question, options, recommendation, the lines it rests on, who and when, what
it blocks, an empty `answer:`. Every watch reads it first. An answer releases its findings and fires one session, which
writes the rule into its home ("operator, date") and deletes the entry. It is the home of an open question; a backlog
item points at its number. Age shows in the digest and wakes no model. Seed: the stair rule (hold, work above, or as the
keep's mine); (0,-1) given again or a fresh design; shields at any level; the once-a-tick nearbyHostiles scan held since
prof-1184. README's findings/<date>-<slug>.md becomes this findings/ directory, keyed by fingerprint.

#### 7. Deploys and orders
No watch sends an order: the platoon leader orders by its rules; an order the goals want is a register entry with its
words, which the operator sends.
Deploys: A attended only; B `deploy-window.sh` on the clock with no model - origin/main ahead of the running commit, 45
min since the last run, integrator free, no PAGE open; keeps the previous jar; at 10 min `Canary.verdict(before,
after)` (pure, same detectors over both windows; worse = a new fault or error signature, a death the before lacked, a
short roster, a goal measure stopped) restarts the previous jar and files a PAGE; a git revert stays a session's or the
operator's; C = B with a per-deploy go. Recommended A now with the canary verdict in shadow at every attended deploy;
B behind a standing-approval file once it agreed on ten deploys.

#### 8. Controls
- Rows: every detector, Trigger.decide and Canary.verdict.
- Replay: recorded hours, trimmed to watched tags, gzipped, each with expected.json of fingerprints that must and must
  not fire; ReplayTest in quick.sh. First hours (2026-11-26): 01Z three of Alpha killed by a pillager; 02-03Z flooded
  stair CANTCO and (-1,-1) "16 columns" flapping 5/0; 15Z the (-1,0) flap, 362 times; 20Z Bravo without work,
  Charlie's CANTCO, Alpha's contact churn.
- A miss is a row first: a replay hour with today's answer (missed) before the detector changes.
- Silent detector: watch.silent over heartbeat.json - an input tag seen in each of its last 24 passes and absent for 6,
  garrison up, by day, is a DIG. The contract test catches the same at build time.
- Broken install: a daily --self-test replays one bundled hour against the installed jar.
- A dead pass: noticed only by the digest's timestamp and each session's heartbeat-age check.
- Thresholds: constants beside their rows; a change carries the row, the replay expectation and a --backtest <days>
  output; lands through the queue; installed with deploy-watch.sh, no garrison restart.
- Precision: a detector with 3 false positives in its last 10 verdicts is itself a finding.

#### 9. Docs text to approve
garrison.md opening: "The garrison watch is detectors on a clock and a model on a trigger. Every ten minutes a pass with
no model reads the run's log and the status, and files what it finds by cause. A session is started only for a cause
not seen before or one grown worse, is given that finding's lines, and may trace it and build a fix to a rule already
written. It never deploys and never orders. What waits on the operator is in the decision register and wakes nobody."
README table row: "Garrison | detectors 10 min; a session on a trigger, eight a day at most | a fix to a rule already
written". README: strike "Only the garrison watch deploys or orders ... Orders go through the operator's chat", replaced
by section 7. architecture.md: the placement rule of section 2 and the `watch` module.

#### 10. Commit sequence
| # | Commit | Size | Risk | Tests |
|---|---|---|---|---|
| 1 | Docs of section 9; decisions.md seeded (state); watch-goals.json "about" | Small | None | None |
| 2 | Module `watch`: Event, LogLine, Run; ArchitectureTest rules; contract test in app | ~400 | Multi-line lines; PID filter; verify grows | Parser rows; contract |
| 3 | Finding, fingerprints, the findings register, Trigger.decide, budget | ~350 | Fingerprint too fine or too coarse | Rows both ways |
| 4 | Detectors 1-6 with the 01Z and 20Z hours | ~600 + resources | Thresholds guesses until replayed | Tables; ReplayTest |
| 5 | Detectors 7-12 with the 02-03Z and 15Z hours | ~500 | transit exclusions; WILCO shape | Same |
| 6 | Shell: watch.Main, watch-pass.sh, deploy-watch.sh, digest, heartbeat, watch.silent, self-test | ~350 | Reading a file being written; hour roll; Windows locks | A pass over a temp dir |
| 7 | Shadow: the pass on the OS clock, briefs written, no session; operator reads the digest some days; thresholds by backtest | None | None | None |
| 8 | Launcher and the session's procedure; caps live | ~150 + docs | Headless session permissions | None |
| 9 | Canary.verdict in shadow; later deploy-window.sh | ~200 | Section 7 | Rows; replay over a deploy |
| 10+ | App lines one tag a commit: 2b signals; soldier in [Retry]; disconnect tag; pause-restore line | Small each | SoldierRunner net zero or fewer | Each deletes a regex, tightens the ratchet |

No step changes what the force does.

#### 11. The operator's decisions
1. The seam: (a) prose + contract test; (b) typed signals first; (c) (a) now, migrating to (b) behind a ratchet.
   Recommend (c).
2. Language and home: (a) a Java module in the suite; (b) a script. Recommend (a).
3. How a session starts: (a) an OS launcher when a brief exists; (b) a scheduled model poll; (c) briefs queue for the
   operator's session. Recommend (a) if permitted here, else (c).
4. Caps: one session at a time, 30 min apart, eight a day with two for PAGE; a pass every 10 min. Recommend as stated,
   revisited after the shadow days.
5. Deploys: A attended; B scripted with scripted canary and jar rollback; C B with a per-deploy go. Recommend A with the
   canary in shadow, B after ten agreeing deploys.
6. Orders and the chat probe: (a) no watch posts to /chat, orders are the operator's, the probe attended only; (b) the
   probe unattended. Recommend (a).
7. Decision register: (a) one file in the state dir the operator answers in, backlog items pointing at it; (b)
   needs-decision backlog items. Recommend (a).
8. What a triggered session may build: (a) only where a written rule or existing row gives the answer; (b) anything it
   can verify. Recommend (a).
9. A squad with no task and no mission open: (a) a DIG at the platoon leader; (b) a NOTE. Recommend (a), by "there is
   always work".

## Questions
1. What may go out with a run's own deploy? `deploy.sh` starts main as it stands, so a deploy carries every commit
   landed since the build running, not only the run's. As docs/watches/garrison.md's step 7 is written, any commit
   that isn't the run's obvious-defect fix - a docs commit, another stream's change - holds the deploy for the
   operator, and on most days main has one. Options: (a) anything landed through the queue goes with it - the
   defect test is for the run's own fixes; other streams' commits passed the queue and were landed to be deployed;
   (b) only commits that change nothing the garrison runs (docs, backlog, agent files, tests) go with it; any other
   code holds the deploy for the operator. Recommended (a): under (b) the run would rarely deploy, and its fix would
   wait behind code its own stream already judged fit. `returns-to: build` (a line in step 7). `answer:` "Anything
   queue-landed" (operator, 2026-11-28); "All queue landings (Recommended)", (a), and "Yes, all ride along"
   (operator, 2026-11-28, in the deployment-pipeline session) - in step 7.
2. How do "every four hours" and the one cap fit? Options: (a) the launcher every four hours, at most one session a
   run, inside the one cap; (b) the launcher on the one cap's spacing, every 30 minutes, a session only where an
   assertion fires, eight a day; (c) every four hours for the routine run, and a PAGE - a death, a fault, the garrison
   down - starts a session at the next 30-minute slot from the PAGE reserve. Recommended (c): a death doesn't wait
   four hours, and quiet hours still cost one plain command. `returns-to: design`. `answer:` "4h + PAGE slots
   (Recommended)", (c) (operator, 2026-11-28, in the deployment-pipeline session) - in Decided, a quiet launcher run
   starting no session.
3. The token cap: does a per-run token cap stand beside the one cap, which counts sessions, and at what figure? On
   Done when 2's measure (a run's agents and its own session), proposed 1.5M agents' tokens plus the session's - from
   the ledger, one whole re-design (designer, implementer, two reviews and their fixes) costs 0.9M to 1.5M in agents,
   so the cap allows one and stops a second. Recommended: yes, beside it, at that figure. `returns-to: design`.
   `answer:` "Yes, 1.5M agents (Recommended)" (operator, 2026-11-28, in the deployment-pipeline session) - in Decided.
4. The design's decisions 6 (no watch posts to /chat; the chat probe attended only) and 9 (a squad with no task and no
   mission open is a DIG at the platoon leader), and a shadow period - runs that file findings and build nothing -
   before the first run that builds. Recommended: 6 (a), 9 (a), and a week's shadow. `returns-to: design`. `answer:`
   "6a, 9a, a week's shadow (Recommended)" (operator, 2026-11-28, in the deployment-pipeline session) - in Decided.
5. The name: "watch" for the duty, docs/watches/ for its home; the mechanism (the schedule, a session) only in
   CLAUDE.md and DEVELOPMENT.md. Recommended. `returns-to: triage`. `answer:` the recommendation (operator,
   2026-11-28, in the deployment-pipeline session, told it: "answer Q5 and Q6 too") - in Decided.
6. The eval watch's design, reusing the garrison watch's findings and fingerprints: duplicate rows, overlapping tests,
   knownFailure rows that now pass, tests nothing else needs, the slowest - a design to ask for once the garrison
   watch's assertions run. Recommended. `returns-to: design`. `answer:` the recommendation (operator, 2026-11-28, in the
   deployment-pipeline session, told it: "answer Q5 and Q6 too") - Done when 8.
7. The launcher's cadence: every scheduled run is a session, quiet or not. (a) every 30 minutes, 48 a day; (b) hourly.
   Recommended (a), hourly if the first day's measured cost passes 1M tokens. `returns-to: build`. `answer:` "Every
   30 min (Recommended)" (operator, 2026-11-29).
8. The model the launcher task is saved with, the quiet runs' and the dig's: (a) Sonnet, tracing handed to
   `field-tracer` and `garrison-checker`; (b) Opus. Recommended (a). `returns-to: build`. `answer:` "Sonnet
   (Recommended)" (operator, 2026-11-29).
9. The garrison down during the shadow week: (a) one `deploy.sh`, by step 7's rule, then report, a restart that doesn't
   bring it back being "Stopping"; (b) report only. Recommended (a). `returns-to: build`. `answer:` "Yes, one deploy
   (Recommended)" (operator, 2026-11-29).
10. Docker in every verify, for the fixture tests: (a) accept - a red with Docker down names it and is landed again -
    and a backlog item for the queue to take that red as its own fault; (b) a clickhouse binary in WSL, a second pin.
    Recommended (a). `returns-to: build`. `answer:` "Accept + backlog item (Recommended)" (operator, 2026-11-29) -
    backlog/landing-docker-down.md.
11. A module `launcher` as the one cap's home, the dispatcher its second source (amending objective-lifecycle's commit
    7). Recommended; taken by the stream as the designer's recommendation (2026-11-29).
12. A question waiting unanswered holds a DIG session, never a PAGE, once `objectives`' item reader is on main.
    Recommended; taken by the stream (2026-11-29).
13. A fingerprint's unit for the PAGE set: a death by squad, key and killer; a fault by its signature across the force;
    unseen four hours, new when it returns. Recommended; taken by the stream (2026-11-29).
14. A quiet run's line goes in `C:/mc-state/garrison/watch/passes.log`; `watch-log.md` keeps sessions' entries, so 48
    lines a day don't bury them. Recommended; taken by the stream (2026-11-29).
15. Where a query added later starts reading: (a) its set's last window - a DIG from the last whole set, at most four
    hours back, a PAGE from the last pass the store answered; (b) the last whole pass; (c) as C2, from the first pass.
    Recommended (a). `answer:` "Its set's last window (Recommended)" (operator, 2026-11-30).
16. `churning`'s fingerprint: (a) by squad, with fighting or between tasks, the pairs in evidence, at most 8; (b) by
    squad and pair, 10 to 27 new a window. Recommended (a). `answer:` "By squad, fight or not (Recommended)" (operator,
    2026-11-30).
17. The thresholds: `stuck` 600 s; `idle-with-work-open` 600 soldier-s an hour by squad, the no-task squad deferred;
    `task-overdue` a tasking open 30 min or anything stalled, FRAGOs excluded. Recommended. `answer:` "Take all three
    (Recommended)" (operator, 2026-11-30).
18. `disconnect-repeat` and `table-silent` as DIGs in L2. Recommended. `answer:` "Both in L2 (Recommended)" (operator,
    2026-11-30).
19. What a token is, for the cap: (a) the completions' measure, context at the last turn; (b) input, output and cache
    write; (c) dollars. Recommended (a). `answer:` "Completion's measure (Recommended)" (operator, 2026-11-30).
20. Where a session's spend comes from: (a) the launcher reads the transcripts; (b) the session reports its agents'
    figures, its own unknown till it ends. Recommended (a). `answer:` "Launcher reads transcripts (Recommended)"
    (operator, 2026-11-30).
21. The stop and the ledgers: (a) stop at or past 1.5M, the agent ledger kept beside the launcher's reading; (b) stop
    when what's left is under an estimate for the next agent. Recommended (a). `answer:` "At 1.5M; both ledgers
    (Recommended)" (operator, 2026-11-30). The launcher task's model: scheduled runs were on Opus; the operator sets
    Sonnet in the app (2026-11-30).
22. A dig session's permissions: from the first DIG set (2026-11-30T19:42Z) each dig session stopped at its first read
    outside the main checkout, never ran `done`, and held the lock till stale, 3 h. (a) the task in Auto mode; (b) narrow
    allow rules. Recommended (a). `answer:` "I'll set the task to Auto (Recommended)" (operator, 2026-12-01).
23. A PAGE behind an open DIG session: (a) a PAGE is admitted while only a DIG session is open, still counted in the
    day's eight and its two kept for PAGE; (b) one session at a time for every severity. Recommended (a). `answer:`
    "PAGE preempts a DIG (Recommended)" (operator, 2026-12-01) - built with L3.

## History
- 2026-11-26 design: the detector design, by `designer`, in Notes.
- 2026-11-28 decided: the launcher, the one cap and the register in git, in the objective-lifecycle stream; a fresh
  session only for a finding, assertions over telemetry, fingerprints, the canary's end, unattended build and deploy
  and a token cap, in the watch-docs stream.
- 2026-11-28 answered: Questions 1 to 6; the item `ready`. A PAGE skips the spacing, and a watch fix that misses the
  obvious-defect test rides with a deploy but starts none (operator, 2026-11-28).
- 2026-11-29 taken up: stream claude/compassionate-hugle-3805d5. The operator: the garrison is unwatched today, no `/loop` running - a minimal scheduled watch that pages lands first, then the four-hour set and the rest of Done when.
- 2026-11-29 design: the scheduled watch that pages and the landings after, by `designer`, in Notes; Questions 7 to 10 answered by the operator, 11 to 14 taken as recommended.
- 2026-11-30 submission 1, C1 (the PAGE assertions, their fixtures, the launcher, a report-only pass), from branch claude/compassionate-hugle-3805d5 after a2bd0f7f: two review rounds, F2's doc narrowed; a deploy that fails before runs.log, a session dying after its pass line and a misnamed run paging every pass left to C2.
- 2026-11-30 C2 built on 5d29beb2: module `launcher` - fingerprints, the one cap, the session lock and the dig brief -
  in place of `tools/ops/watch-pass.sh`; C1's rows kept as rows of the module's pass. Review round 1: the restart
  recorded once offered, a watermark a query, a finding's rows kept for a later brief, the first pass seeded from C1's
  passes log. Review round 2: all held. Left for L2: a query added later reads, on its first pass, back to C2's first pass
  (`pass.json`'s `from`, which never moves) - whether a new query starts at the last whole pass instead is decided
  before the DIG set lands.
- 2026-11-30 submission 1, C2, from branch claude/compassionate-hugle-3805d5 after 672167a8; landed a555d05e. A hand
  pass on it built the jar and went quiet. C2's residual settled by Question 15.
- 2026-11-30 design: L2, the DIG set, by `designer`, in Notes; Questions 15 to 18 answered by the operator.
- 2026-11-30 L2 built on 31dc7ec5: the launcher's first read and DIG expiry, then the six DIG assertions. Review round
  1: the DIG expiry counted in answered passes, not 9 hours; `task-overdue` by orders and by its run's first status after
  the deadline; `idle-with-work-open` by span ends. Round 2: all held but a tasking lost when its run writes no status a
  whole window, left as `sink-stopped`'s.
- 2026-11-30 submission, L2, landed 9eb2f008.
- 2026-11-30 design: L3, a session's spend, by `designer`, in Notes; Questions 19 to 21 answered by the operator.
- 2026-12-01 L3 built on 939c741a, with Question 23's PAGE past a DIG's lock: `capped` derived, not kept. Review round
  1: a waiting DIG named as such in the brief, API-error entries skipped, a cut line read, the last entry the spend,
  `spend` and `done` building no jar. Round 2: all held.
- 2026-12-01 deploy field756 (a48e79ab), the operator's go: the telemetry stream's C1-C4 and the one-clock still reading.
- 2026-12-01 L3 landed a68d852c. The task set to Auto and Sonnet by the operator (Question 22) from 05:43Z. The first
  dig session to run whole: w-20261201T081208Z, briefed 08:12Z, `done` 08:19Z, spent 394,306 - Pete's lava death traced
  to `Body.overDrop`, Delta's night lighting to the squad leader's assignment, two questions for the operator in the
  watch log; Liam's death had expired undug - since, a PAGE no session has dug doesn't expire.
- 2026-12-01 a PAGE no session has dug doesn't expire (operator: fix it now): one expires only when not due, its session
  no longer open, and unseen 4 hours. Review round 1: a doubled PAGE kept too; round 2 held, a `given-up=` line added in
  round 1 taken out again, to L4's design.
