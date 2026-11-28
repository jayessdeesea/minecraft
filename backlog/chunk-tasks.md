---
status: needs-decision
priority: P1
---

# A squad's day is chunks: check it, work it, say done, take the next

## Why
The operator (2026-11-24): the day starts, the platoon leader assigns each squad something - normally to attend a chunk
that is doing something, a sheep farm say. Its first step is the anti-entropy; then whatever harvesting it needs - for
wheat, collect and replant - divided among the squad; then it says it is done, so the platoon leader can assign
something else.

Today a built farm is "kept": a standing objective with no end, its squad on it all day whether there is work or not;
the anti-entropy is a review ordered on a clock of its own (`command.ReviewOrders`), apart from the tends; and a squad with nothing to do stands at its point - live, four soldiers idle on a
paving held by one cell, three farm keepers with nothing ripe.

## Done when
- **A tend is a task with an end**: "tend the wheat farm at chunk (1, 3)" - one built chunk, one squad, three phases the
  squad works in order and reports: CHECK (its template against its layout: `TemplateDrift`, `Fixtures.left`, its
  footings, its sky, its clutter - and put right what is found), WORK (what that kind yields: wheat cut and replanted,
  logs felled and saplings set, animals fed, bred and culled, a supply point's loads put in their rows, a mineshaft's
  shaft a shift), CLOSE (its yield in its chest or the stores, counted; its gates shut). Each phase has a measure, as a
  mission's steps have; the tend is DONE when the last is, and says what it yielded and what it repaired.
- **Divided among the squad**: each phase's cells dealt in strips, a soldier a strip, as a floor's and a wood party's
  are - nobody waits on another's cell. Dealt among the squad's soldiers the recovery drill hasn't
  (`SquadState.hands`, as a floor, a template's ground and the keep's hands are; docs/military-doctrine.md, "A soldier
  in the recovery drill is dealt no work"): a tend's phases take the same crew. Not covered by that:
  - A soldier stuck but not in the recovery drill still holds its strip: a miner whose cut-off check says "not
    stranded" with 16,000 cells to walk, one walled in beside the chunk. That is the shared "can this soldier reach
    this work" check's to answer, not the dealing's.
  - The camp's ground work (`SiteGeometry.shareGround`) and a wood party's strips (`DutyBook.wood`) deal to every hand
    of the squad, the drill's too.
  - Eval, not built (a squad simulation's floor runs minutes): four pavers, one joining walled in a pit 40 blocks from
    the chunk with no tool to dig out - the floor is DONE all the same, the one in the pit never sent to the stockpile
    for the floor's cobblestone, and, let out, dealt a strip of the next step.
- **Done is said, and the next is given**: the squad leader's DONE goes up; the platoon leader's rule
  (`command.DrillPlatoonLeader`) gives that squad the next task from one list - a mission's open step, or a chunk to
  tend - by what is most due: a step that food or wood waits on, a chunk not checked for longest, a crop that is ripe
  by its own clock. No squad holds a chunk with nothing to do on it; none stands idle while a task is open.
- **The review's clock is the same list**: a chunk tended today has had its check; the review ordered by
  `command.ReviewOrders` (due at three days, to the nearest free squad within eight chunks) becomes a tend's CHECK
  given from the one list - not a second mechanism.
- **A squad works till it is told differently** (operator, 2026-11-24): dusk ends nothing by itself. At dusk the
  platoon leader says what each squad does - carry on, or another task - and the squad does that; a task taken off a
  squad is handed back with what is left of it.
- Evals: four squads, six built chunks and one open mission - every chunk checked inside a day, none twice while
  another waits; a squad whose tend finishes at noon is on another inside a minute; a wheat farm with a post gone and
  wheat ripe: the post put back before the wheat is cut; a tend that cannot finish says why and is given to nobody
  else until its reason changes.
- Live: the status says for each squad its task, its phase and what is left; no "no task" by day with a task open.

## Notes
- The scheduler's decisions 1-11 (its design, below) are the operator's: don't start S1 or later before 1-6 are
  answered; S0 and R2-R4 are room, neutral to the frame, and may go. Its job table needs a V4 migration, so
  backlog/flyway-first-open.md lands first.
- This replaces `FarmMissions.atTheFarms` (a squad "keeps" a farm) and folds the reviews (`app.BuiltReviews`) into the list.
- The loops the soldiers report (`LoopReports`) and a tend that makes no progress are the same question, asked of the
  squad: a task whose measure hasn't moved in a quarter hour is said, with what it waits on.

## A chunk's work is a state machine the platoon leader steps (operator, 2026-11-24)
The operator, of the wheat farm: go to the farm; the anti-entropy - which may mean taking a hoe from the chest or
making one, and the hoe back in the chest after; say done. Told to harvest; say done. Told to reseed; say done. Told
to clean up, and where the wheat goes: the chest left with enough seeds and not too many, the wheat put in the supply
dump named; say done. And of the mine the same day: a load drawn first, a cache at the floor, trips, a close on the
word to stop (backlog/mining.md).

So this replaces "three phases the squad works in order" above: **each step is its own order, and its end is said.**
The squad does not go on to the next by itself; the platoon leader gives it - or gives something else, which is the
point: between any two steps the squad is free to be sent where it is needed more.

**A step**, the same shape whatever the chunk:
- **What it needs** - its kit, by kind and count, from one table by step (a hoe to till; a hoe and seeds to reseed;
  shears; an axe and saplings; a mine's load). Taken from the chunk's own chest, made at the nearest workshop where it
  isn't there, and a shortfall said before the work, not at it (backlog/kit-readiness.md).
- **Its work**, divided among the squad in strips, to a measure.
- **Its close** - what it took put back where it came from (the hoe in the chest), and DONE said: a report's type,
  with the chunk, the step, what it did and what it yielded - never a sentence read back.

**A wheat farm's steps**, each ordered:
1. MOVE to the farm.
2. CHECK - the anti-entropy: its layout against the world (fence, gates, torches, water, soil, slab, sky, clutter, its
   chest and what is in it), put right. Needs: a hoe where soil is to be tilled again, cobblestone, a fixture's makings.
3. HARVEST - the ripe wheat cut. Yields wheat and seeds, counted.
4. RESEED - every tilled cell sown. Needs: seeds - the harvest's first, then the chest's.
5. CLOSE - told where the wheat goes: the farm's chest left with seeds between its least and most (enough for a
   reseeding of the whole farm and a margin; the rest go with the wheat), the tools back in it, the wheat and the
   surplus carried to the supply point named and put in its rows, the gates shut.
A tree farm: MOVE, CHECK, FELL, REPLANT, CLOSE. A pasture: MOVE, CHECK, FEED AND BREED, CULL OR SHEAR, CLOSE. A supply
point: MOVE, CHECK (its rows, each chest's facing and what is in it), SORT, CLOSE. A mine: MOVE, CHECK (head and stair),
DRAW, DESCEND AND CACHE, CUT (a floor's side), CLOSE.

**The platoon leader's side**: one register, a row a chunk - its kind, its step now, who has it, when each step was
last done and what it yielded. Its rule each time a DONE comes up, and each morning: the next step for that squad, by
what is most due - a CHECK not done in four days, a HARVEST by the crop's own clock, a CLOSE never left hanging (a
squad taken off before CLOSE is given it first when it is back, or it is given to another with what was left said).
A step that can't be done says why and is not given again until its reason changes.

**What must be true for this not to be slow**: a DONE answered within the second. Today a squad leader's rule waits
20 s between decisions and 8 s on a new report, and the platoon leader's queues behind model-call limits though no
model is called (backlog/one-home.md, B6): those waits go for rules, or a five-step tend loses a minute and a half to
waiting.

Evals: a wheat farm with a post gone, soil trodden to dirt and no hoe in its chest - a hoe made, the soil tilled, the
post up, the hoe in the chest, CHECK done; HARVEST and RESEED each said done with counts; CLOSE with 500 seeds - the
chest left with its most, the rest and the wheat in the supply point's food row. A squad sent elsewhere after HARVEST
- the farm's row says RESEED due, and the next squad free is given it. Five steps, each DONE answered inside a second.

## The platoon leader as a scheduler - the operator's direction (2026-11-26, verbatim)

"The platoon leader will work with chunks. Like flatten chunk (3,3) and slope the north and south sides. Also The platoon
leader should have way more work than soldiers. The platooon leader should be proving micro instructions (go to location
that happens to be a supply dump, purge everything that is not a basic soldier inventory, go to location, get specific
tools from chest necessary for the job (hoe) or ask for help (which the general would command the soldier to go back to
the supply dump and build one) , anti entropy, collect wheat, replant, place seeds and hoe into chest, grab random items
from chest that have appeared over time unrelated to sheet farming , return to supply dump , put items in chests in the
right spot). There is a similar set for other types of jobs, like tree farming. Each step is a command from the platooon
leader. This is broken into who does what by the squad leader. Then the soldiers do the work returning completion of the
subtasks. The platoon leader is the scheduler , like an operating system scheduler, does what is important from a big
picture perspective."

Earlier the same day: several flattens at once; no singletons - "No `public static the_flattening = new Chunk(0,-1)`. No
`public static Chunk getTheFlattening()`."

## The platoon leader as a scheduler - the design (2026-11-26)

Governing words: the operator's direction above. Line numbers at 253d1b80. Supersedes the framing of
the several-flattens design (backlog/named-work.md), keeping its no-singleton rule, its world verdict and its room commits R1-R4.

### Already stated
backlog/chunk-tasks.md (operator, 2026-11-24) is this direction two days older ("A chunk's work is a state machine the
platoon leader steps"; one register row per chunk; most due first; replaces FarmMissions.atTheFarms; folds in
BuiltReviews) - this design is to be written into it, not a new item. backlog/soldier-order.md (one order per soldier
from the squad leader, pre-combat checks, a stack), backlog/authority-and-missions.md (a soldier does nothing without a
command; reports against task keys; areas; the list of what a soldier still starts itself = the retirement list),
backlog/echelon-contracts.md (Order.Craft, Order.Hold), backlog/duty-orders.md (DutyOrder ~ a subtask),
backlog/kit-readiness.md, backlog/load-plans.md.

### The model (command, pure)
- Naming: today's FarmMission.Step is a *job*; the micro-instruction is `JobStep`.
- `command.Item` enum (HOE, AXE, SEEDS, WHEAT, SAPLINGS, COBBLESTONE...), mapped to ItemClass in app.
- `Chunk(x,z)`; `JobName` ("wheat upkeep at chunk (1, 3)"); `Job(name, Kind, Chunk, Spec, Source, why)` - Kind:
  WHEAT_UPKEEP, TREE_UPKEEP, PASTURE_UPKEEP, BAKE, STORES_SORT, REVIEW, FLATTEN, FLOOR, TEMPLATE, MINE_SHIFT, KIT; Spec:
  Flatten(level, Slopes) | Floor(Box) | Template(Crop, level) | Upkeep(Crop, level); Source: OPERATOR, PLAN, STANDING, DUE.
- `JobStep` (sealed): GoTo(Place), Purge(Loadout keep), Draw(items, chest), Check, Work(Verb), Stow(items in band, chest),
  Clear(belongs, chest), Store(dump), Make(item, n, table) - one place, one verb, one measured end; Hands ALL or ONE.
- `StepOrder(JobName, seq, JobStep, said)` = the command issued; `Loadout.BASIC` (one home for SoldierErrands.CARRIED /
  KEEP_PACK / LoadPlan); `Subtask(soldier, job, seq, part, SoldierTask)` = the squad leader's who-does-what;
  `SubtaskReport(..., Outcome: Working(left) | Done(yielded) | Cantco(Need))`; `Need`: Short(item, n) | Full(place) |
  NoRoute(place) | Gone(place) | Other; `StepReport`; `JobRun(job, at, inserted, squad, Status READY/RUNNING/PAUSED/
  BLOCKED/DONE, blockedOn, dueSince, stepSince)` - the process control block.
- Pure decisions with tables: `JobScripts.of`; `JobSources.of` (built chunks -> recurring upkeep; open missions' steps;
  BasePlan.next; review due); `Priority.of` bands 0 food/wood below least, 1 a run with kit out, 2 the operator's
  missions, 3 the plan's builds (farms first), 4 anti-entropy urgent, 5 upkeep with work in it, 6 anti-entropy due;
  `Scheduler.decide` (affinity; a free squad gets the best READY job whose footprint - chunk plus its sloped sides -
  overlaps no running job's; preempt only at a step boundary and only by band 0; BLOCKED waits on its Need; given up
  twice never re-given to that squad; never names a soldier); `Remedy.of` (Draw Short(HOE) with makings -> insert GoTo
  dump, Make HOE, GoTo chunk, one hand; no logs -> BLOCK, wood rises; Short(SEEDS) -> draw from the dump or skip and say;
  Full -> next chest; NoRoute -> block, another squad next time); `StepSplit.of` (the squad leader, from
  DrillSquadLeader; strips by FarmDuties.share/Tasking.strip; a ONE step to the soldier that reported the need);
  `StepRollup.of` (done only by the world's measure; a Short met inside the squad first; contact pauses, never CANTCO).
- Shell: `app.JobBoard` builds the picture; `PlatoonLeader.receiveJobs`; DrillPlatoonLeader returns
  `Objective(..., Task.Step(StepOrder))` - each step an OPORD line and a register row; a wake on a step's DONE/CANTCO;
  guarded() holds a squad on a Task.Step. A V4 `job` table, one row a run (subsumes the giving column).

### What moves up from the tick
Who farms (SoldierRunner ~5190-5220); Farmer.wants making a hoe unasked (~6469-6479); the depositor cascade
(~6840-6935: when to deposit/dump/draw each kind, stock and surplus trips) -> Purge/Draw/Stow/Clear/Store; dutyBook.assign
(~4800) -> StepSplit; the pack-kept map choice -> the step's Loadout; nextRung and SoldierErrands' draws -> the KIT job.
Stays the soldier's how: Farmer's cells/standing/gates, Depositor's chest scripts, crafting, Forester, Clearer, Builder,
routes, eating, fighting. One change inside a routine: Farmer needs a work mask to do HARVEST and RESEED as steps.

### Tenets: kept and changed (the operator to approve the words)
Kept: the soldier owns how never what; never calls a model; asks for help only when out of ways; the squad leader owns
each soldier's plan; the platoon leader never names a soldier and measures; shares don't overlap; stock levels drive
production. Changed: the platoon leader owns the queue and each squad's next step (toward detailed command, intent kept);
the area and chest come with the job; ~11 round trips a tend (fine by rules, not for a model); the remedy walk scripted;
AGENTS.md "never more missions open than squads" -> never more build jobs running than squads.

### The flatten as a job
`Job("flatten chunk (3, 3)", FLATTEN, Chunk(3,3), Flatten(level, Slopes(n,e,s,w)), OPERATOR, why)`; Slopes.around the
default when the order names no sides. Script: GoTo dump, Purge, Draw pickaxe+shovel, GoTo chunk, Work CUT, Work SLOPE,
Clear chests, GoTo dump, Store. Several flattens' decisions: A dissolves (one assigner); B answered (two run when their
footprints are disjoint, from the start); C sharpens (drop the configured site flatten - recommended); D dissolves
(`!flatten` adds a job; persists in the job table).

### First slice: wheat-farm upkeep
0 GoTo dump; 1 Purge to BASIC; 2 GoTo the chunk's gate; 3 Draw HOE from the chunk's chest (Short(HOE) -> 3a GoTo dump,
3b Make HOE, 3c GoTo chunk, one hand); 4 Check (drift 0); 5 HARVEST (ripe 0); 6 RESEED; 7 Stow hoe + seeds in band;
8 Clear strays; 9 GoTo dump; 10 Store (wheat to the food row, hands at BASIC). DONE says the yield.
Commits: S0 room (the depositor cascade into app.SupplyTrips, no change); S1 the command types + pure functions with
tables, unused; S2 JobBoard, V4 job table, receiveJobs - the scheduler in shadow logging "[Job] would give ..."; S3
Task.Step, StepSplit, app.StepWorks, Farmer's work mask, steps 2/5/6; S4 chest steps 3/7/8, Depositor tickTake/tickPut,
Short(HOE) and the remedy; S5 bookends 0/1/9/10; S6 live with the farm squad, atTheFarms' wheat off, docs.
Eval WheatUpkeepSimulationTest: E1 all eleven steps in order (post back before the first wheat cut; chest ends hoe +
seeds in band; food row holds the wheat; all at BASIC); E2 no hoe -> remedy, run again with none; E3 no hoe and no logs
-> BLOCKED, squad on the next job within a minute; E4 three chunks and food low -> priority order; E5 contact mid-harvest
-> same step after, no CANTCO; E6 preempted after HARVEST -> RESEED resumed first; E7 no routine starts but the subtask.
Then: tree upkeep, bake, stores sort/reviews, floors/templates, flatten-and-slope, mine shift, kit - each retiring its
part of today's code (atTheFarms, WoodDuties, DutyBook, BakerDuty, ReviewOrders, keepwork, NightRules' shift, nextRung;
SoldierErrands deleted).

### The operator's decisions
1 Where the line falls (a platoon step = one place, one verb, one measured end, ~11 a job; repeats inside it are the
squad leader's subtasks) - or every haul a platoon step. 2 HARVEST and RESEED two steps (as said; a second walk) or one
pass. 3 Who picks the soldier - the squad leader (recommended; keeps "never names a soldier"). 4 The schedulable unit -
one job a squad; a job states the hands it wants and a squad holds two; or teams of two. 5 Preemption at step boundaries,
by food and wood only, a run with kit out closed first. 6 Purge: put away only, or also top up to BASIC; and sign one
Loadout.BASIC. 7 Bookends every run, or skipped for a neighbouring next job with the pack within the load (measure first).
8 Night: NightRules outranks until the mine shift is a job. 9 The model platoon leader: drop it, or priorities only.
10 Flatten: C (drop the site flatten); chunks only or rectangles; and several flattens on the interim track first
(R1-R4, world verdict, Task.Keep(JobName)) or wait for job type 6 - the live goal argues for the interim track.
11 The tenets / AGENTS.md wording.
Risks: three files at their caps (every commit nets out); two assigners coexist until job type 5; steps must be
idempotent; a typed Need only helps once routines report typed failures (today strings).
