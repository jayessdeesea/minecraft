---
status: in-progress
priority: P1
stream: claude/upbeat-saha-fcf7d4
---

# A CANTCO belongs to the work it came from, and a repeated one changes something

## Why
A soldier whose staircase stopped over a hollow the bridge couldn't floor looped for hours: live (run field749,
2026-11-26) Ivy and Kate of Charlie alternated "cut the mine" and "dig the camp's ground" every 1-2 minutes for 11
hours, about 550 CANTCOs each on one reason, with no `[Retry]`, no `[Charlie -> PL] CANTCO` and no change of order.
Built: a stair's stop has a kind (`bot.supply.MineStop`) and only water or lava closes the shaft; a stop that doesn't is
the squad's CANTCO to the platoon leader, the squad waiting at the head (`command.WorkStop`,
docs/echelons/squad-leader/decisions.md); the stop is said only under the mine's tasking (`SoldierState.reportsFor`);
the register files a CANTCO against the task it was raised on (`TaskRegister`, docs/military-doctrine.md section 4); an
order changed while a CANTCO stands answers nothing (`SoldierRequests`); a CANTCO'd step is kept across a restart
(`ObjectiveBook.squadOn`); a CANTCO the world bears out is relieved as a STALLED tasking is, a `relieved` row each,
`[Retry]` at the fourth running (`TaskRegister.relieve`, `SquadState.relieve`, docs/military-doctrine.md section 4). What
was found and not done is backlog/cantco-follow-ups.md.

## Done when (rework, 2026-12-01)
1. A soldier's report is filed only against the tasking it was made under: a CANTCO made under "cut the mine" and
   paired with the next cycle's "dig the camp's ground" files nothing on the dig (`TaskRegisterTest`, the field758 row).
2. A contact report between two CANTCOs of one reason answers nothing: the request stays open and alarms once at its
   deadline (`SoldierRequestsTest.aContactReportBetweenTwoCantcosOfOneReasonIsNoAnswer`).
3. A stair's stop belongs to its step (decision 16): returning to the step with the stop unchanged says nothing new and
   wakes no one, and the platoon leader doesn't re-deal a stopped step to the squad it just took off it.
4. The field rows below, over a run with a mine's stairs stopped.

## Rework design (designer, 2026-12-01, against 777b786d)

Decided (operator, 2026-12-01), numbering on from decisions 1-15 (`git show 01217e6f:backlog/cantco-register.md`):
16. A stair's stop belongs to its step.
17. A report made under no tasking is filed on none: a new tasking's first CANTCO is filed a cycle later.
18. The stamp is the tasking's id, not its task name.
19. In the register, as in `SoldierRequests`, a contact neither ends nor files a standing CANTCO - one home,
    `command.Progress.passing` - its own commit.
20. A stopped step its squad is taken off is dealt to no squad till its stop ends, the step is given up, or a restart.
21. A takeover by another squad keeps the stop and says nothing.
22. Stops are memory only: after a restart the stop is met again and said once.
23. A stop on an objective that isn't a mission's (the camp's mine) ends when no squad holds it.
24. The register row of a stopped step its squad is moved off goes RELIEVED, as today.
25. A stop is held per squad whose staircase met it (two squads on one mission shaft cut separate levels); the camp's
    mine, one staircase for every squad, keys its stop by step alone, so a squad taking it over says nothing (decision
    21 kept there) (operator, 2026-12-01).
26. The operator's resume of a paused mine is the step taken up afresh: its stops end, and a stop met again is said
    once (operator, 2026-12-01).
27. A CANTCO whose reason text varies each tick (stuck in water, the Mover's "no route from ...") is left to
    backlog/one-home.md A2's typed CANTCO, pinned with today's answer (operator, 2026-12-01).
28. A stair stop said before its soldier holds any tasking (after a restart) is filed on none; the mine's tasking stays
    under way while it stands (operator, 2026-12-01).

The tracer's first row ("mine Cantco; dig Cantco") holds today: Held catches it. What fails is a contact between
(mine Cantco, mine InContact, dig Cantco: the contact cleared Held) and a report made under no tasking (`reportsFor`
reads "none yet" as true). In field758 the guardrail's "one doing that kind of work" branch (`FarmMissions.java:473`)
took Alpha, dealt "Keep the wheat farms", to the reopened farm step (farm steps sort first); back by `movable.getLast()`
(:474) once it was done, the mineshaft's row RELIEVED; `receiveObjective` cleared the stop each return.

### Fix 1: a report filed only on the tasking it was made under
- `command.Reported(SoldierStatus status, Optional<String> tasking)`; `TaskRegister.Assignment(task, report, under,
  left)`. `bot.DeterministicSoldier`'s volatile `task` becomes one volatile `Busy(report, under)`; `task(under, report)`;
  `reported()` reads it once. `SquadState.reported(List<Reported>)` keeps `madeUnder` by soldier for the cycle (squad
  thread), and `detachedFrom` filters both. The soldier's tick writes the stamp with the report; the squad loop takes
  it with the snapshot (`SoldierRunner` ~1373) and passes it through `Assignment`.
- The stamp (redesign after Fix 1's second review, designer 2026-12-01): the report actually sent carries it -
  `DeterministicSoldier.shown(busy, movement)`, the one home of which report is sent - and `command.Reported.Kept.next`
  is the one rule: a passing report neither takes nor breaks a stamp; the same report keeps its stamp, none included;
  any other takes the tasking held. `reported()` stamps the live report. A report made under none keeps none while it
  stands (decision 17).
- `Held` goes. A report is a tasking's own when it isn't a Cantco or `a.under()` is that tasking's id; one not its own
  is judged by the world. The CANTCO's own clock is `Map<String, Long> cantcoSince` by tasking id.
- Decision 19: in `next`, a CANTCO tasking given an InContact report stays as it is but for `best`; `SoldierRequests`
  reads `Progress.passing` too.
- Shell, runner net 0: `observe` returns the tasking it reads; the tick passes its id to `soldier.task`; the stairs gate
  is `SoldierState.reportsFor(under, "cut the mine")`; the snapshot line and the two `Assignment` lines in place.
- Rows (`TaskRegisterTest`, the helper stamping as the shell does): F1 mine Working, mine Cantco(S), mine InContact, dig
  Cantco(S) under the mine - today filed on the dig, after nothing; F2 dig Cantco(S) under no tasking - today filed,
  after not; F3 Cantco twice, InContact, Cantco - today filed twice, `since` reset, after once and standing; F4 as F3,
  relieved `VERIFY_MILLIS` after the first raise (on a dig). Rows 4 and 6 and the first-cycle rows move a cycle;
  `aCantcoRaisedAsItsTaskIsDoneIsntTheNextTasks` pins cycle 3 `under=S-1`.
- Commits: rows with today's answers; `Progress.passing` (refactor); the stamp (F1, F2 flip); contacts pass a CANTCO in
  the register (F3, F4 flip).

### Fix 2: a stair's stop belongs to its step
- `command.WorkStop(on, step, why)` unchanged, keyed by the whole `Objective`. New `app.StepStops`, one per
  `ChainOfCommand`, passed to each `SquadCommand`: `on(step)`, `heard(current, on, word)` (applies `WorkStop.next` to the
  stop held on `on`), `stopped(mission)`, `now()` (a snapshot for the platoon leader), `keep(worked)` (ends stops whose
  step isn't worked). Lock order: `objectiveLock`, then `StepStops`. `SquadCommand.stopped` goes; `receiveObjective`
  no longer clears it.
- `WorkStop.next(heldOnStep, current, on, word)`: the stop held on `on`, not filtered by `current`; a word on a step that
  isn't current changes nothing. `WorkStop.dealt(onStep, standingOnIt)` = no stop, or the squad standing on it.
- `newCantco` wakes on the saying (`stopSaid`), so a return to a stopped step wakes no one; `orders.cantco` and the
  radio fire only on `WorkStop.said`.
- A stop ends with the stairs passing the step (`CutTo > step`), or the step given up (its mission step no longer
  worked; `keep` before `guarded` in `askPlatoonLeader`); a non-mission objective's when no squad holds it.
- `FarmMissions.guarded(..., WorkStops)` checks `dealt` before the movable search: a stopped step only by the standing
  branch. `ChainOfCommand` +2 (977 of 1000); runner 0.
- Rows: `WorkStopTest` row 8 (`next(HELD, WALL, MINE, Stopped)` - today empty, after HELD), row 10 rewritten;
  `SquadCommandTest` - `anotherObjectiveClearsTheStop` becomes `theStopStaysWithItsStep` (back on the mine: Cantco, no
  line, no row), `givenBackAndStoppedAgainIsSaidAgain` 2 -> 1, `newCantco` once across a return, `CutTo(12)` ends it, a
  second `SquadCommand` sharing `StepStops` given the mine reports Cantco at once and says nothing; `FarmMissionsTest`
  G2 (Alpha free, the step stopped and vacated: today Alpha back on it, after no squad, said once), G5 (Charlie free:
  today dealt it, after none), G3/G4 unchanged.
- Commits: rows with today's answers; `StepStops` (flips the WorkStop and SquadCommand rows); `guarded` (flips G2, G5;
  every farm-mission and mine sim).

### Docs with them
docs/military-doctrine.md section 4 (a report filed only on the tasking it was made under; `Progress.passing` cited in
both paragraphs); docs/echelons/squad-leader/decisions.md "Its stairs stopped" (held on its step whoever is on it, till
the stairs pass it or the step is given up; a return says nothing); docs/echelons/platoon-leader/decisions.md (a stopped
step is kept by the squad on it and dealt to no other); `TaskRegister` and `WorkStop` javadocs.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| One CANTCO reason filed against two tasks | `sh tools/ops/soldier.sh <name>` for a soldier whose stairs stop | none | 1 run with a mine's stairs stopped | the field749 loop again: one reason on two tasks, alternating, over an hour |
| The squad's CANTCO on a stopped stair | `[<Squad> -> PL] CANTCO: can't cut the staircase` in the log, once per stop | once a stop | as above | none said for a stop held over an hour |
| Reliefs | `relieved` rows in `force.order_event` (`telemetry.sh soldier-tasks run=<run> unit=<name>`) | rows with reason stalled or cantco, times rising only on the same work | 1 run | a soldier relieved every cycle (a bar not holding) |

## History
- 2026-11-26 traced from field749 (`field-tracer`), designed by `designer` against 1cee93e3; the operator took
  decisions 1-7 on 2026-11-28, 8-13 on 2026-11-29 and 14-15 on 2026-11-30 (the design and every decision:
  `git show 01217e6f:backlog/cantco-register.md`).
- 2026-11-30 landed in nine commits: fc79eed0 (rows with today's answers), 09e42ca6 (a CANTCO filed against its own
  work), 1e89cce0 (an order changed under a standing CANTCO answers nothing), ffe2a33c (MineStop), 529957d6 (the squad's
  CANTCO on a stopped stair), 7a7577ab (the stop said only under the mine's tasking), bcbb91c2 (a CANTCO'd step kept
  across a restart), 01217e6f (`TaskRegister.relieve`), and the commit that moved this item to landed (a CANTCO relieved
  on the STALLED clock, a run of reliefs per run of work). Commit 4 took two designs and five review rounds; decision 14
  dropped "another order ends a run" when 16 h of the store showed squads' orders turning over faster than the 5-minute
  bar. Waiting on the field.
- 2026-12-01 field758 (08b3e020, 5.5 h, `garrison-checker`, two `field-tracer`s): not met. Reliefs hold (10 stalled,
  none every cycle). The stair reason was filed under two tasks (Alice 322 "cut the mine", 12 "dig the camp's ground";
  Carol 336/4): the tick's report is made under the last cycle's tasking (`SoldierState.tasked` is written after
  `register.update`) and paired with the new task, after the Held entry was cleared when the report went Working. The
  squad's CANTCO was said 28 times, one per return to the step: another objective clears `WorkStop`, and the guardrail
  swaps Alpha between the shaft and a farm step reopened every 5 min (the log's radio dedupe showed one line). About 100
  ALARMs: an InContact report under a changed order counts as the CANTCO answered, so each phantom contact raises it
  afresh. Back to work here (operator, 2026-12-01).
- 2026-12-01 decided (operator): 16. A stair's stop belongs to its step, not to the squad's current objective - "Stop
  belongs to the step".
- 2026-12-01 Done when (rework) 2 built: a contact report neither ends nor answers a standing CANTCO
  (`SoldierRequests`). A fight past the 60 s deadline now alarms once, as the rule says. Not yet: a contact as a
  soldier's last report before death leaves its CANTCO open till it respawns (cantco-follow-ups.md); `TaskRegister`'s
  Held still resets on a contact (for rework 1's design).
- 2026-12-01 Done when (rework) 1 built (Fix 1, decisions 17-19, 27-28): each report sent carries the tasking it was
  first sent under (`Reported.Kept`, `DeterministicSoldier.shown`), and the register files it only there; `Held` is
  gone for `cantcoSince`; a contact passes a standing CANTCO in the register as in `SoldierRequests`
  (`Progress.passing`). Two designs and five review rounds. Left: a CANTCO whose text varies (decision 27, A2), and the
  Mover's same no-route text with a tick-level Moving between, re-stamped (cantco-follow-ups.md).
