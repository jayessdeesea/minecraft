---
status: proposed
priority: P1
---

# A hurt soldier eats over a held routine, and runs and hides from a fight it won't win soon

## Why
Eli (Bravo) died on field758 at about 10:47Z on 2026-12-01 to a skeleton arrow. He had been at 1.1 health for four
minutes with 61 bread in his pack:
- `Rations.wantsMeal` was true. But a meal starts only when the hands are free (`Hands.tick`), and Hands never
  preempts.
- Armourer held the hands for ten minutes on a walk to the workshop "for bread", and its 60 s give-up didn't fire
  because `toStation` is reset every ~3 s.
- Withdrawal chose RECOVER ("hold, out of contact it eats") because the skeleton was never tracked. So Eli held in
  the archer's line, waiting on a meal the hands blocked.

The rule, from the operator on 2026-12-01 ("yes when hurt, and the enemy will not die quickly, go run and hide at
50% health"):
- A hurt soldier's meal takes the hands from another routine.
- In contact with an enemy that won't die quickly, a soldier at or under 50% health withdraws: it runs and hides
  rather than holding.

This touches shared soldier state (Hands' arbitration, Engagement's withdrawal), so it goes to `designer` first.
That design settles what "hurt" and "won't die quickly" are, read from what the soldier already knows: its health,
the hostile's health and kind, and its own weapon.

## Done when
1. `HandsTest`: RATIONS wanting a meal while ARMOURER walks, health below max with food in the pack. RATIONS takes
   the hands. Today ARMOURER keeps them.
2. `FoodSimulationTest`: health 1.125, food 15, 61 bread, an Armourer errand above a pit. The soldier eats within
   about 5 s. Today there is no EAT in 2 minutes.
3. A contact row: a soldier at or under 50% health against an enemy it won't kill soon withdraws out of the line.
   Eli's case is one: no weapon, no armour, health 1.125, an unseen skeleton overhead, a pit. Today's answer is
   COVER_UNARMED or RECOVER in the line.
4. Armourer doesn't ask for bread with a pack full of it, and its give-up fires on a walk that never arrives.
