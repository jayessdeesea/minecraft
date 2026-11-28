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
The design, its rows and commit sequence: `C:/mc-state/garrison/design-cantco-register.md` (2026-11-26). Commits 0, 1
and 3 touch only `command`, `bot` and tests; 2 and 4 edit `SoldierRunner` (the dead-well test, the stairs report line,
`register()`'s relief loop) and are sequenced after the parallel-flattens work there lands. `SoldierRunner` net zero.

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
