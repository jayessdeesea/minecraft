---
status: ready
priority: P1
---

# Lava before ground is a drop

## Why
`Body.overDrop` (bot, `Body.java`) looks down `FIGHT_DROP` cells and stops at the first solid or water cell. It never
checks for lava, so air, air, lava, stone reads as a safe 3-block drop. Every fight step that uses the guard trusts
that answer: `Mover.evade`, `stepGuarded`, BACKS_OFF, GETS_CLEAR and cover. Pete (Delta) died that way on field756
at 07:10Z on 2026-12-01, death.attack.lava at (64.6, 32, 48.7). He was evading a creeper and stepped off a ledge at
y=35. The rule, from the operator on 2026-12-01: a soldier does not drop into a hazard. Lava, or any hazard other
than water, reached before ground counts as a drop.

## Done when
1. A new `BodyTest` (added to docs/test-map.md): a row showing `overDrop` over air, air, lava, stone from feet 35 is true. Today's answer is false.
2. `DeterministicSoldierCombatTest`, beside `backingOffAHostileItStopsAtTheEdgeOfADrop`: a creeper behind a soldier
   on a ledge over lava. The soldier stays on the ledge and strikes. Today it falls in. This is the contact row
   AGENTS.md asks for first.
