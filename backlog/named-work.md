---
status: ready
priority: P1
---

# Named work, not "the" ground: each squad works its own mission's flatten at the same time

## Why
Each squad should be able to work an independent flatten at the same time (operator, 2026-11-23). Today one flatten is
worked at a time, whatever the squads free: live (field701), a tree farm's flatten had one squad on it, and a second
tree farm, a supply point and a mineshaft waited behind it. The rule isn't a choice of the missions' - `FarmMissions.worked`
skips a second flatten because there is one ground to flatten in the whole garrison:
- `ChainOfCommand.flatten()` is one `Flatten` - the first flattening mission's, else the configured site; a squad's own
  is `FarmMissions.flatten(objective)` (`SoldierRunner.flatten(squad)`), which has one answer while one flatten is worked.
- `SoldierRunner.flattenWorks` is a map of grounds to `FlattenWork` (the ground's state; `keepState` holds the platoon's
  wood party and each builder's fights) with one entry, re-keyed to the ground asked: one level plan and its boxes (`FlattenWork.Plan`), one set of hands and
  where each works, one depot and workshop and chest row, one foreman, one pace and run, one haul road, one table of
  column tops. Every squad on a `Keep` task is a share of that one ground ("the keep: 572 blocks to dig ... in its
  share x=4..43").
Since 2026-11-23 a squad with no step of its own joins the one flatten under way (`FarmMissions.atTheFarms`): more
hands, still one ground.

**The abstraction is what's wrong** (operator, 2026-11-23: there may be an objective to flatten something, but there
is no global "what are we flattening"; everything is named - docs/conventions.md, "Work is named"). The same shape, one
field for "the" thing where the force has many, in `SoldierRunner` and `ChainOfCommand`: the ground to flatten
(`flatten`, `flattenWorks`, `keepLevel`); the camp's mine and the keep's (`campStairs`, `campMine`, `campMineSite`,
`keepMine` - a mineshaft mission near the camp was taken for the camp's and never cut, backlog/mining.md); the camp's
farm and tree chunk (`campFarm`, `campFarms`, `campTrees` - a mission's tree chunk has to "take" the camp's); the camp's
workshop, wall, ground and level (`campWorkshop`, `campWalled`, `campGround`, `campLevel`); the farm squad.

## Done when
- **By name**: what a squad levels, mines, farms or plants is its objective's mission and step, and the state of that
  work is kept under that name. No field answers "the current" ground, mine, farm or grove. The camp is a named site
  like any other, with its own missions.
- A squad on a mission's flatten works that mission's ground: `FarmMissions.worked` gives every open mission's flatten,
  each to its squad, and the ground a squad levels is its objective's (`flatten(squad)`), not the garrison's.
- The keep's state is kept by ground: the level plan and its shares among the soldiers on that ground only, its hands,
  its depot and salvage, its foreman, its pace, its column tops, its road. What is the platoon's stays one: the fight,
  the wood party, the stores.
- Two squads on one ground still share it, as now (`atTheFarms`).
- The eval: two squads, two missions on chunks apart; both flattens' column counts fall in the same minutes, no soldier
  of one squad is given a box of the other's ground, each mission's flatten DONE. And the simulations that have one
  ground pass as they are.
- Live: the tree farm's flatten and the next mission's fall together, a squad each.

## Notes
- `SoldierRunner` is at its line cap (7356): the per-ground state is a class of its own (`FlattenWork`, the keep's work
  lifted out with it) behind `FlattenWorks`, not a map threaded through the runner. backlog/split-oversized-sources.md.
- The flatten first, since it's what holds the base back; then the mines; then the farms and groves; the camp's own
  works last. Each kind is its own item's worth of work.
- Left for the flatten, in order: the one-at-a-time rule dropped (`FarmMissions.worked`; `FlattenWorks` then keeps an entry
  a ground, and the any-ground readers - `keepwork`'s squads on the keep, the wood party, `onFlattened`, the grove's
  avoid box - ask for every ground), then the eval - each a commit with the simulations green. The ground a squad works
  (`flatten(squad)`) and the entry kept for it (`FlattenWorks.of`) are in.
- Not over-extending is the plan's to hold (`BasePlan`, missions open against squads), not this rule's.

### The several-flattens design (2026-11-26)
Superseded in frame by the scheduler design (backlog/chunk-tasks.md), which keeps its no-singleton rule, its world
verdict and its room commits R1-R4; R1, R3 and R4 have landed (da0b371e, b1630a53, 1cee93e3); R2 is left undone on purpose, the scheduler's decision 10. Its step 4 is held on the local branch
`held/flatten-step4` (five review rounds), not to be taken up as it is.

#### Several flattens, none of them "the" - the design (2026-11-26)

The operator (2026-11-26): several flattens at once; no singletons - "No `public static the_flattening = new Chunk(0,-1)`.
No `public static Chunk getTheFlattening()`." Designed fresh after the held step 4 (the local branch `held/flatten-step4`).
Line numbers at 253d1b80.

##### What the code says
- Two kinds of flatten: a mission's FLATTEN step (named, in the register, its verdict already measured from the world:
  FarmMissions.measure FLATTEN case -> FlattenPlan.cut()) and the site flatten (one `volatile Flatten flatten` in
  ChainOfCommand:511, re-sited by config, `!flatten`, onFoothold, onFlattened; no row; its verdict the summed squad
  counts, SoldierRunner:612). The held step's faults were the second leaking into the first via ChainOfCommand.flatten().
- The fallback was load-bearing: DayGuardrails (73, 142-144, 188) names its Keep objective "Flatten <ground>" from
  ChainOfCommand.flatten() - no mission step has that name, so the squad reached the mission's ground only by the
  fallback. Removing the fallback without naming that squad's flatten strands it.
- `begun` only served FLATTENS_APART; a guard ordered by giving needs no memory.
- BasePlan.next picks chunks beside one begun, so with FLATTENS_APART=4 the plan's own missions still go one at a time:
  the neighbour fixes are on the path to the live goal.

##### The unit (value types in `command`, pure)
- `FlattenName(String)`: a mission's = m.said(step) (unique among open missions: give() supersedes on the same chunk);
  a site flatten's stable across its rings ("the camp's ground").
- `FlattenJob(name, Flatten ground, Optional<reach>, Source MISSION|SITE)`.
- `FlattenRoll(List<FlattenJob> open)` in giving order; `of(Optional<Objective>)`; no first().
- `FlattenVerdict`: Flat(measured) | Left(columns, sample) | Unseen - nothing reads flat by absence.
State: missions' flattens stay in FarmMissions + the register; site flattens move to `app.SiteFlattens` (a list, one
entry today). `FlattenWork(FlattenJob)` with a final name; `FlattenWorks` = Map<FlattenName, FlattenWork> with
reconcile(roll), of(name), ofSoldier, all() - first(), forSoldier() and the re-key go. A FlattenWork lives exactly as long
as its job is on the roll, not as long as a squad is on it (that removes the night/restart faults).
Under way: a mission's from the register (current step FLATTEN, not PAUSED); a site's re-derived from the world (the
first ring measures Flat with nobody on it and rings out) - needs the world verdict.
Track G: a `giving` column (V4 migration; ObjectiveRecord.giving; planned/done/relieved/reopen/paused/openMissions scoped
to it) - restart-stable giving order and re-giving; before the guard comes below one-at-a-time among near grounds.

##### Who works which
- `Objective.Task.Keep(Optional<FlattenName>)` (9 main, 39 test sites); empty only as a model platoon leader's unnamed
  flatten, which DayGuardrails rewrites. Rule: `roll.of(objectiveOf(squad))` or empty -> no flatten this cycle, no
  orElse.
- The name chosen once, at decision time: pure `command.FlattenDeal` - FarmMissions.objective() names its step;
  DayGuardrails' three sites `FlattenDeal.forSquad(dayFlattens, standing, alreadyDealt)` (its standing flatten if open,
  else the open one with fewest squads, earliest given - one entry = today); NightRules names none.
- Every reader of ChainOfCommand.flatten() / FarmMissions.flatten() / flatten(objective) / reach / FlattenWorks.first() /
  forSoldier: replaced (the roll; each work's own; nearest depot by position for a non-hand; unions for condemned, grove
  avoid box, mine sites).

##### The verdict
From the world, once per ground, in the main loop: pure `command.FlattenMeasure.of(job, topAt, loaded, kept,
unknownOver, waterOver, oreAside)` - a mission's FlattenPlan.cut() as now; a site's columns of dig() and its benches over
level. onFlattened on Flat for that named job only. Counts stay only as the work's own instruments (foreman's plan,
pace, a soldier's share); the estimate and "N blocks to dig" read the work's measure.

##### Platoon-wide, one home each
- Wood party: KeepState, its own lock (lock order: a work's planLock, then the party's); decided once over every
  work's crews; host chosen by a pure `WoodHost.of(roll, crews)`; lifted into `app.KeepWood` (SoldierRunner 2909-3190).
- Stores the platoon's; a depot its flatten's; a retired flatten's depot nobody's, so salvaged and dug.
- Smelter per flatten (or one per platoon - no code reason forces either).
- One foothold `Site` per open flatten; logs committed summed.
- keepLevel/flattenBuilders a map by FlattenName; each foreman writes its own key.

##### Neighbours
Keep a stateless guard first (a FLATTEN waits if an earlier-given mission's FLATTEN is open within FLATTENS_APART on both
axes), then fix and lower it: the depot side (Flatten.Side gains EAST/SOUTH; `FlattenDepot.side` the first of W,N,E,S
clear of open missions, made chunks and other reaches); diagonals (FarmMissions.kept keeps other open missions' chunks
out); one chunk between (a slope column is the nearer chunk's, ties to the earlier given); then the guard to adjacent.

##### Commits
Room first (pure, refactor-implementer + review): R1 FlattenMeasures out of FarmMissions (~-90); R2 SiteFlattens out of
ChainOfCommand (~-70); R3 KeepWood out of SoldierRunner (~-200; lock identity); R4 the estimate/standards into
FlattenWork (~-45).
Then: 1 value types + pure functions, unused; 2 the world verdict (stated change: the site's blocks-to-dig and when it
reads flat); 3 Task.Keep carries the name; 4 FlattenWork built with its job, FlattenWorks by name + reconcile, still one
at a time (4a runner readers, 4b DayGuardrails/DayWork/chat; the night and restart rows first); 5 SiteClears,
keepLevel/builders, Site per flatten; G the giving column; 6 the guard in place of one-at-a-time, with the eval
(SeveralFlattensSimulationTest: Alpha/Bravo, chunks (2,0) and (6,0); both counts fall together; no cross-digging; both
DONE a squad each; a restart mid-dig carries both on; a night passes with neither flat nor losing its estimate); 7 depot
side; 8 diagonals and shared slope columns; 9 the guard to adjacent.

##### Operator's decisions
- A: day-rule Keep squads - (1) deal only site flattens, missions' flattens by FarmMissions alone; or (2, recommended)
  deal the roll's earliest flatten with the mission step's exact objective, so guarded() moves no second squad.
- B: deploy far-apart-only (6) before the neighbour fixes (7-9), or hold 6 until 9.
- C: is the configured/camp-ring site flatten still wanted now the base is built by plan? If not, SiteFlattens, the
  keep-by-day rule and onFlattened go after step 4.
- D: `!flatten` adds a ground or replaces the last (today replaces); and survives a restart (today no)?
