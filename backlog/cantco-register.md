---
status: landed
priority: P1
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
