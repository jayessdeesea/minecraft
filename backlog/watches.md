---
status: needs-decision
priority: P1
depends-on: [landing-queue]
---

# Watches on a clock that spin off work

## Why
The operator (2026-11-26): the refactor pass should "wake up periodically, and see if/where a refactor should happen"
rather than fire on the commit count; Java Flight Recorder should run periodically to find runtime hotspots; the logs
should be read periodically "and find stuff like soldiers sitting idle, looping, getting hurt or killed in battle, or
being unable to accomplish missions. We want these loops to run and to spin of work"; and "I wonder if we need a
periodic task to re assess our evals, are they duplicate, overlapping." A watch's run is a stream of work like any
other: in a worktree of its own, serial within, landing through the queue ([landing-queue.md](landing-queue.md)).
Today only the garrison watch exists, run by hand, and the profile and refactor passes fire on the commit count.

## Done when
- The garrison watch is detectors on a clock, a model session started only on a trigger, with no model reading quiet
  hours (the operator, 2026-11-26: "Yes, detectors first").
  A launcher run that runs one plain command, finds no brief and ends reads no hours and meets it (operator,
  2026-11-28: "Yes, that's fine").
- Refactor, profile, backlog and eval watches each run on a clock, decide from their own measures whether a pass is due,
  and file or land at most one thing a run.
- The commit-count triggers in docs/conventions.md are retired in the same change that puts the refactor and profile
  watches on their clocks, never before.
- Each watch's procedure is a file under docs/watches/, what they share is its README, and docs/ names no tool.

## Notes

### Decisions waiting
1. The name: "watch" for the duty, docs/watches/ for its home; the mechanism (a scheduler, a session's loop) only in
   CLAUDE.md and DEVELOPMENT.md. Recommended.
2. The garrison detector design's nine recommendations ("The operator's decisions" in the design below):
   the seam (prose and a contract test now, typed signals behind a ratchet); a Java `watch` module; a session started by
   an OS launcher when a brief exists if permitted, else briefs queued for the operator; one session at a time, 30 min
   apart, eight a day; attended deploys with the canary in shadow; no watch posts to /chat; one decision register in the
   state directory; a triggered session builds only where a written rule gives the answer; a squad with no task and no
   mission open is a finding at the platoon leader.
   Overtaken in one point (operator, 2026-11-28): what is decided lives in git (docs/conventions.md, "Docs"), so the
   decision register is not a file under `C:/mc-state`. Wherever the design below says the decision register or
   `decisions.md`, read: the question written in its backlog item, and an item made for one with none. The watch's
   running records (findings, verdicts, heartbeat, briefs, digest) stay with what runs.
   Taken for its decisions 3 and 4 (operator, 2026-11-28): a session starts from a desktop-app scheduled task, one
   launcher shared with the dispatcher, not an OS launcher starting a headless session, whose runs the operator can't
   open in the app; and its cap - one at a time, 30 minutes apart, eight a day, two reserved for a PAGE - is the one cap
   for the watches and the dispatcher (backlog/objective-lifecycle.md, "Decided").
3. The eval watch's design, after the `watch` module exists, reusing its findings and fingerprints: duplicate rows,
   overlapping tests, knownFailure rows that now pass, tests nothing else needs, the slowest.

### The design so far
The detector design (summary; the full text is below): the app senses as today ([Alert],
[Idle], [Loop], [Retry], [Outcome] loop, [Fault]); a pure-Java `watch` module judges over windows - twelve detectors,
each a pure decision with its table and replay hours, emitting findings fingerprinted by cause so one cause is one
finding; `Trigger.decide` starts a session only for a new cause or one doubled since last briefed; state in
`C:/mc-state/garrison/watch/`; recorded incident hours replayed in `quick.sh`; a contract test on the log lines it reads;
a silent-detector check; a shadow period before any session is started for real.

What any watch design must hold, from a review of a first draft of shared rules:
- **Deploy from the checkout whose state the garrison keeps.** `deploy.sh` and `start-garrison.sh` start the garrison
  from their own repository's toplevel, and `minecraft.state-dir` (`garrison-state`) is relative to it: a deploy from a
  per-run worktree starts on empty state in a directory the run then removes.
- **Stuck triage reads `../garrison-state/worlds`** (`StuckTriageIT`) and is skipped where it isn't: a watch in a fresh
  worktree needs that path given to it.
- **One stop rule per watch.** "All the goals met" stopping the garrison watch durably contradicts reading what the force
  is sent to do whatever the goals say; goal-based stop conditions mean nothing to the refactor, profile or backlog
  watches.
- **What the garrison watch may build** is said once: the procedure's "fix it at the root" and a cap of "only a fix to a
  rule already written" can't both stand.
- **A "due" measure is since the watch's last pass**, kept in its own state: `hotspots.sh` windows on commits (8, 64), so
  two runs with no commit between read the same list and "returned to twice running" fires on no new evidence.
- **Nothing a dead run leaves blocks the next for long**: a lock held, a finding marked taken.
- **A priority is the operator's** (backlog/README.md): a triage watch proposes demotions, it doesn't make them - 35
  items are P1 today.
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
| `[Idle]` | app/StoodStill | 10-min tally, soldier's vs chain of command's seconds by squad |
| `[Outcome] loop` | app/ErrandLedger.java:163-167 (LOOP_TRIPS = 4), SoldierRunner:7081 | 4 unpaid trips running |
| `[Productivity]`, `[Errand]` | ErrandLedger:171-176, 186-198 | 40+ blocks for <= 3 items; 10-min totals |
| `[Retry]` | bot/supply/Setbacks.java:66-71 (SAID_FROM = 4) | 4, then each doubling |
| `[Loop]` | app/LoopReports.java:31-35, 40-53; bot/ActivityTrack:23-25 | 8 returns in 5 min; one cell 3 times in 10 min |
| `[Outcome] ... no progress` | app/FarmMissions.java:832-842 (STALL_MILLIS) | 20 min |
| `[Alarm]` | command/ShareWatch.java:79,110,149 | 180 s |
| `[Verify]` | command/TaskRegister.java:132,140 | 120 s |
| `[Fault]` | app/Faults.java:74-90; signature() is a stable fingerprint | first, then a minute |
| deaths | SoldierRunner:6012, [Casualty] at 6096 | each |

Nothing aggregates, which is why a model was needed every pass. The 20Z hour: 282 [Alert] (117 "without work"); [Idle]
put 3,024 s in ten minutes on the chain of command, 1,749 Bravo's; 270 [Loop], 196 from Alpha's four on one cause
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
| 1 | idle.squad | [Idle], [Alert] without work, [Alarm] holds without a share, snapshot | chain-of-command seconds >= 600 in each of 3 tallies running, by day | idle.squad\|squad\|task | Dark by /clock; StoodStill drops resting |
| 2 | idle.soldier | [Idle] soldier seconds, [Alert] stationary without "moving again", snapshot seconds | under orders idle 300 of 600 s in 3 tallies running, or stationary >= 10 min | idle.soldier\|squad\|report kind\|order kind | In contact -> 5; a job holding a soldier in place isn't idle |
| 3 | loop.cell | [Loop] breaks/puts (x,y,z) | one cell >= 6 in 10 min, or both breaks and puts, any soldiers | loop.cell\|x,y,z | None: the force undoing its own work |
| 4 | loop.activity, loop.errand | [Loop] A <-> B, [Outcome] loop | a pair in 3 of 6 ten-minute buckets; any errand loop | loop.activity\|squad\|{A,B}; loop.errand\|routine\|farthest to 8 | A pair with "fighting" is 5's contact.churn |
| 5 | casualty, hurt, contact.churn | "is dead - respawning", [Casualty], [Contact] hurt/nothing in contact/out of contact, health | any death; hurt-with-nothing-in-contact >= 5 from one hostile position (4 blocks); a squad >= 20 out-of-contact in 30 min; health <= 8 in two snapshots | casualty\|killer\|place to 16; hurt\|hostile\|place; contact.churn\|squad\|hostile | Deaths within 16 blocks and 5 min are one finding; a fight won, health back, is nothing |
| 6 | mission.stall, .flap, .unstaffed | [Outcome] no progress SHORT, other SHORT, [Mission], [Feedback] kept STALLED, [Guardrail] no squad to put on, goals | any stall line; measure alternating two values >= 10 in 30 min; STALLED kept >= 3 in 30 min; unstaffed 60 min while those ahead stall or their squads idle | mission.stall\|mission\|waits on; .flap\|mission; .unstaffed\|mission | Unstaffed with those ahead moving is by design: NOTE |
| 7 | retry, cantco, verify | [Retry], [Request] CANTCO reason, [Verify] hasn't fallen | >= 16 tries one target, or >= 8 in one chunk from 2 soldiers; same CANTCO >= 10 in 30 min; same task unverified >= 5 | retry\|chunk\|why; cantco\|squad\|reason digits stripped | [Verify] again clears; CANTCO answered by a changed order is nothing |
| 8 | order.unworked, .overridden, .undecided, .slow | [PL -> squad] OPORD/FRAGO, [Register] on, [Guardrail] put on X not Y, "no decision", [Request] answered in N s | order by day with no [Register] on from its squad in 15 min; a guardrail on one squad in >= 80% of cycles for 60 min; any "no decision"; an answer > 30 s | order.kind\|squad\|mission | Guardrail with X = Y is a NOTE filed once (log noise); dark |
| 9 | transit | [Errand], [Productivity] | a routine with >= 5 spells and > 30 blocks an item in 3 summaries running, or half or more unpaid | transit\|routine\|place | Routines whose yield isn't items excluded by a table (unsure which; CLEARER 8 blocks/0.1 items is fine) |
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
