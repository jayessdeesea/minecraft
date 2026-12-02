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
3. **A sim asserts an outcome.** `FarmDutiesSimulationTest` asserts DUTY wording and report
   strings, and `FoodSimulationTest` counts "no ground to farm" lines. Each assertion is moved to the
   world or the registers where those can show it.
4. **The repeats folded.**
   - `FoodSimulationTest`'s two farm-growth cases leave the rule to `FarmPlanTest`, except the three-pond case, which
     moves there.
   - `FarmMissionSimulationTest`'s five "its N steps, each DONE" blocks become one helper.
   - The four `hungrySquadFarms` cases become one parameterised test.
5. **Found across the suite (2026-12-01)**, each a fold:
   - A contact is judged four ways - `ContactEvalTest`'s pinned rows, the `Battle` matrices' outcomes,
     `DeterministicSoldierCombatTest`'s behaviour, `RecordedContactTest` on recorded ground - with no rule that one
     is the truth and the rest are checked against it. The contact table is (docs/conventions.md, "A contact met
     live is a row first"); the matrices' outcomes become its rows' evidence.
   - The five combat matrices are one parameterised runner over their dimensions.
   - The squad leader's scenarios at three levels: `command`'s `DrillSquadLeaderTest`, `app`'s of the same name
     (`SquadLeaderScenarios`), and `SquadLeaderScenarioIT`.
   - The movement eval twice: `MovementEfficiencyTest` (bot, synthetic ground) and `RecordedGroundEfficiencyTest`
     (app, recorded ground), the same method on two world sources - one eval, two sources of ground.
   - `app`'s ad hoc known flags (`MIA_FIELD604_KNOWN`, `BAKER_PULLED_OFF_KNOWN`) beside `KnownFailure`.
6. **The other areas read the same way.** Only farming was read in depth. Each other area of docs/test-map.md is read
   for the same faults, and its fixes added here.

## Done when
1. Every known case, in `bot`'s tests and `app`'s, goes through `KnownFailure`.
2. A soldier-tier test builds its ground through `SyntheticWorld` or a shared fixture, not a `WorldView` of its own.
3. No sim asserts a log line where the world or a register can show the outcome.

## In the field
none: test code only; the verify shows it.

## Notes
- Item 1 is behaviour-preserving and one refactor pass's extraction (docs/conventions.md, "Refactor every
  sixteenth commit, between profiles").
- The two simulators' shared facts about the server, and checking them against the real one, are
  backlog/simulator-fidelity.md's (item 7), not this item's.

## Questions
1. Should the verify run `python -I tools/ops/test-map.py --check`, so a test added without regenerating the map fails
   the build? Today nothing does, and the map drifts until someone regenerates it. Options: in `tools/ops/verify.sh`
   (Python becomes a requirement of every verify); in the landing queue's checks only; or left to each refactor pass.
   Recommendation: the verify, as the map is cheap to build and a stale one misleads the next test's author.
   `returns-to: build`. answer:

## History
- 2026-11-27 agreed (the operator: map the tests, then fix what the map shows); 32f18ada landed the map and this item.
- 2026-11-27 86afb97e landed: the soldier's constants below it, the movement and combat cycle broken.
- 2026-11-28 f2e50c06 landed: `SimSquad`, one builder for the squad sims.
- 2026-11-28 7ba2b820 landed: a player's body measures read from `BodyMeasures`; what's left of it is
  backlog/one-home.md A4 and A5.
- 2026-11-28 a7f01936 landed: `KnownFailure` for `app`'s evals.
- 2026-11-29 the map regenerated on main; the stream that took the four items above retired, items 1-5 left ready.
