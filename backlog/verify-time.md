---
status: ready
priority: P1
---

# The verify's time: a budget by test, and the simulations that prove the same thing twice

## Why
A commit's verify takes 38 to 59 minutes (the last five passes on 2026-11-28: 38.3, 58.6, 49.8, 51.7, 44.4), and it
grows with every simulation added (operator, 2026-11-23: are duplicate tests increasing the test time?). In the
49.8-minute pass `app` was 44.9 minutes and `FarmMissionSimulationTest` 40.7 of them, everything before `app`'s tests
4.9: splitting that class shortens every verify. The time isn't spread: of 222 suites and 1,935 tests summing to about
4,570 s, eleven slow simulation classes are 90% - `FarmMissionSimulationTest` alone 1,081 s for 8 tests (135 s each),
then `TaskOrganisationSimulationTest` 612 s, `FlattenTopsSimulationTest` 441 s, `CampLightSimulationTest` 343 s,
`WallSimulationTest` 341 s, `MineSimulationTest` 307 s, `KeepSimulationTest` 270 s, `FoodSimulationTest` 205 s,
`CombatConditionMatrixTest` 184 s, `SquadSimulationTest` 175 s, `FarmDutiesSimulationTest` 166 s. The other 1,800
tests are under a tenth. So the cost isn't tests duplicated word for word; it's one behaviour proved at two levels - a
mission simulation runs a flatten, a floor and a template end to end, and the flatten, wall, light and farm-duties
simulations run those phases again - and a mission test that flattens a chunk before reaching the step it's about.

## Done when
- **The verify says where its time went, against the run before.** Built: `tools/ops/hotspots.sh` lists the last
  verify's slowest fifteen and the sum, and `commit.sh` prints them after a landing. Left: each one's change against
  the run before, so growth shows in the commit that caused it.
- **A test's time is capped**, a ratchet in `ArchitectureTest` like the line caps: a simulation over the cap is
  justified or cut down, and a cap only comes down.
- **Each of the eleven slowest classes has been gone through once**: for every test, the one behaviour only it proves
  is named; a test whose behaviour a mission-level test already proves is dropped, or cut to a unit test of the pure
  decision. What was dropped and what it was covered by is said in the commit.
- **A mission test starts where its subject starts**: one about a template's step begins on ground already flat and
  floored (a prepared `SimServer` world), not by flattening for an hour of simulated time.
- The verify is measurably shorter, and the number is in DEVELOPMENT.md where the verify's time is stated.

- **A squad simulation runs at a stated speed.** On a virtual clock with no I/O a simulated minute should cost far
  under a wall second; `aSupplyPointIsFlattenedPavedLitAndItsFirstRowsPutUp` ran at about 13x real time. Each
  simulation's simulated minutes a wall second is printed, and the slowest is the next profile's subject.

## Notes
- **Where a simulation's time goes (Flight Recorder, 2026-12-01):** CPU in repeated world searches, each re-run every
  second for each soldier over ground that hasn't changed - not the H2 registers (2% of samples), logging or the
  simulator. On `FarmMissionSimulationTest.aFloorIsLaidOutOverAPit`, after the equipment ladder's searches were made
  once a material a call (243 s to 217 s alone): `Pathfinder.reachable`'s flood from `SoldierRunner.cutOff` and
  `CampFarm.kept` 15% of samples, `Armourer.tick`'s search 13%, the ladder's remaining searches 10%. The lead: a
  revision the world model counts up on each block change, and those searches kept until it moves.
- Pulled forward (operator, 2026-11-24). On that day's verify: 1,961 tests, 8,234 s summed across the parallel forks;
  `FarmMissionSimulationTest`'s twelve were ten of the fifteen slowest, 225 to 535 s each - every one flattens or
  floors a chunk before its subject. The prepared ground is the first cut.
- Not wanted: a mechanical detector of duplicate tests (same setup, same assertions). These overlap by scenario, not by
  text, and it would find little.
- The stuck evals aren't a cost: `StuckEvalsTest` is 12 s, and `StuckTriageIT` runs by name, outside the suite.
- The timing report and the cap are small and can ride with any commit; the pass over the classes and the prepared
  ground are a session of their own.
