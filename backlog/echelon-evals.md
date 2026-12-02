---
status: ready
priority: P2
depends-on: []
---

# Each echelon's evals: what the soldier, the squad leader and the platoon leader must show, and where

## Why
The operator (2026-12-01) listed what each echelon must be tested for. Most of it has tests (docs/test-map.md); these
have none, or only one at the wrong level. Each goes in at the lowest tier that can show it - a pure table where the
decision is pure, a simulation where the outcome needs the world - and a live failure of any becomes its row first
(docs/conventions.md).

## What's left
**The soldier: the how.**
- Digging out of a mine with its fists, ordered somewhere with no route and no pickaxe: only `RecoveryTest`'s decision
  today; every escape simulation hands it a stone pickaxe.
- Engagement by day and by night, in the same table as weapon, armour, health, hostile and ground
  (`ContactEvalTest`); and hit, then cover, eat and re-engage as one simulated contact - withdraw-and-resume is in
  `CombatConditionMatrixTest`, eating never tied to a contact.
- The hotbar by activity in a simulation - the sword in reach while farming, the hoe while harvesting - measured in the
  time a swap costs (backlog/simulator-fidelity.md, known gaps): `PackTest` holds the rule, nothing its effect.
- CANTCO naming its order: `Report.Cantco` carries a reason and no order id, so the squad leader matches it to a task
  by who sent it. The id goes in the report (backlog/soldier-order.md's order).
- Staying on its order: a soldier given an order does nothing else but fight, flee, eat and recover, and returns to
  it. Today only `TaskOrganisationSimulationTest`'s two cases.

**The squad leader: the who.**
- The split with a soldier stuck in a mine, and the relief of a slow one, as pure tests (backlog/balanced-shares.md).
- Staying on its task: it gives its soldiers only orders that serve the task it was given.

**The platoon leader: the what.**
- Not over-extending (operator, 2026-12-01: an airhead with no inventory doesn't work all night building a massive
  base): with fewer than three days of rations a soldier or a soldier without a
  weapon, it gives only subsistence and arming work - no flatten, no new site. `DrillPlatoonLeader` reads neither
  today (`receiveStockpile` and `receiveDayWork` are no-ops). The gate itself is backlog/sites.md's.
- Work carried across days and squads (backlog/chunk-features.md).

## Done when
1. Each line above has a test at its tier, failing for today's reason where today is wrong, with `KnownFailure` while
   it does.

## Notes
- "Limited autonomy" (soldiers the how, squad leaders the who, neither off its mission) is the operator's still to
  shape; the "staying on" rows pin what the force does today so a change to it shows.
- Coordinated combat (the squad leader setting Alice on the zombie, Bob on the creeper) is later, not here.
