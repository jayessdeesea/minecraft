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
