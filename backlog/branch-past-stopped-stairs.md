---
status: ready
priority: P1
depends-on: []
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
   number of tries, are the design's.
3. A soldier sent below its stairs' last cut step is no longer shown to the drill as moving because its flood hit the
   budget. It is shown as the report the design names, and that report must not start the drill that lays a stair up
   through a mine's rock (`SoldierRunner` ~4087-4090). If done-when 1 makes this case impossible, this item is dropped.
4. The wide-search wait grows across goals near one another, not only for one goal. "Near" counts height as well as
   distance across: `RETASK_DISTANCE` is horizontal, and a shaft's legs differ in y. A soldier sent four ways to the
   same unreachable place waits 5, 10, 20, 40 and 80 s between wide searches (`100 << min(4, n-1)` ticks, capped at
   `WIDE_RETRY_MOST_TICKS`). The cheap search still runs on each replan.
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
2-4. not proven: rows in `MinerTest`, `SoldierRunner`'s cut-off table and `MoverTest`, each with today's answer first.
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

## History
- 2026-11-29 found by the profile due since commit 1248, taken at 1262; traced by `field-tracer` the same day.
