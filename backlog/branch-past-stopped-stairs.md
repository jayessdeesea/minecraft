---
status: landed
priority: P1
depends-on: []
---

# A branch cut sent past stairs that stop short of it

## Why
A miner whose share is branches only was sent to a branch's stand below where its mineshaft's stairs stopped, and
searched for a route to it for as long as the run lasted: live (run field753, 2026-11-29), Gus at the (-2,-2) mineshaft,
stairs stopped at step 22 of 113 over a hollow, "no route" every 15 s; the profile at commit 1262 put 1952 of the
garrison's 5137 execution samples on his tick against about 190 for each other soldier. Built: the wide-search wait
counts at a place (`nav.WideWait`, docs/echelons/soldier/capabilities.md), and a miner above the first uncut step of its
stairs is given no tunnel under them and waits on the stairs (`bot.supply.StairsWalk`, docs/echelons/soldier/routines.md
row 14, docs/military-doctrine.md section 16). What is left of a stopped shaft is backlog/mining.md's.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| A branch miner's "no route" CANTCOs to a stand below stopped stairs | `telemetry.sh soldier-cantco` for the mine's crew | 0 a run | 1 run with a mine's stairs stopped | any such CANTCO more than twice running |
| One soldier's tick share of CPU | `sh tools/ops/profile.sh`, execution samples by thread | the most within 2x the median soldier's | the next profile | over 3x |

## History
- 2026-11-29 found by the profile due since commit 1248, taken at 1262; traced by `field-tracer` the same day.
- 2026-11-29 taken up on claude/vigilant-mcclintock-f5a53e; designed by `designer` from 28df1814 (the design:
  `git show a4601566:backlog/branch-past-stopped-stairs.md`); the operator answered its five questions:
  the walled-off crew waits on the stairs' top steps; the stairs cutter's CANTCO is the crew's, none of its own; a miner
  below the break keeps its branch; Done-when 3 struck (the flood-budget fault to backlog/long-routes.md);
  stair-floor-torch.md's Done-when not reworded.
- 2026-11-29 Done-when 4 landed (the wide-search wait at a place; review round 1 changed the rule so a goal's first
  wide search is never held).
- 2026-11-30 Done-when 1, 2 and 5 landed (the stairs gate and wait, after two review rounds); moved to landed, waiting on
  the field.
