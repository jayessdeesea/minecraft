---
status: proposed
priority: P1
depends-on: []
---

# A squad's shares end together: the deal priced by each soldier's own time

## Why
The operator (2026-12-01): when a squad works a job together - a flatten, a wheat harvest, a tree farm - its soldiers
should finish at about the same time. If they don't, the world isn't modelled right: reach, break times or travel
times are wrong. Today:
- `command.LevelPlan` cuts a level into disjoint rectangles near-equal in a per-column cost
  (`SoldierRunner.columnTicks`), and matches builders to them nearest first. The cost is the column's, not the
  soldier's: its tool, its reach and its walk to the share don't enter.
- Wheat and tree-farm cells are dealt by `Tasking.strip` and `WoodDuties.strips`: equal strips, no cost at all.
- A soldier slow on its share is found by `SiteGeometry.dueMillis` (a timeout of blocks x 6 s) and its share handed on
  inline in `SoldierRunner` (~2697-2790), with no test of its own.
- Nothing estimates a soldier's finish time before the deal, so nothing measures how far apart they finished.

## Done when
1. One pure estimate: a soldier's time for a share, from its position, its tools, the share's blocks (each break time
   from backlog/simulator-fidelity.md's tables), its reach and its walk (rates from the same tables).
2. `LevelPlan`, and the farm and wood deals, cut by that estimate per soldier; a soldier stuck in a mine is dealt
   nothing and the rest share the level.
3. Relief - a slow share split or handed on, a newcomer given half - is a pure function beside the deal, tested
   without `SimServer`, and called from the runner.
4. Each squad simulation of shared work reports the spread of its soldiers' finish times against the estimate; a
   spread over a stated bound fails it, and a live spread over the bound is an `[Outcome]` line.
5. A squad simulation in which one soldier holds a wooden pickaxe and the rest stone ends with all four within the
   bound.

## Notes
- Which ground a squad works and how it is split is shared state: `designer` first (CLAUDE.md, "Design before
  build").
- The bound is first set from the simulations, then from the field once backlog/simulator-fidelity.md's tables hold
  the live rates.
