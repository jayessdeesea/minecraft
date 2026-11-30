---
status: ready
priority: P1
---

# A CANTCO belongs to the work it came from, and a repeated one changes something

## Why
A soldier whose staircase stops over a hollow the bridge can't floor loops for hours: live (run field749, 2026-11-26)
Ivy and Kate of Charlie alternated "cut the mine" and "dig the camp's ground" every 1-2 minutes for 11 hours, about 550
CANTCOs each on one reason ("no floor under step 22 ... not floored: 24 blocks put under it already"), with no
`[Retry]`, no `[Charlie -> PL] CANTCO` and no change of order. Four causes, each read in the code at 1cee93e3:
- The tick reports the stairs' CANTCO whatever the soldier is doing (`SoldierRunner` report chain, the stairs branch
  ahead of the clearer's), and `TaskRegister.next` files a soldier's report against whatever task it holds this cycle -
  so the mine's CANTCO is filed against the dig too. The register is also given the cycle's snapshot, so at any change
  of task the report is the one made under the task before.
- Only a STALLED tasking reaches `relieved` (`Setbacks`); a CANTCO tasking is removed and given afresh, never counted
  or barred, against "A retry changes something" (docs/conventions.md).
- What hands the soldier the dig is `PoliceCall`: a soldier stood a minute on a CANTCO is given a step to take back,
  never dug while the mine holds it at the head, passed over after `GIVE_UP_MILLIS`, and back to the mine.
- A stop is told from another by its words: only "water or lava beside step" closes a shaft (one-home.md A2), so a
  hollow never does. `SoldierRequests.track` reads another kind of order, or a move past `ANSWER_MOVE`
  (`DayWorkRules.answers`), as the squad leader's answer - the police call's dig among them.

## Done when
- A `TaskRegisterTest` row: a CANTCO raised on the task before isn't filed against the new one.
- A `MineSimulationTest` scenario: a stair stopped over a hollow it can't floor - today it loops; after, the soldier's
  CANTCO is counted with `[Retry]`, the squad waits at the head and its CANTCO reaches the platoon leader (decision
  1), and no task is CANTCO'd on another's reason.
- Live: `tools/ops/soldier.sh <name>` shows no CANTCO reason filed against two tasks.

## Notes
The design, its rows and commit sequence: "Design" below (2026-11-26); its decisions are taken, above. Commits 0, 1
and 3 touch only `command`, `bot` and tests; 2 and 4 edit `SoldierRunner` (the dead-well test, the stairs report line,
`register()`'s relief loop) and are sequenced after the parallel-flattens work there lands. `SoldierRunner` net zero.

Commit 0's rows are on main: `TaskRegisterTest` rows 4-6 (they hold before and after); `SoldierRequestsTest` (4d, its
first row known, `ANSWERED_WHILE_IT_STANDS_KNOWN`, for commit 3); `MinerTest`'s hollow rows on `Stopped` and its `why`
(commit 2 adds the kind); and `MineSimulationTest.aStairStoppedOverAHollowItCantFloorWaitsAtTheHeadAndSaysSo`, 50 sim
minutes, the cutter waiting at the head already, its squad's CANTCO to the platoon leader known for commit 2
(`HOLLOW_SQUAD_CANTCO_KNOWN`) and its `[Retry]` for commit 4 (`HOLLOW_RETRY_KNOWN`). Rows 1-3 of 4a, today-wrong, come
with commit 1, written failing and flipped there. The sim can't show the misfiling half: it has no camp, so no
`PoliceCall` hands a cutter a dig - rows 1-3 pin it.

Open before commit 2 (review of commit 0, round 2): under decision 1 the stop reaches the platoon leader as the squad's
CANTCO, but nothing in the design says what sends it - §5 names only the shaft test and the stairs' report gate, and §1.6
and §6 say no change to `SquadCommand`, where `[X -> PL] CANTCO` is sent. Commit 2 goes back to `designer` for that
first.

Decided (operator, 2026-11-28):
1. A stair stopped over a hollow it can't floor: the squad waits at the head and says so up the chain, as mining.md
   states - it doesn't go down elsewhere. Not the design's recommendation: its commit 2 is revised so `MineStop.HOLLOW`
   doesn't close the shaft (only FLOODED does, as today) and the stop reaches the platoon leader as the squad's CANTCO.
2. A well made dead by a hollow: dead for good; kept with its kind when bottom-up fill is built. Under 1 a hollow makes
   no dead well, so this binds only if 1 changes.
3. A CANTCO'd tasking is relieved as a STALLED one is (5, 10, 20, 40 min) on dig, fill, wall, stone wall and lights -
   the last commit.
4. After three reliefs on one task: the count and `[Retry]` logged, nothing more - one soldier's CANTCO doesn't take a
   squad off a mission's step. A stopped stair (1) is the squad's to tell, not a relief count's.
5. A request is answered only once its CANTCO has cleared under a changed order.
6. The register's rule now; `Report.Cantco` typed by its work is left to one-home.md A2.
7. The police call to a soldier held at the stairs is a row of mining.md, not this change.

### Design: a cut that stops, and a CANTCO that is its own work's

Designer run, 2026-11-26, against HEAD 1cee93e3 (worktree ivy-current-activity-078ce6). Read from code and the live
logs (`C:/mc-state/garrison/logs/2026/11/26`); nothing run, no Maven. Operator: "Trace it", then "both" - this is the
fix; the debugging tool is separate.

Paths: `app/`, `bot/`, `command/` are each module's `src/main/java/io/github/jayessdeesea/minecraft/<module>/`.

#### 1. What is true now

1. **The hand-back is `PoliceCall`, not the ground-work gate.** `SoldierRunner:4652` gives a one-cell `Order.Dig` to a
   soldier "stood a minute on a CANTCO" (`idleWatch.alarmed && report instanceof Cantco`); it goes into `ground`, through
   the gate at 5094 to `route()` (3212), into `clearing`. `register()` (3293-3312) names any `clearing` not a flatten's
   "dig the camp's ground" - a police step, a recovery stair (5340) and the camp's dig are one name. After
   `PoliceCall.GIVE_UP_MILLIS` (60 s) the step is passed over, `route(null)`, and the soldier is "cut the mine" again;
   60 s stationary later the idle watch alarms and the next step is handed. Log: every "Ivy on dig the camp's ground, 1
   left" is preceded by "[Police] Ivy takes back a step left at ..."; taken off after 61 s; 0 "ground work round" and 0
   "keeps the camp" lines for Charlie in hour 12. `campUpkeep` excludes cutters (2052); `shareGround` needs FORTIFY.
   The step is never dug: the mine branch (5257-5316) holds a cutter at the head at 0.3 tolerance and `continue`s.
2. **Misfiling has two sources.** (a) The tick's report chain (6996-6999) says the stairs' stop whenever `stairs !=
   null`, ahead of the clearer (7019). (b) `register()` is passed the cycle's status snapshot, taken before the cycle's
   routing: at any change of task the report in hand was made under the task before. (b) can't be fixed in the chain.
   388 of Ivy's 412 CANTCOs "on dig the camp's ground" that day carry the staircase's reason.
3. **A CANTCO has no consequence in the register.** `TaskRegister.next()` 124-128 sets the state; the shell acts only on
   STALLED (3370) with the two-argument `Setbacks.failed`, which logs nothing; `Progress.working(Cantco)` is false, so a
   CANTCO'd tasking never becomes STALLED either.
4. **The stop has no kind.** `Miner` makes `Stopped(String)` at 442 and 486 (water or lava) and 502 (a step over a cave:
   no blocks to floor it, or `whyNotBridgeable`). `SoldierRunner:4701-4703` closes the shaft only on
   `why.contains("water or lava beside step")` (backlog/one-home.md A2 names this match). The path it feeds - a mission's
   shaft PAUSED with why and its squad freed (`FarmMissions.minePaused` 291, `MinePauses`), else dead well and the
   camp's or keep's mine moved on (`deadWell`, `mineDriedUp` 3482), `[Outcome] ... SHORT` - stays water's and lava's
   only (decision 1).
5. **Requests.** `SoldierRequests.track` 30-34 answers a request when the order differs while the same CANTCO stands (a
   phantom's contact order does it), then raises it again: "answered in 1 s", and a fresh 60 s ALARM each round.
6. `SquadCommand.onSitrep` 282-310 asks the squad leader on a new soldier CANTCO only. Under rules
   (`DrillSquadLeader` 113-147) the squad leader has no answer for a task's CANTCO but a point man's or a MEDIUM route;
   asking the same rule again is a retry that changes nothing. A task's CANTCO is answered by the squad's drills in the
   squad loop. **No change to `SquadCommand`.**
7. backlog/mining.md (~158-160) already states the direction: "A stair that can't be cut says so up the chain ... it
   doesn't go down elsewhere"; the hollow too big for the bridge filled bottom-up stays there, not designed here.

#### 2. The rules this builds

- **R-own. A CANTCO is filed against the work it was raised on, never the tasking that followed.** (Work is named.)
- **R-stop. A cut that stops for good is told by kind:** water or lava closes its shaft at once - a mission's PAUSED
  with why, any other a dead well and its mine moves on, said once, `[Outcome]`; a hollow its bridge can't floor
  doesn't (decision 1): the squad waits at the head and its CANTCO reaches the platoon leader.
- **R-count. A tasking in CANTCO is relieved as a STALLED one is,** left alone longer each time, the count said each time.
- **R-answer. An order that changes while the same CANTCO stands hasn't answered it.**

#### 3. Types and state

| Type | Home | Holds | Lives |
|---|---|---|---|
| `MineStop { FLOODED, HOLLOW, UNFLOORED }` + `boolean closes()` (FLOODED only, decision 1) | new `bot/supply/MineStop.java` (Miner is 990 lines) | why a cut stopped, as a kind | a value |
| `Miner.Progress.Stopped(MineStop kind, String why)` | `bot/supply/Miner.java:57` | the words stay for the log | per tick |
| `TaskRegister.Held(Report.Cantco report, String task)` (private) in `Map<String, Held> held` by member | `command/TaskRegister.java` | the CANTCO a member holds and the task it was raised on | memory, per squad's register (`SquadState.register`), till the member's report differs |
| `TaskRegister.Relief(String who, String task, String why, boolean done)` | `command/TaskRegister.java` | what the shell acts on | a value |

Nothing new survives a restart: a pause is the register's row already (`ObjectiveBook.paused`), a dead well the chest
store's (`DEAD_WELLS`); `held` and the relief counts start again, as `SquadState.relieved` does today. No static, no
singleton, no new field in `SoldierRunner` (RUNNER_FIELDS untouched): all state hangs off `SquadState.register`.

`MineStop` at each site: 442 FLOODED; 486 FLOODED; 502 `flooring.isEmpty() ? UNFLOORED : HOLLOW` (FLOODED if the hazard
there isn't a "no floor" one). `Miner`'s own `startsWith("no floor")` (440, 453, 502, 520; `Staircase:619`) stays: A2's
remainder, a typed `hazard()` later.

#### 4. Pure decisions and their rows

##### 4a. `TaskRegister.next()` - a held CANTCO (R-own)
A report `Cantco` equal to `held.report` is filed only on `held.task`. On any other task it is not this tasking's: no
"[Register] X CANTCO on" finding, state UNDER_WAY. `held` is set when a tasking enters CANTCO; cleared the first cycle
the member's report isn't equal to it. Equality of the whole report value - nothing read out of the words.

`TaskRegisterTest` rows (R = "can't cut the staircase further: no floor under step 22 ..."):

| # | Cycles (Ivy) | Today | After |
|---|---|---|---|
| 1 | mine+Cantco(R); dig(1 left)+Cantco(R) | "CANTCO on dig the camp's ground: R" | no such finding; dig UNDER_WAY |
| 2 | ... dig+Cantco(R) again | (held open) | still UNDER_WAY |
| 3 | ... dig+Cantco("3 tries in a row failed ...") | filed (state was CANTCO: silent) | "CANTCO on dig the camp's ground: 3 tries..." |
| 4 | ... back: mine+Cantco(R) | "CANTCO on cut the mine: R" | the same - it's the mine's |
| 5 | mine+Cantco(R); dig+Working; dig+Cantco(R) | filed on the dig | filed on the dig (held cleared between) |
| 6 | dig+Cantco(R) with no tasking before | filed | filed (nothing held) |

Row 1 is the failing row asked for: `aCantcoRaisedOnTheTaskBeforeIsntFiledAgainstTheNewOne`.

##### 4b. `TaskRegister.relieve()` (R-count)
`List<Relief>`: each open tasking STALLED (`why` "the world shows no progress"), CANTCO (`why` its reason), or DONE
(`done`). A held CANTCO on another task's tasking is not listed (it is UNDER_WAY by 4a).

| Tasking | Relief |
|---|---|
| dig, STALLED | (Ivy, dig, "the world shows no progress", false) |
| dig, CANTCO "3 tries..." | (Ivy, dig, "3 tries...", false) |
| dig, UNDER_WAY carrying the mine's CANTCO | none |
| wall, DONE | (Ivy, wall, -, true) |

##### 4c. `MineStop.closes()` and the shaft
| Stopped | closes | What the squad loop does (existing path, 4718-4723) |
|---|---|---|
| FLOODED | yes | as today |
| HOLLOW (24 tries spent, or nothing to build from) | no (decision 1) | the cutter waits at the head; the squad's CANTCO on the stairs' reason reaches the platoon leader |
| UNFLOORED (no more than 4 blocks carried) | no | stays a CANTCO; 4b counts and says it |

`MinerTest`: kind asserted at 279, 300, 309 (FLOODED); new rows from `aStepOverACaveIsFlooredAndTheStairsGoOn` (392):
a hollow nothing bridges -> `Stopped(HOLLOW)`; the same with 4 blocks carried -> `Stopped(UNFLOORED)`.

##### 4d. `SoldierRequests.track` (R-answer)
| SITREPs | Today | After |
|---|---|---|
| Cantco under MoveTo A; Cantco under MoveTo far B; Cantco under A | raised, "answered in 1 s", raised | raised once, open |
| Cantco under A; not Cantco under Dig | answered | answered |
| Cantco under A; not Cantco under A | settled | settled |

Lines 31-34 go (the answer while the CANTCO stands); the order held is the one at the raise. One ALARM at 60 s, once.

#### 5. The shell (`SoldierRunner` net zero lines, every edit in place)

| Lines | Now | After |
|---|---|---|
| 4701-4703 | `s.why().contains("water or lava beside step")` | `s.kind().closes()` |
| 6998 | `stairs != null && ... Stopped(String why)` | `stairs != null && state.task.filter(t -> !t.equals("cut the mine")).isEmpty() && ... Stopped(var kind, String why)` - the stairs' stop said only while the mine is its task (`SoldierState.task`, volatile, set by `register()` 3309; the chain's own comment at 7029 states the rule) |
| 3368-3376 | STALLED -> `relieved.failed(key, now)`; DONE -> `worked` | over `state.register.relieve()`: done -> `worked(key)`; else, not barred -> `relieved.failed(key, now, r.why())` (the three-argument one: `[Retry]` at 4 and each doubling) and `[Register] {} taken off {} for now, {} time(s) running: {}` with `relieved.failures(key)` |

Order within a cycle: the mine's `blockedBy` (4701) reads `stairsProgress` before any relief could take a cutter off -
and "cut the mine" has no relief gate (5257), so a relieved cutter stays; its CANTCO is counted and said, no more.
Threads: `register()` and the mine section are the squad loop's; `state.task` is read on the tick (volatile, a cycle
stale at most - 4a covers that cycle). No new lock.

#### 6. What it touches of the other sessions' files

- `SoldierRunner.java`: 3368-3376 (inside `register()`, whose naming lines 3293-3312 several-flattens edits - same
  method, different lines), 4701-4703, 6998. Nothing at the scheduler's ~5190-5220 / ~6469-6479.
- `ChainOfCommand`, `FarmMissions`, `FlattenWork(s)`, `SiteClears`, `SquadCommand`: none (`minePaused` called as is).
- `app/pom.xml`, `ArchitectureTest`, `docs/architecture.md`, the `landing` module: none (no cap moves; no line over 200
  characters added - 6998 must be wrapped to stay under).
- Also: `Miner.java` (57, 442, 486, 502, in place), new `MineStop.java`, `TaskRegister.java` (+~40), `SoldierRequests.java`
  (-4), `MinePauses.java` (its comment).
Build after the locked worktree's `SoldierRunner` edits land; commits 0, 2 and 5 touch none of those files and can go first.

#### 7. Commits

| # | What | Kind | Size | Tests | Risk |
|---|---|---|---|---|---|
| 0 | Rows with today's answers: `TaskRegisterTest` 1-6; new `SoldierRequestsTest` 4d; `MinerTest` hollow rows (on `why`); `MineSimulationTest.aStairStoppedOverAHollowItCantFloorWaitsAtTheHeadAndSaysSo` | tests only | ~150 | they pass on today's wrong answers, each marked with the commit that flips it | whether `SimServer`'s world can hold a hollow a step can't bridge - not checked; `aMineObjectiveBesideAPondIsCutClearOfTheWater` (148) shows the world is editable |
| 1 | Carried CANTCO (4a) | behaviour, `command` only | +25 | rows 1-3 flip | none in the shell |
| 2 | `MineStop`; only FLOODED closes the shaft, a HOLLOW stop goes up as the squad's CANTCO (4c, decision 1); 6998 gate | behaviour | +25, runner 0 | MinerTest kinds; the sim's `mine/hollow-squad-cantco` flips: the cutter waits at the head and the squad's CANTCO on the stairs' reason reaches the platoon leader | a hollow met in other mine sims now sends a squad CANTCO up where it stood silent |
| 3 | Requests (4d) | behaviour | -4 | 4d flips; `RequestLedgerTest` unchanged | dawn review's answer counts fall |
| 4 | Relief on CANTCO (4b) | behaviour | +15, runner 0 | 4b rows; every squad sim | widest: a soldier CANTCO'd on a dig, a wall, a stone wall or lights now leaves it 5 min (10, 20, 40). A sim that passed with soldiers waiting out a CANTCO may run long. Own commit so it can be held alone |

The sim scenario (commit 0; flipped by 2 and 4): a squad on MINE at a site with a void under step k wider and deeper than
the bridge reaches, cobblestone carried, 50 sim-minutes. Holding before and after: the cutter waits at the head. Today
nothing goes up from the squad and the cutter's CANTCO is uncounted. After (decision 1): the squad's CANTCO on the
stairs' reason reaches the platoon leader (commit 2), the shaft not closed, and the cutter's CANTCO counted with
`[Retry]` (commit 4).

Reviewer: top model (behaviour); two rounds at most.

#### 8. Docs, as text to approve

- docs/military-doctrine.md § 4, the register paragraph - replace "A CANTCO is held open on its tasking." with: "A
  CANTCO is held open on the tasking it was raised on: the same report still standing after the soldier is given other
  work isn't the new tasking's. A STALLED or CANTCO finding is acted on: ..." and, in the requests paragraph, after
  "changes the order it was about": "- once the CANTCO has cleared; an order that changes while it stands answers nothing".
- docs/echelons/platoon-leader/decisions.md:183-184 - "Its stairs stopped - water or lava beside a step, a step flooded since it was cut, a danger area - the mission is PAUSED".
- docs/conventions.md, the retry ladder, rung 1: add "`SquadState.relieved`: a soldier taken off a task it stalled or
  CANTCO'd on".
- backlog/mining.md ~158-160: delete "A stair that can't be cut says so up the chain ..."; the bottom-up fill stays.
- backlog/one-home.md A2: strike `"water or lava beside step" (Miner -> SoldierRunner)`; "no floor" inside `Miner` stays.
- `MinePauses`' class comment: unchanged - a hollow pauses nothing (decision 1).

#### 9. The detectors' seam

`MineStop` and `TaskRegister.Relief` are the fields a typed signal (the detector design's decision 1, 2b, in backlog/watches.md) would
carry for `[Outcome] ... blocked` and `[Register] ... taken off`; nothing is added for it now, and nothing here parses a
line. Detector 7's count of one CANTCO repeated stays the check that this held.

#### 10. Found, not in this change

- `PoliceCall` hands a step to a soldier whose order holds it at the stairs (4652 `busy` is `ground.containsKey` only):
  never dug, passed over for ten minutes, by everyone. A row in `PoliceCallTest`, then a fix.
- "dig the camp's ground" names a police step and a recovery stair (3295): named-work fault, in several-flattens' lines.
- `Report.Cantco` with its work as a type (A2's stated home): 18 patterns in main, 21 test files; after the other
  sessions land. 4a's rule stands either way - the snapshot's report predates the tasking.
- Which mine Charlie's was (objective y=-58 at chunk (-2,-2), where Alpha holds a mineshaft mission) - not settled;
  `minePaused` answers by chunk whichever squad's stairs they are.
- Whether `Miner.bridged` is cleared when a paused mission is resumed - not read.

#### 11. The operator's decisions

1. A stair stopped over a hollow it can't floor: (a) closes the shaft as water does - a mission's PAUSED till resumed,
   the camp's or keep's a dead well and the next site; (b) the squad waits at the head and says so. **Recommend (a).**
2. A dead well made by a hollow: (a) kept dead for good, as today's; (b) kept with its kind, to be reopened when
   bottom-up fill is built. **Recommend (a) now**; (b) with that backlog item.
3. A tasking in CANTCO relieved as a STALLED one (5, 10, 20, 40 min): yes or no. **Recommend yes, as the last commit.**
4. After three reliefs on one task: (a) the count logged each time and `[Retry]`, nothing more; (b) the squad's own
   CANTCO to the platoon leader, which may then change the squad's task. **Recommend (a)**: (b) lets one soldier's
   CANTCO take a squad off a mission's step, and `DrillPlatoonLeader`'s answer to it wasn't read.
5. A request is answered only once its CANTCO has cleared under a changed order: yes or no. **Recommend yes.**
6. Report ownership: (a) the register's rule and the one gate at the stairs' line now, the typed work on
   `Report.Cantco` left in A2; (b) the typed work first. **Recommend (a).**
7. The police call to a soldier held at the stairs: (a) a backlog row; (b) into this change. **Recommend (a).**
