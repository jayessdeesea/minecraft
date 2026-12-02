---
status: landed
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

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| Deaths in lava after a fall | `telemetry.sh deaths run=<run>`: key death.attack.lava with `fell` set | 0 | 2 days | never: a death it doesn't stop is a new row, not a revert |
| Creeper deaths | `telemetry.sh deaths run=<run>`: key death.attack.explosion.player | no more a day than the two days before | 2 days | more than twice the two days before, soldiers held on ledges |

## Proven
1. proven: BodyTest.overDrop, Pete's row (air, air, lava, stone) true, beside lava under the feet, lava beside water in
   a row and lava off the centre before its stone; a waterlogged block still reads as water
   (BlockClassRegistryTest.aDryHazardHoldsNoWater). Its row in docs/test-map.md comes with the map's next docs-only
   regeneration (the map's rule: a stream leaves its generated regions alone).
2. proven: FightAtADropTest.backingOffACreeperItKeepsALedgeOverLava (with the drop row it was put beside, out of DeterministicSoldierCombatTest, which the row would have taken over 1000 lines) - in a passage one wide she keeps the
   ledge and strikes.

## History
- 2026-12-01 the operator's rule, from the dig session; taken up on claude/mystifying-leakey-c11ddc.
- 2026-12-01 the rows landed with today's answers; review round 1 (of the rows and the fix together) found waterlogged
  blocks would have read as a hazard but water, and asked for rows of the two orderings in a row.
- 2026-12-01 the fix landed: `WorldView.isDryHazard` (lava, fire, soul fire, powder snow) before the ground is a drop
  in `Body.overDrop`; review round 2 checked round 1's findings. Moved to landed, waiting on the field.
