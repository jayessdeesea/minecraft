---
status: ready
priority: P2
---

# The test suite: the soldier tier's fixtures, the combat matrices' known cells, outcomes not log lines

## Why
[docs/test-map.md](../docs/test-map.md) maps the suite. A read of the farming tests in depth - `FarmerTest`,
`FarmerFixturesTest`, `ChunkFarmTest`, `FarmPlanTest`, `FarmMissionsTest`, `CampFarmTest`,
`FarmDutiesSimulationTest`, `FoodSimulationTest`, `FarmMissionSimulationTest` - found each level mostly asserting what
only it can show. Repeated assertions were about a tenth of the methods. The larger cost is setup: perhaps a third of
the squad sims' lines. A test that is mostly setup is one a smaller model can't change with confidence
(docs/conventions.md, "The measure is whether a smaller model can make the change").

## What's left
1. **The soldier tier's ground through its fixtures.** `FarmerTest` builds about 15 `WorldView`s inline, and
   `FarmPlanTest`, `FarmerFixturesTest`, `CampFarmTest` and `FarmMissionsTest` each have their own. `SyntheticWorld`
   exists for this. The `item(...)`, `soldier(...)`, `world(...)` and `flat(...)` helpers are redefined in 7 to 13
   files each.
2. **`bot`'s combat matrices on the same mechanism.** `CombatMatrixTest`, `CombatPairsMatrixTest`,
   `CombatConditionMatrixTest`, `CombatPairsConditionMatrixTest` and `CombatSquadMatrixTest` each keep their own
   `KNOWN` set and their own check of it. `app`'s `KnownFailure` is the rule's one implementation; it moves where
   `bot`'s tests can reach it (a test-jar, or `bot`'s test sources with `app` reading them), and the five call it.
3. **A sim asserts an outcome.** `FarmDutiesSimulationTest` asserts DUTY wording, "Dana drew WHEAT" and report
   strings, and `FoodSimulationTest` counts `[Register]` and "no ground to farm" lines. Each assertion is moved to the
   world or the registers where those can show it.
4. **The repeats folded.**
   - `FoodSimulationTest`'s two farm-growth cases leave the rule to `FarmPlanTest`, except the three-pond case, which
     moves there.
   - `FarmMissionSimulationTest`'s five "its N steps, each DONE" blocks become one helper.
   - The four `hungrySquadFarms` cases become one parameterised test.
5. **The other areas read the same way.** Only farming was read in depth. Each other area of docs/test-map.md is read
   for the same faults, and its fixes added here.

## Done when
- Every known case, in `bot`'s tests and `app`'s, goes through `KnownFailure`.

## Notes
- Item 1 is behaviour-preserving and one refactor pass's extraction (docs/conventions.md, "Refactor every
  sixteenth commit, between profiles").
- The two simulators' shared facts about the server, and checking them against the real one, are
  backlog/simulator-fidelity.md's (item 7), not this item's.
