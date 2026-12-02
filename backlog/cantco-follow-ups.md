---
status: proposed
priority: P2
---

# What the CANTCO register's work found and left

## Why
Found while building backlog/cantco-register.md (landed 2026-11-30) and left out of it, each to be taken up on its own.

## Notes
Reliefs (`SquadState.relieved`, docs/military-doctrine.md section 4):
- Camp upkeep asks no relief gate: `campUpkeep`'s `groundwork` hands a relieved soldier the camp's dig or fill back the
  same cycle, so the commonest relief takes no one off; its row repeats on the ladder.
- The ground-work gate names a farmer's fill "fill the camp's ground" (`SiteGeometry.groundTask`) where the register
  names it "lay the farm's ground", so a relieved layer is never held off. The fix - one home for the fill's name, read
  by the register and the gate - takes layers off the template's ground for 5-40 min: its own commit, behind a
  `FarmMissionSimulationTest` run (operator, 2026-11-30).
- Past the wall line with the camp at full radius only the soldier's own share done ends a run (recorded, operator
  2026-11-30; `SquadStateTest.pastTheWallLineAtFullRadiusOnlyTheSoldiersOwnShareEndsItsRun`). The fix if wanted: a
  whole-dig measure, rings and all, in the key.
- A done-on-leaving (a soldier moving off a task that measures 0) doesn't end its run: `relieve` sees only open
  taskings.
- Relief waits are unsalted, so soldiers relieved on one cycle come back in step, against conventions.md's retry rung 1.
- Run keys from earlier rounds are never pruned (bounded by reliefs, cleared by a deploy).
- A brief 0 in a measure ends every run on that task.
- `SquadStateTest` writes `CAMP_RADIUS` as 24: the constant is private to `SoldierRunner`.
- Any relief off "dig the keep" sends a soldier to work that changes the farm next door
  (`FarmMissionSimulationTest.aTreeFarmBuiltBesideAFarmLeavesTheFarmAsItWas` under a held build): a tracer's.

The register and requests:
- A CANTCO first seen on the cycle its task ends done by the soldier moving off is filed on the next task (report lag;
  predates the register's fix).
- `PoliceCall` hands a step to a soldier whose order holds it at the stairs (`busy` is `ground.containsKey` only): never
  dug, passed over for ten minutes. A row in `PoliceCallTest`, then a fix.
- "dig the camp's ground" names a police step and a recovery stair: a named-work fault.
- "cut the mine" is a string in the register, the report gate and the sims: one constant.
- `Report.Cantco` with its work as a type: backlog/one-home.md A2.
- Whether a `noneFree` CANTCO should free the squad's step - the operator's question.
- Whether `Miner.bridged` is cleared when a paused mission is resumed - not read.

Seen in field758 (2026-12-01), not this item's:
- Phantom contacts at the stair head: Alice of Alpha 390 `contact begun` (OVERHEAD, FIGHTS) over 5.5 h, hurt 37 times,
  each contact taking her off the cut and making a new tasking.
- The wheat farm at chunk (1,3) reads drifted every 5 min with the same Work (dig 2, till 2, sow 2) and is DONE again in
  about a minute (`TemplateDrift.drifted`): two cells never put right, or crops misread. A tracer's.
- A soldier whose last report before death or a disconnect is a contact or a CANTCO keeps its CANTCO request open while
  absent: an alarm, an open line each dawn, and on its return an answer credited to the squad leader or a settle
  (`SoldierRequests` keeps `cantcoOrders` for soldiers missing from the SITREP).
- The Mover's no-route CANTCO with a tick-level `Moving` between two sends of the same text is re-stamped with the
  tasking held at the second (`Reported.Kept.next` moves at tick rate, the register samples a cycle): carried into a new
  tasking, it is filed there. With decision 27's varying text, A2's typed CANTCO is the home.
