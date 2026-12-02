---
status: ready
priority: P1
---

# By night a torch-carrier leaves its step to light the stairs, then goes back

## Why
At dusk Delta's MINE task does two things in `SoldierRunner` that contradict each other:
- It gives the two torch-carriers the stair's `lights()` as "light the ground", whatever the time of day.
- By night it gives a non-cutter with a pickaxe no errand and orders it to its own step (`nightPlace`), held to about 0.6 blocks.

So Lamplighter waits for the soldier at a light cell it is never sent to. It reports "it didn't come" and CANTCOs 4
to 10 times. The stair branch also never checks `relieved`; only the SECURE branch does. So the stalled tasking is
never taken off, and it stalls again until dawn. On field756, Delta was 23 taskings overdue and placed only 4+1
torches. Pete died coming off this work.

The rule, from the operator on 2026-12-01, option (b): lighting wins. A carrier with a dark light cell on the stairs
leaves its step by night to place the torch, then goes back to its step. The step stays its own while it is away, so
no one else settles there. A stalled stair-lights tasking is relieved the way a SECURE one is.

## Done when
1. `MineSimulationTest.byNightTheStairsLightsAreLit`: a squad on its mine at night with torches and dark light cells.
   Every reachable light cell gets a torch, and each carrier ends back on its own step. Today no light cell gets a
   torch, with repeated stalled and CANTCO.
2. A pure row: a stair-lights tasking stalled past relief is relieved and not given again inside `RELIEVED_MILLIS`.
   Today it is given again at once.
3. On the field, a night on the mine shows no "light the ground" in `telemetry.sh` task-overdue for the squad, and
   its stair lights hold torches by dawn.

## Notes
- One light cell, (198, 12, 42), was 140 blocks out of Delta's mine, which no stair accounts for. Trace why `lights()`
  held it while building this.
