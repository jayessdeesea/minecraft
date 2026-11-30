---
status: in-progress
priority: P1
depends-on: []
stream: claude/vigilant-mcclintock-f5a53e
---

# A branch cut sent past stairs that stop short of it

## Why
A miner whose share is branches only is sent to a branch's stand below where the stairs stop, and searches for a route
to it for as long as the run lasts, at a third of the garrison's CPU. Live (run field753, 2026-11-29, and field752 the
day before): the (-2,-2) mineshaft's stairs were cut to step 22 of 113 and stopped over a hollow (backlog/stair-floor-torch.md);
Gus, on "cut the mine" at Mining step 157 of 257, was ordered from y=43 down legs of the stairs to (-25,31,-23) and
the cells beside it - uncut rock - and reported "no route" every 15 s from his first minute (77 CANTCOs in field752,
38 in ten minutes of field753). The profile at commit 1262 (`prof-field753-20261129T232723Z.jfr`, 180 s) put 1952 of
the garrison's 5137 execution samples on Gus's tick against about 190 for each other soldier, nearly all in
`Pathfinder.search` under `Mover.navigate`, and 212 more on the squad thread in `SoldierRunner.cutOff`'s flood for
his "no route". It breaks "A retry changes something" (docs/conventions.md) three ways at once.

The chain, read from the code at 73d0652e:
- `Staircase.share` (~177-203) gives the stairs (tunnel -1) and the main tunnel to the crew's first miner, with
  branches of its own as well; the others get branches only. `Miner.tick` skips every tunnel outside the cutter's share
  (~368), and with the main tunnel uncut a branch miner's tunnel comes from `clearOfTheMain` (~219-230, ~382), which
  skips only branches within `MAIN_CLEAR` of the first uncut stair step and asks `Miner.firstUncut` (~196-210). For a
  branch, that asks only that the stand and the cell over it aren't solid (~204), never that the stairs reach its level.
  Branch 2's stand (-20,-52,-18), 95 blocks under Gus, read open; why (a natural cave, an earlier run's cut) wasn't
  confirmed.
- `Miner.byTheStairs` (~106-128) walks the stairs a leg of `STAIRS_LEG` (12) steps from the nearest one, by geometry
  alone, so past the last cut step and into rock.
- `Miner.unreachable` (~249-262, from `SoldierRunner` ~6748) gives a tunnel up only within 4 across and 4 up of its
  stand, so a "no route" far off is taken for the walk there, forever. The guard is deliberate: a soldier at the surface
  otherwise gave up tunnel after tunnel.
- `SoldierRunner.cutOff` (~4048-4106) shows the drill his CANTCO as Moving because his flood ran to its budget: 21,194
  cells against `CUT_OFF_BUDGET` (20,000), so `below` and `buried` (both `cells < CUT_OFF_BUDGET`) are false whatever
  the goal. The flood isn't all buried either, so `offItsStairs` is false too. `Recovery.stranded` is never true, and
  the squad leader never acts.
- `Mover`'s wide-search wait (~325-338) holds only while one goal persists (`goal.equals(wideFailedGoal)`), and a new goal
  resets `wideFailures` to 1. A leg's goal changes with its order, which nulls the route and replans (~225-229, ~280),
  and the wide search runs at once on a replan that follows a failed plan. So the four goals Gus's legs alternate between
  each get a wide search with no wait, paced only by the order cadence and the no-route throttle (~276). `PlanMemo`
  (~12-25) keeps one answer, the wide search's only, so every change of start or goal misses it.

## Done when
1. A miner is not given a tunnel whose stand is below the last cut step of its stairs. What it does instead is the
   design's to choose, inside the rules already set: for stairs still being cut it waits behind the cutter (Miner
   ~386-415). For stairs stopped for good, the squad waits at the head and says so up the chain (backlog/mining.md,
   "A mineshaft's shaft that is never cut"; backlog/cantco-register.md, operator decision 1).
2. When a miner's share has no tunnel it can reach, the miner says so up the chain once (CANTCO, docs/echelons/tenets.md).
   It does not re-issue the same order. A walk that is still failing on the way to a reachable stand is told apart from
   a stand walled off by uncut stairs, so the surface guard in `unreachable` still holds. The rule for that, and the
   number of tries, are the design's. A waiting branch miner raises no CANTCO of its own: the wait is said once and the
   stairs cutter's CANTCO is the crew's (operator, 2026-11-29).
3. Dropped (operator, 2026-11-29): under 1 no mine order sends a soldier above the break below it (Design, section 6);
   the general flood-budget fault is backlog/long-routes.md's.
4. Built: the wide-search wait counts at a place, goals within 8 blocks in three dimensions (`nav.WideWait`); a goal's
   first wide search there is never held.
5. A row or simulation with the stairs stopped as in field753 puts no soldier's tick over twice the median soldier's
   samples. The live profile can't show it once backlog/stair-floor-torch.md lands, because the stairs won't stop there
   again.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| A branch miner's "no route" CANTCOs to a stand below stopped stairs | `telemetry.sh soldier-cantco` for the mine's crew | 0 a run | 1 run with a mine's stairs stopped | any such CANTCO more than twice running |
| One soldier's tick share of CPU | `sh tools/ops/profile.sh`, execution samples by thread | the most within 2x the median soldier's | the next profile | over 3x |

## Proven
1. not proven: rows to write first, with today's answers (a stuck soldier is a `StuckEvalsTest` case,
   docs/architecture.md): a `MinerTest` row beside its `byTheStairs` tests (~776) - stairs cut to step 22 over an
   unfloorable step 23, branch 2's stand open far below, crew of four, the last cutter at the cut stairs' bottom:
   today ordered the 12-step leg and CANTCO forever; and a `StuckEvalsTest` case (`knownFailure`) - Gus at
   (-24.5, 43, -22.5), goal (-25, 31, -23). A squad simulation of a stopped mine with a branch crew fits too.
2. not proven: rows in `MinerTest` and `StairsWalkTest` (Design, section 4b), each with today's answer first.
3. dropped.
4. proven: `WideWaitTest` (16 rows, red then green on each rule they pin) and
   `WideSearchBackoffTest.aSoldierSentFourWaysToOneSealedPlaceWaitsLongerBetweenWideSearches` (120 wide searches in 2400
   ticks before, 5 after, each of the four ways searched wide once).
5. not proven: the row or simulation of 1, its soldiers' tick cost measured.

## Notes
Done-when items 1 to 3 change which tunnel a soldier works, and `crewBlocked` (Miner ~326-333) is the crew's one set.
That is shared state, so it is `designer`'s first (CLAUDE.md, "Delegating"). Item 4 is the soldier's own retry and can
land on its own, ahead of the rest. With backlog/stair-floor-torch.md landed, the stairs in this run would have gone on.
The branch rule is still needed for stairs that stop for good (water, lava, a hollow no block bridges).

The two items on this same mineshaft disagree, and the design should take the later ruling.
backlog/cantco-register.md's operator decision 1 (2026-11-28) closes a shaft only when it is FLOODED; a HOLLOW leaves it
open and the squad waits at the head. backlog/stair-floor-torch.md's Done-when still says to pause the mission, "as a
flooded step does".

Not confirmed live: why branch 2's stand read open (a block read of (-20,-52,-18) and its column says), and what moved
Gus between y=43 and y=53 at 23:27 (`[Loop]` "no task <-> cut the mine", orders to the head (-26,65,-24)).

### Design
Read from the code at 28df1814. Paths: `bot/` is `bot/src/main/java/io/github/jayessdeesea/minecraft/bot/`, `app/`
likewise.

#### 1. What is true now, where it differs from Why
- There is no `MoverTest` and no cut-off table: the Mover-level test is `bot/.../WideSearchBackoffTest`; `SoldierRunner.cutOff`
  is private with no rows (`CutOffTest` covers the `CutOff` class only).
- `SoldierRunner.java` is 7340 lines against a cap of 7341 and `RUNNER_FIELDS` only falls: net 0 lines there, no field.
- `crewBlocked` is `SoldierRunner.levelsBlocked` (~3499), a set per `head/bottom`, passed at ~6754 and also written by the
  danger-area check (~4702). It only grows and is lost at restart.
- Only a stairs cut returns `Progress.Stopped` (`Miner` ~443, 487, 503), so a `Stopped` in `stairsProgress` is always
  "this level's stairs stopped"; no words need reading.
- Every tunnel cut stands at the level's bottom (`Staircase.cuts()`): in unopened rock the stand-open test already holds
  branches back. The hole is a stand that reads open with the stairs not joined to it; the kept branch (~373-378)
  bypasses the main-tunnel check the same way.
- A crew is per level, two to a level (`mineCrew`, `CUTTERS_A_LEVEL`). Place 0 has the stairs, main tunnel and odd
  branches; place 1 the even ones ("branch 2"). Two levels on one head each have a place 0 cutting the same steps.
- The wait branch (~386-415) leaves `standingTunnel` at the last cut's tunnel, so a wait stand with no route for 200
  ticks, the miner within 4 of it, gives that tunnel up for the whole crew (`unreachable` ~254-257).
- `Mover` compares orders by identity (~225) and the runner sends a new `Order.MoveTo` every squad cycle, so `route` is
  nulled each cycle and the no-route throttle never holds across cycles (section 12).

#### 2. The rules this builds
- **R1 (Done-when 1).** A miner above the first uncut step of its stairs is given no tunnel cut; it waits as one whose
  roots aren't reached does (inside `Miner`'s wait rule and the tenets' "a share once given is held"). One already below
  the break keeps its branch (decision 3).
- **R2 (Done-when 2).** Whether the stairs wall a stand off is told by the world (`Staircase.stepsCut`), with no tries. A
  "no route" beside a stand still gives the tunnel up after `UNREACHABLE_TICKS`; one far off stays the walk's. The wait
  is said once per reason (`waitSaid`), and a wait holds no tunnel.
- **R3 (Done-when 1, stopped stairs).** With the level's stairs cutter `Stopped`, the walled-off crew waits on the
  stairs' top steps, a step each; the stop goes up as the cutter's CANTCO, as today (mining.md's "the squad waits at the
  head"; cantco-register decision 1). Decisions 1 and 2.
- **R4 (Done-when 4).** The wide-search wait counts failures at one place - goals within 8 blocks in three dimensions of
  the first that failed - not at one goal; a goal's first wide search is never held ("A retry changes something", rung 1).

#### 3. Types and state
| Piece | Home | Holds | Owner, life |
|---|---|---|---|
| `WideWait(Goal place, int failedAt, int failures)` | new `bot/nav/WideWait.java` | where a wide search last failed, when, how many running | one `Mover` field, tick loop only; replaces `wideFailedGoal`, `wideFailedAt`, `wideFailures` |
| `StairsWalk.Way { THROUGH, BEHIND_THE_CUTTER, AT_THE_HEAD }` | new `bot/supply/StairsWalk.java` | what a miner does about the stairs between it and its tunnels | a value, per tick |
| `StairsWalk`, pure statics | same | `byTheStairs`, `nearestStep`, `stepDistance`, `STAIRS_LEG`, `ON_THE_STAIRS` moved from `Miner`; new `way`, `atTheHead`, `stopOf` | no state |
| `Optional<Miner.Progress.Stopped> stairsStop`, new last argument of `Miner.tick` | `Miner.java` | the level's stairs stop as its cutter last reported it | read each tick from `stairsProgress`; nothing stored |

`crewBlocked` is not extended: it is "tunnels given up for good", and a stairs stop can clear. Nothing new survives a
restart, and nothing needs to. `Miner.java` is 988 of 1000: the move to `StairsWalk` takes about 45 lines out, the
behaviour adds about 15; new pure code goes in `StairsWalk`.

#### 4. Pure decisions and their rows
**4a. `WideWait`** (`WideWaitTest`, new)
- `near(a, b)`: both set and `sqrt(dx²+dy²+dz²) <= NEAR` (8, `Mover.RETASK_DISTANCE`'s value), centre to centre.
- `holds(goal, tick)`: `goal` has itself failed wide at this place `&& tick - failedAt < min(1600, 100 << min(4, max(0,
  failures - 1)))`. Revised after review round 1: a goal's first wide search is never held, so a stand a block from a
  sealed one is still searched wide before a trade gives it up (Farmer, Clearer and Miner pass a cell or tunnel over on
  its "no route").
- `failed(goal, tick)`: near gives `(place, tick, failures + 1)` and the goal kept among the place's failed goals (a
  bounded list); otherwise `(goal, tick, 1)`, the list afresh. `found()`: count to 0. `near` holds for equal goals too.
- The anchor is the first goal that failed, so a goal drifting with a point man leaves the place and starts again.

| # | Sequence (G fails wide at tick 0) | Today | After |
|---|---|---|---|
| 0 | a goal never failed at the place | searched unless the last failed | searched wide at once, whatever the count |
| 1 | G asked at 50 | held | held |
| 2 | G fails five times | waits 100, 200, 400, 800, 1600, then 1600 | the same |
| 3 | G+(1,0,1) asked at 20 | searched at once, count 1 | searched at once (never failed); failing, count 2 at G |
| 4 | G, G+(1,0,0), G+(0,-1,1), G+(0,1,0) in turn, 20 ticks apart | a wide search for each new goal | wide at 0, 20, 40, 60, 860, 2460 |
| 5 | G+(0,-12,0) | at once | at once, count 1, anchor moves |
| 6 | G+(9,0,0) | at once | at once |
| 7 | G+(5,5,5): 7.1 across, 8.7 in 3D | at once | at once |
| 8 | G fails three times, `found()`, G+3 fails | count 1 at G | a new place at G+3, count 1 |
| 9 | G, G+3, G+6, G+9 along x | each at once | each at once; G+3, G+6 count at G (3); G+9 a new place |
| 10 | G at tolerance 0.3, then at 1.5 | at once | at once (another goal), counting at G |

Mover-level row in `WideSearchBackoffTest`: `aSoldierSentFourWaysToOneSealedPlaceWaitsLongerBetweenWideSearches` - the
sealed box, four goals inside it, a new order every 20 ticks for 2400 ticks; today about one wide search per new goal (120),
after 5, each way once.

**4b. `StairsWalk.way(Staircase stairs, int stepsCut, Position soldier, boolean stairsStopped)`** (`StairsWalkTest`)
- `stepsCut >= steps()` gives THROUGH; `soldier.y() <= step(stepsCut).y()` gives THROUGH (below the break, with its work);
  otherwise AT_THE_HEAD when stopped, else BEHIND_THE_CUTTER.
- `atTheHead(stairs, stepsCut, place)`: the centre of `step(place - 1)` when `1 <= place <= stepsCut`, else the head's.
- `stopOf(crew, progress)`: the place-0 cutter's progress if `Stopped`, else empty.

| # | Steps cut of 113 | Miner | Stairs cutter | Today | After |
|---|---|---|---|---|---|
| 1 | 113 | anywhere | - | tunnels given | THROUGH |
| 2 | 22 | on step 22, branch stand open below | Working | a leg to step 34, "no route" for ever | BEHIND_THE_CUTTER |
| 3 | 22 | on step 22 | Stopped | as 2 | AT_THE_HEAD: `step(place - 1)` |
| 4 | 22 | on the surface | Working | the head, then legs into rock | BEHIND_THE_CUTTER |
| 5 | 22 | at the level's bottom | either | its branch | THROUGH |
| 6 | 22, stands solid | on the stairs | Working | waits behind | the same |
| 7 | 0 | at the head | Working | waits at the head | the same |
| 8 | 22 | the stairs cutter | - | cuts step 23 | the same |
| 9 | 22 | above the break, a branch kept | Working | kept branch | not kept; row 2 |
| 10 | 22 | in the wait, within 4 of a wait stand with no route 200 ticks | - | its last tunnel given up for the crew | none given up |

- `MinerTest.aBranchMinerIsntSentPastStairsThatStopShortOfItsBranch`, beside the `byTheStairs` tests: steps 0-21 open,
  a cave under step 22 nothing bridges, the main tunnel's cells and branch 2's stand open; place 1 on step 21. Today
  `standAt()` is step 33's centre for good; after, step 19's, `Working(0, n)`; with a stop passed, step 0's.
- `StuckEvalsTest` case `stuck/stopped-stairs-gus-field753.json`: Gus at (-24.5, 43, -22.5), goal (-25, 31, -23),
  `knownFailure`. This fix does not flip it: the harness replays a walk to the goal, and the right answer is never being
  sent; blocked on the harness as cave-eli-field552 is.
- `MineSimulationTest.aBranchCrewAboveStairsThatStopShortWaitsOnThem`: a void under step k nothing bridges, an open
  pocket at the level's bottom; four with pickaxes on MINE, 10 sim minutes. Today the place-1 cutter is ordered below
  step k and reports "no route" over and over; after, none from any soldier, and place 1 stands above step k.

#### 5. The shell
| File | Now | After | Net |
|---|---|---|---|
| `Mover` ~150-178 | three fields, two constants | `WideWait wideWait`; constants move to `WideWait` | ~-6 |
| `Mover` ~325-340 | `goal.equals(wideFailedGoal) && ...`, three assignments | `wideWait.holds(...)`, `wideWait.found()` / `failed(...)` | ~-3 |
| `Miner` ~97-150 | `byTheStairs` and helpers | `StairsWalk.byTheStairs` | ~-45 |
| `Miner` ~326 | seven-argument `tick` | delegates to an eight-argument one with `Optional.empty()` | +8 |
| `Miner` ~365-378 | `skipped`, the kept branch | `way`; not THROUGH puts every tunnel 0 and up in `skipped`; kept branch only when THROUGH | +4 |
| `Miner` ~386-405 | the wait | gains `way != THROUGH`; `atTheHead` when AT_THE_HEAD; `why` names the stop; `standingTunnel` cleared | +4 |
| `SoldierRunner` ~6755 | `... newKeySet()));` | `..., StairsWalk.stopOf(mineCrew(stairs), stairsProgress));` on the same line | 0 |

`Miner.tick` is synchronized on the soldier's tick; `stairsProgress` is a `ConcurrentHashMap`, read one tick stale at
most. The report chain and the order path to the wait stand are unchanged.

#### 6. Done-when 3: dropped
With R1 nothing in the mine's orders sends a soldier above the break below it: the miner's stand, `nightPlace` (capped
at the steps cut), `rest` (the landing only when `landingCut`). The general fault - a flood at `CUT_OFF_BUDGET` reads
any "no route" as Moving - goes to backlog/long-routes.md (decision 4).

#### 7. Done-when 4: commit 1, landable alone
`WideWait`, `Mover`, tests only. The cheap search, the no-route throttle, legs, `wideGoal` and `PlanMemo` are unchanged;
the only change is for a goal unequal to, but within 8 in 3D of, the place a wide search last failed for.

#### 8. Done-when 5: the measure
`bot`-level `BranchPastStoppedStairsTest.noMinerOfAStoppedMineSearchesMoreThanTwiceAnother`: the `MinerTest` row's
world; the stairs cutter and the place-1 miner, each a `Miner` and a `DeterministicSoldier` over a `WorldView` counting
`isSolid` looks (`WideSearchBackoffTest`'s measure); each tick `miner.tick`, `standAt()` sent as a `MoveTo`, `unreachable`
fed as the shell does; five minutes. Assert the most looks are at most twice the least, plus a floor of one wide
search's looks. Commit 1 alone doesn't flip it; R1 does.

#### 9. Commits
| # | What | Kind | Rows |
|---|---|---|---|
| 1 | `WideWait`, `Mover`, `WideWaitTest`, the four-ways row (today's answer first); capabilities.md | behaviour | 4a 3, 4, 9, 10; the four-ways row |
| 2 | rows at today's answers: the `MinerTest` row, the looks row, the stuck case, the sim scenario | tests only | - |
| 3 | `byTheStairs` and helpers to `StairsWalk`; their tests to `StairsWalkTest` | refactor | none |
| 4 | R1-R3: `way`, `atTheHead`, `stopOf`; `Miner`'s gate and wait; `SoldierRunner` ~6755; docs | behaviour | 4b 2, 3, 4, 9, 10; the `MinerTest` row, the looks row and the sim flip |

Risks: commit 1 - a soldier following a moving point man inside 8 blocks of a failed place waits up to 80 s for a wide
search it used to get at once. Commit 4 - every mine sim (the wait branch is on their path); a crew above stairs a block
fell into waits until the cutter clears it.

#### 10. Docs, as text to approve
- docs/echelons/soldier/capabilities.md: "isn't made again for that place - a goal within 8 blocks of it, height counted -
  for 5 seconds, doubled at each failure running to 80 (`nav.WideWait`); the cheap search still runs at each replan".
- docs/echelons/soldier/routines.md, row 14: "A cutter above a step of its stairs not yet cut is sent to no tunnel: it
  waits on the stairs behind the cut, or on their top steps once the stairs have stopped (`StairsWalk.way`)."
- backlog/mining.md, "A stair that can't be cut says so up the chain": "Built: its crew is sent to no tunnel below the
  stop and waits on the stairs' top steps (`StairsWalk.way`). Left: the squad's own CANTCO to the platoon leader
  (backlog/cantco-register.md, decision 1)."
- backlog/stair-floor-torch.md, Done-when 4: "A stairs stop that can't be floored does not pause the mission: the squad
  waits at the head and the stop reaches the platoon leader as the squad's CANTCO (backlog/cantco-register.md, decision
  1, 2026-11-28). Only water or lava closes a shaft. The stop is told by a typed reason, not a string match." Its third
  item's "ends PAUSED with the reason said" becomes "the squad at the head and the reason said" (decision 5).
- backlog/long-routes.md: "A flood that runs out of budget reads 'no route' as moving, whatever the goal" - `cutOff`'s
  `below` and `buried` want a flood under `CUT_OFF_BUDGET`; past it `CutOff`'s ten minutes are never read; rows first.

#### 11. The seam with cantco-register and stair-floor-torch
Until `MineStop` exists, "stairs stopped" is the place-0 cutter's `stairsProgress` being `Stopped`, in
`StairsWalk.stopOf`. When `Stopped(MineStop kind, ...)` lands, `stopOf` and `way` are unchanged: every kind puts the crew
at the head, and `kind.closes()` is cantco-register's, read where the runner pauses a mine. Still cantco-register's: the
squad's CANTCO to the platoon leader, and the police call to a soldier held at the head.

#### 12. Found, not in this change
- `Mover` compares orders by identity; an equal order re-sent each cycle replans and voids the no-route throttle. A row
  in `WideSearchBackoffTest`, then `equals`.
- Two levels' crews wait on the same steps, since place is per level.
- `WideWait`'s limits, each no worse than before it (review round 2): more than 8 goals in rotation at one place, or
  goals never `equals` (jitter), are never held; a goal that failed wide once for a passing reason waits at the place's
  count. The field's profile says whether any matters.

## Questions
1. Where the walled-off crew waits once the stairs have stopped: (a) on the stairs' top steps, a step each by place,
   read from the cutter's `Stopped`; (b) behind the stop, as for stairs still being cut, "at the head" left to
   cantco-register; (c) the head itself, all on one cell. Recommend (a). `returns-to: build`. answer: (a), top steps (operator, 2026-11-29).
2. Whether a waiting branch miner raises its own CANTCO: (a) yes, the stop's reason (Done-when 2 as written) - until the
   police-call row lands each is handed a step every minute; (b) no: it waits, said once in the log, and the stairs
   cutter's CANTCO is the crew's. Recommend (b) now. `returns-to: build`. answer: (b), the cutter's only (operator, 2026-11-29).
3. R1 for a miner already below the break: (a) it keeps its branch; (b) it is taken off too. Recommend (a).
   `returns-to: build`. answer: (a), keeps its branch (operator, 2026-11-29).
4. Done-when 3 struck (Design, section 6), the general case written into long-routes.md: yes or no. Recommend yes.
   `returns-to: build`. answer: yes, struck (operator, 2026-11-29).
5. stair-floor-torch's Done-when reworded as in Design, section 10: yes or no. Recommend yes. `returns-to: build`. answer: not approved - left unselected
   (operator, 2026-11-29); stair-floor-torch.md stays as written.

## History
- 2026-11-29 found by the profile due since commit 1248, taken at 1262; traced by `field-tracer` the same day.
- 2026-11-29 taken up on claude/vigilant-mcclintock-f5a53e; designed by `designer` from 28df1814; five questions to the
  operator; Done-when 4 built first, apart.
- 2026-11-29 the operator answered questions 1-5; Done-when 4 (commit 1 of the design) submitted, Done-when 3 struck.
