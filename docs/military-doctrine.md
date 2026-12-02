# Military doctrine this project emulates

The chain of command here (platoon leader → squad leader → soldier) deliberately borrows real military
doctrine for *how* echelons talk to each other, not just what they're called. The point is to see
where a doctrine refined over a century for humans under stress - limited bandwidth, partial
information, subordinates who must act without asking - overlaps with what works for LLM agents
at different timescales. When code implements one of these ideas, it cites the section here, and
this doc cites the manual. What each echelon is told, reports and can do - its contract - is in
[echelons/](echelons/README.md); this doc holds the doctrine and how it's carried out.

**Source confidence.** Formation text below is quoted from the 2024 ATP 3-21.8 as reproduced by
InfantryDrills.com, with paragraph numbers. Proword and report definitions come from secondary
sources consistent with each other (USMC radio training material, ACP 125 summaries, archived
FM 34-35); the primary manuals (ACP 125(G), ATP 6-02.53, ATP 1-02.1, FM 6-99) weren't readable
from here. Treat those entries as "well-attested, not verified against the primary text."

## 1. Mission command: intent over instructions

**ADP 6-0, *Mission Command*.** Commanders direct through *mission orders* that state the task and
the **commander's intent** - the purpose and desired end state - and leave the *how* to
subordinates, who exercise **disciplined initiative**: acting without further orders when the
situation changes, as long as they stay inside the intent.

*How we use it:* every order down the chain carries a short `intent` (why), not just a target
(what). That's what lets a soldier who fell into a hole, or a squad that hits a cliff, do something
sensible without waiting for an LLM round trip - and it's the same reason a good prompt states the
goal, not only the steps.

## 2. Formations and intervals

**ATP 3-21.8, *Infantry Rifle Platoon and Squad* (2024), Chapter 3, Section 2.**

General principles:
- ¶3-44: "Soldiers must know their location in the formation relative to the other fire team
  members and team leader."
- ¶3-45: "As a rule, the unit should be dispersed up to the limit of control." "The team leader
  adjusts the team's formation as necessary while the team is moving."
- ¶3-47: "fire team leaders are in the lead position with their Soldiers echeloned to the right and
  left behind them." "The positions for all but the leader may vary."

The formations we implement:

| Formation | Doctrine | When |
|---|---|---|
| **Wedge** | ¶3-46: the basic fire team formation; "The interval between Soldiers in the wedge formation is normally 10 meters." "The wedge expands and contracts depending on the terrain." "The sides of the wedge can contract to the point where the wedge resembles a single file." | Default for moving. |
| **File** (column/file) | ¶3-48: used "when employing the wedge is impractical" - "severely restrictive terrain, when inside a building, in dense vegetation." Spacing "changes due to constraints of the situation." | Forest, tunnels, buildings, narrow paths. |
| **Line** | ¶3-54 (squad line): "provides maximum firepower to the front"; "used to assault or as a pre-assault formation." | Approaching a known threat. |

*How we use it:* the squad leader picks the **formation** and an **interval** (tight, normal,
extended). Each soldier's slot is a fixed offset from the **point man** - the lead soldier, who
heads for the objective, the first not detached to the farm or the wood party - in the direction of travel (¶3-47: leader in front, others echeloned
behind). The slot is a *zone*, not a point: the soldier routes into it however the ground allows
(¶3-46 "expands and contracts depending on the terrain", ¶3-47 "positions for all but the leader
may vary"). Blocks are metres, so doctrine's 10 m wedge interval is our *extended* interval; normal
and tight are closer because Minecraft visibility and mob density make 10 blocks loose for a
fire team of two or three.

The rest of chapter 3 (squad column, movement techniques) is in backlog/wider-doctrine.md.

## 3. Acknowledging orders: prowords

Radiotelephone procedure (ACP 125; Army: ATP 6-02.53) uses *prowords* with exact meanings so a
garbled channel can't create ambiguity:

| Proword | Meaning |
|---|---|
| **ROGER** | "I have received your last transmission satisfactorily." *Not* agreement, *not* compliance. |
| **WILCO** | "I have received your message, understand it, and will comply." Includes ROGER; never sent together. |
| **CANTCO** | "Unable to comply" (multi-service brevity, ATP 1-02.1). Aviation's equivalent is **UNABLE**, "normally followed by a reason." |
| **SAY AGAIN** | "Repeat all of your last transmission" - it wasn't understood. |

*How we use it:* a subordinate answers an order with **WILCO** or **CANTCO + reason**. CANTCO is
the push-back channel: the squad leader orders a spot that can't be reached and the squad *says
so*, rather than silently stalling. A soldier that can't reach its slot (fell into a pit, cut off
by water) reports CANTCO with the reason; the squad leader decides what to do about it - the same
loop a human squad runs. At the top of the chain, the platoon leader answers a new mission from the human
operator with WILCO on the radio net, and an order it doesn't recognise with SAY AGAIN.

An order is acknowledged at every echelon it passes, and the last acknowledgement is the soldiers
doing it: each operator order is traced (`app.OrderTrace`) from the platoon leader's decision through
each squad leader's FRAGO to a SITREP showing the squad's soldiers at the task - Fortifying for
FORTIFY, Securing for SECURE, and so on - each hop timed, and each one late raising an alarm.

A soldier is always meant to be at something, by night too (the mine), so one that hasn't moved 2
blocks any way in a minute, other than while its squad hides or sleeps - in its patrol base, or
down its mine for the night - or holds where it was sent and got to, a rifleman on its squad
leader's point or any soldier reporting itself in position, as a builder waiting where it stands
for the next rectangle does (within the order's tolerances: live, one sent 60 blocks off and stood
waist-deep in gravel was read as holding there for a day) - raises
an alert, once a spell (an `incident` row, `app.IdleWatch`): its report, its order, which
routine has its hands, and its squad's task. Another says when it moves on. A soldier held at
a table or furnace shows its routine; one with free hands and a task its routines can't start on is
the chain of command's gap; one jumping in place is stuck. One holding where it was sent by day, while its squad has a task other than sheltering or its patrol base and isn't down the mine for the night, is without work, and is alerted too ("without work", operator 2026-11-18: are you tracking soldiers not getting commands?): the squad leader's gap, not the soldier's. Beside it, the space bubble (operator,
2026-11-15): one within a body's width (0.6 blocks) of another for 10 seconds, moving or not,
outside a rest (`app.CrowdWatch`), is alerted too, with
what it's at, and logged again when it has room: two soldiers in one cell that long are working one
job, or walking into each other.

## 4. Reports upward

| Report | Content | Source |
|---|---|---|
| **SITREP** (situation report) | Where we are, what we're doing, our condition, what we can't do. Routine and on request. | FM 6-99, *U.S. Army Report and Message Formats* |
| **SPOTREP** using **SALUTE** | Enemy contact: **S**ize, **A**ctivity, **L**ocation, **U**nit, **T**ime, **E**quipment. | FM 6-99; FM 34-35 App. C |
| **LACE** | A unit's own condition after contact or on request: **L**iquids (water, fuel), **A**mmunition, **C**asualties, **E**quipment. | Small-unit convention during consolidation and reorganization; not confirmed in a primary manual |
| **LOGSTAT** (logistics status) | What a unit holds and needs, by class of supply: Class I subsistence, Class II clothing and individual equipment, Class V ammunition, Class VIII medical. | FM 4-0, *Sustainment Operations* |

*How we use it:* each soldier's status is a SITREP (position, task, condition, and a CANTCO if
any); contact with hostiles adds a SALUTE-shaped spot report. The condition is LACE-shaped
(`command.Condition`): liquids is food, casualties is health and deaths, ammunition is the weapon
in hand and arrows, equipment is armour worn (`command.Kit`). A soldier eats from its rations when
it's out of contact and nothing else has its hands (`bot.supply.Rations`): at food 15 or below,
where a loaf of five fits under the bar with nothing lost, or - hurt - below 18, the level health
regenerates at. The food goes into a hotbar slot without a weapon or tool, the server times the
meal, and the weapon comes back to hand. Rations are the food items it carries, less
those that poison or are too precious to eat (`tools/item-class-generator`).

*Requests up the chain, timed* (`app.RequestLedger`). A soldier asks its squad leader for help by
reporting CANTCO with its reason; a squad asks the platoon leader by its task's progress (DONE or
STALLED) and by its Class I RED. There's no queue to wait in: each SITREP carries them, every
second, to the squad leader and its drills, and to the platoon leader, which the request wakes -
both decide in that SITREP (a model in either's place waits as docs/architecture.md's latency
section gives). Each request is
logged when raised (`[Request] Bob of Alpha -> squad leader: CANTCO: ...`). It's answered when the
echelon it went to changes the order it was about, judged once the CANTCO has cleared (an order
that changes while it stands answers nothing, and a contact report in between, under the fight's
order, doesn't clear it, `Progress.passing`): the soldier's to another kind, or to a place
more than 4 blocks off (a formation's places shift a block or two every cycle, which answers
nothing); the squad's objective, for a task; and only a `FARM` objective for a request for food -
another order is logged as not answering it, and the request stays open. In the platoon leader's prompt
a RED request heads the squad's section.
The answer is logged with how long it took. One settles by itself when what raised it clears
first. One still open past its echelon's deadline - 60 seconds for a squad leader, 5 minutes for
the platoon leader - raises `[Request] ALARM`, once. The dawn review gives each echelon's answers, their
median and longest time, the alarms, and what's still open.

*Supervise and refine: the squad's task register* (`command.TaskRegister`; ATP 3-21.8, the last
step of troop leading procedures). Each squad keeps who is on what. Every cycle each soldier's
tasking - gather SOIL for the ground work, fill the camp's ground, dig the camp's ground, wall the
camp, wall the camp in stone, light the ground, cut the mine, keep the farm, plant the tree farm,
gather a resource, patrol (in that order of precedence; lighting only for a soldier with torches
carried or being made) - is recorded with its report and what's left of the task as the world
measures it (cells to dig or fill, wall blocks, torches). The report is
trusted and verified: a soldier reporting work while what's left hasn't fallen in 2 minutes is
a `stalled` row of its tasking's life (`force.order_event`) and the tasking marked STALLED, until progress shows
again, a `resumed` row.
A report is filed only on the tasking it was first sent under: the report each soldier sends carries the id of the
tasking its tick held as it first sent it (`command.Reported.Kept`, `DeterministicSoldier.shown`); a contact in between
neither takes nor breaks it; one made under none is filed on none while it stands. A CANTCO sent under another
tasking - the work before, still standing - or under none isn't the tasking's it is paired with, which is judged by
the world as a working one is - STALLED if what's left doesn't fall, and a task that measures nothing is never
stalled. A new tasking's own first CANTCO is so filed at least a cycle later, once its soldier has heard of it. A
contact report neither ends a standing CANTCO nor files it again, its 2 minutes running on (`Progress.passing`, as for
a request); nor does the same CANTCO however stamped, as a reconnected soldier's is. A tasking ends done when what's
left reaches 0 - or when its
soldier moves off a task that now measures 0, as when the last log falls - or is counted as taken
off unfinished. Ended taskings are counted in the dawn review and forgotten; what's still open is
listed. A STALLED finding is acted on, and so is a soldier's own CANTCO the world bears out - on a task the squad
measures, what's left not fallen and the CANTCO standing 2 minutes from its first raise on the tasking, whatever its
reason since (`TaskRegister.relieve`): the squad takes
the soldier off that task (digging, filling, walling in dirt or stone, or lighting) for its next work, and puts it back
after 5 minutes - twice as long each time it fails there again, up to 40 - so a soldier at a tree too tall to fell
walls instead of standing at it. A CANTCO while the work still falls - a retry that works, squadmates on a shared
list, its first cycle - keeps the soldier on it. The relieved soldier is taken off at the next cycle where the task's
gate holds it off; if the squad's measure of the task reads 0 then, it leaves as done instead, with no `taken_off`. A
run of reliefs ends with its work: done, by anyone, as the squad measures it (`TaskRegister.work`), the camp's ground
grown a ring (`SquadState.reliefKey`), or the soldier's own share done while still on it (done as it moves off doesn't
end it); the same task on new ground starts a new run. Once the camp's ground is out to its full radius, the squad
measures the dig inside the wall line only: a run on work past it ends with the soldier's own share done, or with a
block grown or placed inside the line and cleared again. Laying the farm's ground and lighting outside SECURE have no
squad measure: a soldier stuck there is stalled and relieved on its own share as anywhere, and only that share done, or
the camp growing, ends its run. Each
relief is a `relieved` row of its tasking (reason stalled or cantco, how many times running, why, what's left), and
the fourth running at one task, and each doubling, a `[Retry]` - nothing more: one soldier's CANTCO doesn't take its
squad off a mission's step. Where no gate holds the soldier off the task - the camp's upkeep, which hands the camp's
dig or fill back without asking; a recovery stair, named as the dig it serves; laying the farm's ground, which the
ground-work gate reads as the camp's fill (`SiteGeometry.groundTask`) - the soldier stays, no `taken_off` follows, and the row is written again each time the wait runs out: at 0, 5, 15
and 35 minutes, the last with `[Retry]`, then every 40. A task that measures nothing - gathering, cutting
the mine - is never relieved; a stopped stair is the squad's to tell, up the chain.

*Class I, by echelon* (`command.Subsistence`; FM 4-0, ATP 4-41 field feeding). Each soldier
carries a **basic load** of 64 rations - a stack. Below 32 it restocks when that's convenient
and asks its squadmates for some, and below 10 it is short, and food comes before its work:
1. **The soldier feeds itself.** Hungry, it eats. Below its basic load it bakes all the wheat it
   carries into bread at its workshop (§11) - a batch at a trip, eight loaves' wheat, or a loaf's when it's down to
   3 rations (`Subsistence.bakeTrip`; live, field617, a farmer walked 50 blocks to the table for one loaf). Below 32, within 16 blocks of a stockpile last seen
   holding rations, it draws some out until it carries 32 (`SoldierRunner.drawsFood`); short, it
   draws from it wherever it is, and hunts any game in sight, fed or not. With none at all, bread comes before any
   other draw - metal, stone, logs - from the nearest chest holding some, not only its own depot's: live (field568)
   Eli, Bravo's miner at the keep's mine, drew iron and cobblestone from the keep's depot all run, its bread none,
   and was shot dead at 1 health. Bread beyond its basic
   load - a whole stack, the basic load still in its pack - goes into the stockpile (§12).
2. **The squad shares, and keeps the camp's farm.** A soldier running out - 3 rations or fewer, hungry yet or not - is
   given rations by the nearest squadmate within 8 blocks carrying two more than it; one with more restocks by the stores
   (operator, 2026-11-21; live, field623, 64 single rations handed round in ten minutes between soldiers with days of food) (cross-leveling, §13; no walk across the
   farm for a ration - live, field511, 75 in six minutes), so what there is
   evens out - one at a time, the one carrying fewest first, a second apart from one giver to one
   receiver, and from every giver near it at once,
   so a giver's spare goes round everyone short rather than to the first (the operator's). A
   squadmate below 32 itself still gives, to one it's left with more than; below 15 it has none to
   spare. One no squadmate can feed and running out - 3 rations or fewer - is given them across squads, by the
   nearest soldier of another squad with some to spare and no hand-over of its own: within 8 blocks, or 32 to one
   with none (`CrossLevel.across`, `RUNNING_OUT`). One with more restocks by the stores: live (field618), 452
   hand-overs in ten minutes walked single rations 40 to 120 blocks to soldiers with days of food. One starving at death's door - food
   0, health 6 or less - gets a meal from the nearest squadmate carrying any, its last or not,
   before anything else is handed across: buddy aid. Live, a soldier stood at a third of a heart
   beside a squadmate with one ration, kept as its own. And while the squad is RED, or a soldier
   of it is hungry with nothing to eat (`Subsistence.mustFeed`), every other soldier of it keeps
   the camp's farm by day, whatever its task - harvesting what's ripe, sowing and tilling (§12) -
   as feeding is a unit's first priority of work, not only the platoon leader's to order; while it's
   merely AMBER, short of rations but fed, one soldier keeps the farm and the rest work - live,
   two squads AMBER on rations alone had half of each at the farm and the keep stood. The force's
   rations, counted in days (§ 17), send farmers too: one a squad while they're under their reorder
   point, half of it under their safety level, however its own squad is fed (`PlatoonSergeant.farmers`). Neither while
   the squad carries ten rations a head between them (`Subsistence.canShare`): then the short one is
   fed by a hand-over of seconds, and the farm is a walk of minutes - live, a builder with an empty
   pack walked 80 blocks to the farm, baked four loaves for itself and walked 80 back while three
   squadmates carried plenty. A farmer sent stays four minutes whatever the rating does meanwhile,
   since the walk is the cost: that one was taken off the farm 24 seconds after arriving. With a
   farm squad named (operator, 2026-11-15: a dedicated squad for the farming; `minecraft.farm-squad`),
   all of the above gives way to it: that squad keeps the camp's farm by day as its standing job, every
   soldier of it, whatever it's ordered, sent to the farm itself - the food standard says where, and food work and a
   FARM order more than 24 blocks off go there too (`DayWorkRules.at`; live, field648, held at the camp's centre 30 blocks
   from the chunk farm, "without work") - and no other squad farms but under a FARM order - a hungry
   soldier elsewhere is fed from the stockpile or a squadmate's pack. Live, half of each hungry squad
   on the keep went to the farm by the rule above, and the keep's crew was a third off its ground. The camp's farm is sited once, on ground by water near the camp that
   the squad can walk to - a flood from the camp's ground, as a FARM order's plot is from the squad -
   and kept while its water is there - on disk too, under `minecraft.state-dir` as the wall is
   (`app.WallStore`), since sited again after a restart it moved to another pond. Once a run it's
   grown toward 24 cells a soldier on the roster, never under 192 - 384 for sixteen - with the plots round the waters
   within 32 blocks of its own - live, within 16 the ground held 165 cells of 384 wanted
   (`FarmPlan.grown`): one water's plot is 80 cells at best and about half that by a pond. Short of
   that with no other water near - before the force has a bucket - it grows along trenches off its
   ponds (`FarmPlan.bestTrench`): a block wide, cut at the farmland's level, up to 7 long (as far as
   water flows on the flat), with ground under and beside each cell and ending against ground so the
   water stays in, the trench adding the most ground first and one adding under 12 cells not cut;
   the ground within 4 of its water is the plot's (operator, 2026-11-19). It takes in the chunk farm each of the
   operator's farm missions gives it, once the mission's chunk is flattened and floored (§ 17, docs/echelons/platoon-leader/decisions.md;
   `CampFarm.take`), and sites none of its own - its farmer making the bucket for its holes as any tool (`bot.farm.ChunkFarm`):
   laid out on the chunk's lines - a fence on x%16==0 and z%16==0, a
   post at each corner and a gate each side of it - eight a chunk, one grid for wheat and trees, so a post still on a
   gate's cell from before is the farm's earthwork, dug for the gate (operator, 2026-11-21) - four water holes at local (4, 4), (4, 12), (12, 4), (12, 12) in the
   farmland's own layer, a chest at local (13, 13), and four torches in the field at local (5, 5), (5, 11),
   (11, 5), (11, 11) - a step in on the diagonal from each hole, on ground left untilled - so nothing spawns in
   it by night (operator, 2026-11-20; its tender makes torches only from coal it carries). Its farmers dig the holes and fill them from a
   pond with the bucket, and put up its fence, gates and chest from what they carry - each gate
   opened once it stands, and left open: the farm's way in, since a soldier doesn't yet work a gate
   on its route. A farmer asks for what its farm still wants: a hoe, a bucket while a hole is dry, a
   batch of fence posts, gates or a chest while any is still to stand (`Farmer.wants`; `app.CampFarm`). Sized
   to build the basic load, not only to feed: live, 97 cells made about 20 loaves an hour, as many
   as eight soldiers ate, and none carried more than a few rations; and 192, eight soldiers' worth,
   left sixteen with twelve at no bread (field369).
3. **The squad asks.** A soldier still short with none of those means - no wheat, no game in sight,
   no rations in the stockpile, nobody sharing, no squadmate carrying 20 or more to hand it one as it runs out
   (`PlatoonSergeant.SPARE_RATIONS`; live, field641-643, squads read RED beside squadmates with 40 and 50), and by night
   no wheat growing in the camp's farm, whose bread is on the way
   (by day the platoon leader has FORAGE to answer with) - makes the squad's Class I **RED**. Its LOGSTAT then carries the request: "Class
   I RED - request: ... The squad can't feed itself."
4. **The platoon leader answers.** Feeding a force is planned above the squad, as field feeding is above
   the company. Its answer to RED is `FORAGE` while wheat stands ripe round the camp - the day's work
   counts it, within 100 blocks (`app.Foragers`) - a `FARM` task at ground by water, which harvests
   what's ripe and bakes it, or an objective where game is (operator, 2026-11-20). On `FORAGE` every
   soldier of the squad under its basic load but one on a farm's duty gets its rations off the land: the
   ripe wheat nearest it no squadmate's plot holds, harvested, its seeds sown back and its wheat baked
   (`bot.supply.Forage`), its other work giving up its hands as to a meal; the farms are what there is to
   forage, so a squad is kept on them. The answer is said with each RED request in the platoon leader's
   prompt: FORAGE at the camp with the ripe wheat counted, one squad kept on FARM - FARM alone with none
   ripe (PlatoonLeaderScenarioIT's `starving-with-ripe-wheat`: 0 of 5 told FARM there, 5 of 5 told this).
   A FORAGE order is food work to the guardrails, not put back on the farm (`DayWorkRules`).

Class IV, construction materials, goes up the same way (`PlatoonSergeant.classFour`, operator 2026-11-13:
with no resources, the workers ask for supplies). The keep's builders need logs - two for the
chest at the depot, one each for a pickaxe or four torches, and stone dug by hand drops nothing to
lay the slab from - and get their own where a tree is in reach; with fewer than 16 between them and
the stockpile, the squad's LOGSTAT carries "Class IV RED - request: the keep's builders carry N
logs between them and the stockpile holds M: no chest at the keep's depot, no pickaxe or torch to
make. Request logs - send a squad for WOOD where trees are." The platoon leader answers it with a `WOOD`
task at trees a squad has reported, after food and before the building the logs are for. Live, the
builders worked a day with no tree within 48 blocks, no chest and no pickaxe, and nobody was asked.
The depot's workshop - the keep's table, furnace and chest, one for every squad on it - is sited on
the depot's surface, from high over any hill there down (`TerrainSurveyor.surface`), not at the first
cell with ground under it near the slab's height: under a hill that's a cave's or a tunnel's floor,
and live it was a one-wide tunnel into the hill west of the keep, with nowhere beside a stand for a
table, said every second for hours while the builders walked 50 blocks to a stray table for bread.

A site longer than 48 blocks has more than one depot (operator, 2026-11-15): one every 48 along
its west edge, evenly spread (`Flatten.depots`) - three for x=-16..16 z=-64..64, at z=-43, 0 and 43
- the middle one the main depot, the others outposts, each a hasty workshop with its own row of
chests. A builder's load goes into the depot nearest it, and its chest is fitted there; draws -
food, logs, tools - are from the main depot, whose chests hold the stores.
No load is taken to a chest known full (live, with the depots' rows full of cobblestone, the crew's
ticks were 38% failed trips) - known across restarts, kept on disk (`chests/full`), and no longer
full once a load goes into it (live, after every restart the crew found each full chest again by a
failed trip, a third of its ticks).

**The stockpile's levels** (`bot.supply.StockLevels`; operator, 2026-11-17: nothing is garbage, but
the packs and chests need room for what's worth more). Each material has a reserve, held as rations
and ammunition are, and a most, past which none is hoarded. Under its reserve, a soldier carrying
16 or more past its pack's keep - or enough to fill it - makes a trip of its own. Between the two,
it rides along on a trip made anyway. At its most, it's what a full pack throws away. Work draws on
it down through the reserve, which is refilled once there's a surplus again. The surface chests'
counts are read each time a load goes in, or a chest is opened and found full.

| Material | Reserve | Most | Past the most |
|---|---|---|---|
| Diamonds, raw iron, iron ingots | - | none | never shed; the depot's row grows for them |
| Logs | its least | its most | never shed; the keep's wood party works to these, and under the least a released squad is sent for wood; to the most, one with nothing else to do, before bread |
| Bread | its least | its most | under the least a released squad farms; to the most, one with nothing else to do; past it, it stays in the packs - each soldier carries up to 128, half of it to share |
| Wheat | its least | its most | past a farmer's 64 goes in |
| Saplings, seeds | their least | their most | thrown by a full pack; seed counted apart - the general stockpile's to its most, 256, and each farm's own chest to 256 of its own (operator, 2026-11-20; `SoldierErrands.stocked`) |
| Raw copper, copper ingots | 64 | 256 | raw copper left out of the metal pool, thrown last by a full pack |
| String, flint | 64 | 256 | thrown by a full pack |

The renewables' least and most - bread, wheat, seeds, logs, saplings - are the force's production
levels, one table for the depot and the platoon leader both (`command.ProductionLevels.STANDING`;
docs/echelons/tenets.md, stock levels drive production). The platoon leader is shown each against
them, a short one marked.
| Fences | 0 | 64 | thrown by a full pack |
| Planks, sticks | 0 | 256 | a soldier keeps 16 of each to craft with; thrown by a full pack past the most |
| Crafting tables | 1 | 4 | thrown by a full pack |
| Dirt, cobblestone | - | 256 | left at the dump: so common they're all but had on demand |

Cobblestone or dirt past its most - or either once every chest a builder could go to is full - is left at
its depot's dump, not carried in: ground five blocks west of the stand, off the site and clear of
the chests. A builder throws down every stack of it there but one of each kind, kept for steps,
and the scavengers leave what lies within four blocks of a dump to despawn - a soldier picks up
what it walks over.
Every builder on the flatten's crew stocks and draws at the depot while a chest of it stands,
whatever its own squad's task - live, the builders of squads sent to it from the mine carried 53 of
92 loads to the camp's chest 70 blocks off. The depot is a row of chests, not one (operator, 2026-11-14): as many cells as fit round the
workshop's stand, each within reach of it and a step up or down a slope from it at most, open
above so its lid lifts, none beside the stand or beside another chest - two
side by side would join into one double chest (`Workshop.chestCells`) - and none in a mine's shaft at its head, its
way down (`Staircase.headCells`; live, field585, a chest in Bravo's stair head jammed half the platoon beside it). They're filled in turn: a
keep builder's load that won't go into the chest it reached and opened marks that chest full
(`Depositor.full`), and the depot's chest becomes the next cell, fitted by the first builder there
with the logs for it or a full pack. Every workshop's chest - the camp's stockpile, a squad's
own - grows the same way, along its row: live, the camp's filled, and five soldiers of two squads
carried loads to it and back; then the mine head's, and its miner did the same. A keep builder's pack is a full load with four slots still
free (`SoldierRunner.KEEP_FULL_AT`), not two: a tool made at a table passes through planks, sticks
and the table itself, a slot each, so a pack kept open is one that can still make things; with a
full load it unloads before it makes the equipment ladder's next rung. While it's on its way to
the workshop - to make kit, or to fit the chest - it takes no new block of the dig: neither walk
holds its hands, so each block taken dropped the errand. Live, the one chest filled with the first
builder's load (27 stacks against 13 of cobblestone in a pack) and every builder after it walked
there, failed and walked back.

Each level of the keep's dig is timed against the fastest it could have gone (operator, 2026-11-14:
predict the theoretical maximum from the route, the tool's break time and the travel; below 90%,
dig in and find out why; `command.LevelPace`). Every dig a builder finishes records the ticks its
parts took - the walk to its stand, the tool taken in hand, the break, the server's word the block
is gone, the pickup of its drop - against its best: the block's break time as vanilla gives it with
the best tool the builder carries, and the straight walk to its stand at walking speed. A level's
best is all its digs' best shared evenly over its crew - the theoretical maximum; the slowest
builder's own best, the level as it was split, is shown beside it, so an uneven split shows as a
loss. Every tick of every builder on the keep is put down to what held it - the routine holding its
hands (the clearer, the depositor, the armourer at a table, rations), or with none, why it has no
rectangle: the wood party, the haul road, off the crew, done and waiting for the level, or
waiting - on the crew with nothing given - and with work left and its clearer idle, why
(`Clearer.idleReason`: nothing in reach, no blocks to climb on, a cut failed, no tool) - so the
gap to the best is accounted for. When the level falls, the log says what it took against
its best and its split's - the nights left out, its clock and the tally stopped while it's dark - where the crew's ticks went ("waiting, no rectangle 40%, clearer 35%,
..."), each builder's ticks taken against best; then the dig so far, level on level, the same way:
that line is the one that says whether the method is within 90% of its best. Below 90% either line
is a warning, "BELOW 90%".

The keep's smelter (the ore's chain of hands, backlog/common-stockpile.md): while the surface
chests hold 8 raw ore or more, one builder with no rectangle - the nearest the main depot - is off
the dig to smelt it ("[Keep] Carol is the smelter: 22 raw ore in the chests"). It draws a stack of
one metal's raw ore from the nearest chest holding it, smelts all it carries at the main depot's
furnace, and its ingots go in as anyone's do (`MetalPool`), for whoever's next piece they complete;
back on the dig once there's none left in the chests or its pack. Between batches it empties the
force's furnaces - the depots', the camp's, the squads' workshops', any a soldier has used, and any
standing within 32 blocks of the main depot whoever put it there, each every 10 minutes at most - of what's in their
output and input (`Depositor.tickEmpty`): a smelt left by a soldier gone off goes in the chests,
not stands there (live, 4 copper ingots stood in the camp's furnace and 4 in an outpost's). Armour then needs a table and a
chest's ingots, not a furnace and fuel where each soldier stands: live (field302), the farm squad
walked between a table with no furnace by it, a furnace 22 blocks off and a table 50 off, for copper
leggings, with 74 raw copper in chests.

The keep's wood party - the platoon sergeant's, `command.PlatoonSergeant` (operator, 2026-11-14: trees are everywhere - break from the dig, harvest
some, build crates at the depot and replant; a spruce every four blocks; the lumberjacks use axes)
is the foreman's errand in place of a rectangle, two builders at most and a third of the crew -
but one at least while the logs are under their reserve and the crew is two or more - never the
foreman, unless it's the crew's one builder with the logs under one cutter's load (16), when it cuts
(live, the keep's lone builder dug on at 0 logs). One
plants the keep's grove while it has a cell with nothing growing, with a sapling carried or trees
seen. Between them the builders and the stockpile hold logs against the logs' levels: under Class
IV's reorder point (below) - never under the reserve, 64 - the whole party cuts; from there to the
stockage objective - never under the most, 256 - one builder stays on it, a producer kept at work
so the reserve is refilled before it's an emergency (operator, 2026-11-17: an emergency is a signal
to change; live, the party went out at 3 logs and was one builder); at the most none does. The
party cuts where a keep squad last saw trees - or, with none seen lately, at the tree nearest the
depot the world model holds, a column topped with a log within 64 of it (live, the squads came up
from a night in the mine having seen none, and nobody cut at 3 logs) - a tree at a time, felled whole as the level is dug -
its logs and crown in a box of their own, only the wood in it dug, highest first, steps put up the
trunk to reach - and then those steps dug out, so nothing's left to stunt what grows there next; a
tree no log comes off in three minutes at its work (errands for tools, food or supply don't count
against it) - a trunk left floating over the mine's shaft - is let go and not handed out again; and with each tree down the cutter stands where its logs fell, under the
trunk, while its scavenger takes them up (live, one felled three trees and carried no more logs)
(`TreeFelling.dig`; operator, 2026-11-17: get all the wood, so the trees fall, so you get
saplings and replant; remove the scaffolding you added - live, cutters took what was in reach and
walked on, the tops and the leaves left). A squad gathering wood fells each tree it starts whole the
same way, up to a body's reach, and plants a sapling where it stood (`bot.supply.Gatherer`) - back with
them it's on the dig again and another goes - after
making itself a stone axe from the cobblestone it carries, a log in 15 ticks rather than the hand's
60. The rest dig. The foreman says it on the net: "KEEP WOOD 16", "KEEP PLANT x z". The grove is a
tree farm (§ 12) of 8 cells or more, sited with the depot out to 96 blocks (operator, 2026-11-17: several
groves, of what the ground holds, sought farther): of the ground in rings round the depot's stand that a
soldier can walk to from it, and no more than 4 blocks over its height, any depth under it - with
none, the wood party clears the nearest such ground whose trees keep it from being one, felling
them whole, and the grove is sought again every two minutes until it's sited (operator,
2026-11-17: we can clear an area for a grove as well) -
live (field350-364), with level ground only 6 under the depot's stand the keep had no grove at all,
and nothing was replanted. Live, a grove on a hilltop past the
site's bench had its planter put a pillar up the bench's outer row from the level to reach it, each
step the site's highest ground - clear of
the slab and its borrow pits, the depot, the mine's head, the farm and the camp, with room for 16
saplings or more, the flattest, then the nearest sea level, then the nearest. Live, eight builders
with a chest's worth of logs between them stood the depot at two chests, both full.

GREEN is everyone carrying food, and AMBER is some short but each with a means. The rating is
logged when it changes.

A soldier short of rations hunts at food 14 or below, or wounded and below food 18, where it would
heal, and at any food with game in sight: by day, out of contact and not walling in a patrol base, it
chases the nearest cow, pig, sheep, chicken or rabbit within 48 blocks of its squad's objective -
not of itself, or one hunt after another carries it off; 96 once it's starving, at the food 6 it
can no longer sprint at, since the ground round a camp is hunted out first - and within 4 blocks
up or down of it, as an animal in a cave below is near only as the crow flies. One animal is one
hunter's: the force's hunters share their claims, and the next goes to the next animal (live, eight
chased one twelve blocks down a cave and built steps toward it), and its walk to the animal needn't
match the animal's height. It strikes it each
time its weapon is charged and waits where it fell, on its drops, till the meat is in hand or nothing is left
there to pick up (`bot.supply.Hunter`); one it
gives up on after a minute's chase it leaves for two. Food comes first:
a soldier below food 18 with a ration in its pack, or wanting food with game in sight, puts down
its day's work - gathering, lighting, walling, farming, planting - at its next step, and eats or
hunts. Raw meat is a ration
like any other. It reports `Hunting`. Squad leaders aggregate their
soldiers' SITREPs into one for the platoon leader, with a LOGSTAT summed from the soldiers' LACE
(`command.Logstat`): hungry soldiers and the rations they carry (Class I), empty armour slots (Class II), bare-handed
soldiers and arrows (Class V), and casualties. These are the structured inputs the LLM-backed
echelons read - the same economy of attention doctrine optimizes for.

*Resupply:* the operator can set up a supply point - a chest at `minecraft.supply.point` - and
the platoon leader sees it next to the LOGSTAT. When the platoon leader gives a squad an objective there, the
`command.Resupply` drill sends each soldier short of a weapon or armour to the chest - but not
after dark when the chest is more than 32 blocks from the squad's objective: the squad shares what
it carries until dawn (live, one night every soldier short was sent 100 blocks across the open to
it, none went down the mine, and six died). A soldier
short of kit who comes within reach of the chest draws from it on its own initiative, whatever its
order (`bot.supply.SupplyRun`). It takes only what fills a gap - the best melee weapon if it has
none, and one piece for each empty armour slot (`bot.supply.Quartermaster`) - then wears the
armour and holds the weapon. Nothing restocks the chest but the operator.

## 5. Orders downward

| Order | Use | Source |
|---|---|---|
| **OPORD** | Full order, five paragraphs: **S**ituation, **M**ission, **E**xecution (incl. commander's intent), **S**ustainment, **C**ommand and signal ("SMEAC"). | FM 6-0 |
| **FRAGO** (fragmentary order) | Changes to an existing order - only what's different. | FM 6-0 |

*How we use it:* the platoon leader's objective to a squad is OPORD-shaped but small - situation, mission
(who / what / where / why), intent. For production worked over ground, its execution and sustainment paragraphs are the work area and the supply dump, computed by the chain of command, not the model (docs/echelons/platoon-leader/decisions.md). The squad leader's frequent re-tasking is FRAGO-shaped: a new
objective, formation, or interval against the standing mission. The platoon leader orders every squad in
one decision, so it divides the mission between them; its prompt says one squad can hold or
observe while another moves, and that a squad beside one in contact or weak brings it help.

An order stands until changed, and changed for a reason. The platoon leader sees each squad's standing
order and how it is going (for a patrol base: not laid out yet, how many blocks are still to place,
or sealed with the squad inside), and for
each squad either keeps it, exactly as given, or gives a new objective with the reason why, which
is logged (`[PL -> Bravo] changing the objective: ...`). A change with no reason is rejected
and the squads keep their orders. A kept order isn't re-sent: the log says `holds`.

The platoon leader's heights are guesses, so an objective is put on the ground at its x and z: the
typical height of the ground round it - not the top of a heap of old huts at a camp's centre -
looked for within 24 blocks of the squad's middle height - not one soldier's, which
might be stranded up a tower; from a squad down a mine, the surface over it, read through a tree's canopy to the
ground under it (`TerrainSurveyor.ground`; live, field592-595, an objective put on an oak's top at y=80)
(`NightRules.grounded`; the log says `put on the ground`). A MINE objective keeps its own, since
its y is a depth.

## 6. Replacements: rally point and link-up

| Practice | Content | Source |
|---|---|---|
| **Rally point** | A place the unit can reassemble at if it's dispersed - chosen where the unit last was secure. | ATP 3-21.8 (rally points) |
| **Link-up** | Two elements joining up safely: recognition at a distance, then up close, then moving together, then local security. | FM 3-21.9 ch. 7 (older manual) |

*How we use it:* a respawned soldier is a replacement. `command.LinkUp` reports it as
`LinkingUp` and moves it to the rear of the formation, so if the point man died the next soldier
takes point. While anyone in the squad is in contact the replacement holds at the rally point,
which is where the point man last stood with nobody in contact. Otherwise it closes on the nearest
- never one the recovery drill (§7) has, whatever that one reports: live, a soldier rejoining closed
on a builder in a dead end at a mine's bottom and stood on the stair above him at "no route" -
squad member, and within 6 blocks it has linked up and gets a formation slot again. After dark, one more than
32 from its squad holds where it respawned till dawn: live, three killed at the mine's faces respawned at the keep,
set off 110 blocks east across the dark, and each was shot on the way. Killed again where it waited, it links up
after all: live, one waiting at the world's spawn was shot there three times in two and a half minutes. With
its squad's mine for the night, it goes down that instead, neither waiting nor crossing the open (live, one was
shot four times in three minutes, at the spawn and on the way from it, its squad 140 blocks off and the mine 35). Recognition is
just knowing where the squad is.

Each death is a casualty report, a death `incident` (`app.FlightRecorder`, `app.SoldierState.died`): the server's
death message, its key and its killer, where the soldier died and which routine had its hands, how far it fell if it
stood 3 or more blocks higher in the 15 seconds before, and its last 5 seconds four times a second - position,
report, health, food, routine and the nearest hostile within 24 blocks. Deaths by cause are the store's to count
(`telemetry.sh deaths`).

## 7. Risk acceptance

| Practice | Content | Source |
|---|---|---|
| **Risk levels** | Low, medium, high, extremely high: how likely and how severe a loss the mission exposes people to. | ATP 5-19, *Risk Management* |
| **Risk acceptance** | The commander decides how much risk the mission justifies, at the level that owns the mission; subordinates operate within it. | ATP 5-19 |

*How we use it:* the squad leader's order carries a `Risk` (LOW, MEDIUM or HIGH), the health the
mission justifies spending to keep moving. The priorities are the mission first, then the
soldiers' survival, then avoiding damage. Today health is spent only on falls of more than 3
blocks, at 1 health per block beyond 3, cut by the worn armour's Feather Falling (3 points a level)
and Protection (1 a level) at 4% a point, capped at 20 points - vanilla's enchantment protection.
`command.Kit.fallProtection` carries it. Each soldier turns the order's
risk and its own condition into a fall allowance:
- **The floor:** it never falls below the risk's minimum health (LOW keeps 15 and spends at most 3 on
  a route, MEDIUM keeps 10, HIGH keeps 4). LOW's minor fall is the squad's standing risk decision,
  as a unit's SOP carries one so its leader isn't asked each time: a soldier a block too high on a
  roof or a ledge gets down without a call, and anything more is still CANTCO, the leader's to grant.
- **The price:** each point of damage costs extra route length - 40 blocks at LOW, 20 at MEDIUM, 5
  at HIGH - halved for a well-fed soldier because it regenerates.

So a safe route always wins when one exists, and a fall is planned only when there's none, on
foot or by the steps it can build (docs/echelons/soldier/capabilities.md). A soldier with no such
route - its own planner having tried building its way with whatever it carries - is stranded (but for one sent
along its own level with a pickaxe and fewer than 8 blocks: it waits on the stone it quarries for its gap, `Recovery.waitingOnABlock`): cut off in
a pocket, below where it's sent with no way up, or under the ground - more than 8 blocks of rock or
soil over it, a tree's leaves and logs not counted, and none of the ground it can walk to out from
under it, all of that ground searched - and sent to the surface, however big its cave (operator, 2026-11-17: a soldier digs itself
out of anything; live, Ivy stood half an hour in a stone slot 26 under a hill, her cave too big to
be a pocket). It's reported "no route" 20 squad cycles in a row (about
20 seconds), since one failed hop across the camp isn't a soldier stuck; "no route" to where it's
going outranks whatever its routine reports. The squad's recovery drill (`command.Recovery`) picks
the nearest squadmate carrying 24 or more blocks - one at a time, never in contact - and sets it
to build the engineer's stair down from where the stranded one stands (`bot.engineer.Stairway`,
an `Order.Place`). The stair runs one block down and one along from the ledge's edge to the
ground, the shortest of the four headings with clear air over it and no water under it. Each step
stands on a block of its own, so it's two blocks a step, built from the ground up. While the drill
has it, the squad leader is shown the stranded soldier as `Recovering`, at the rear of the
squad, not its CANTCO: shown the CANTCO, the squad leader took it for the mission's and reported
the mission one (in `SquadLeaderScenarioIT`'s `stranded` variant, 6 of 14 right; 14 of 14 shown
`Recovering`), and live the platoon leader spent the squad's days moving it to "resolve movement
issues". Nor is the squad's ground surveyed from where it stands: from one in a canopy, or in a
hole under the mine's landing, the squad was shown none of its ground reachable. A stranded
soldier carrying the blocks for its own stair - stone, dirt or logs - builds it itself from the
top down, nobody fetched: first a block under the ledge's edge, against its underside, since the
top step touches the ledge only at a corner, then each step and the block under it in turn. Live,
a soldier stood a quarter of an hour on a ledge with 8 logs, no squadmate carrying 24. One stranded
below - boxed in a pocket, with no stair down to lay, or more than 8 under the ground over it, where
a stair down leads only further in (live, one in a cave at y=-51 had a one-block stair down laid out
to its floor, carried no block, and stood) - gets the engineer's stair up instead, laid again from where it stands once it's more than 6 off every cell of it, and dug through any ore on its way whatever the pickaxe, the drop lost (live, an ore cell a stone pickaxe couldn't take was set aside, and the stair stood uncut) (live, one walked off 8 before it began, and stood under it with no cell in reach)
(`Stairway.up`; it cuts whatever a clear digs, `Clearing.diggable` - the force's own cobblestone included, so a pocket
walled or roofed in it is dug out of) - its hands the stair's alone till it's out, no load put in nor stack picked up, no walk to the supply point for food (live, a stranded soldier with no rations set off for one 115 blocks up whenever its hands came free, and its stair up was never cut), and never laid through the ground work's kept cells - the camp's walls and huts, its mine, a squad's stairs - and its cutting held only by a hostile within 4, not one in sight across the cave nor its own contact report (live, a spider 10 below held one on its stair all night; a skeleton across a cave held another till it shot him where he stood), nor given ground on the keep at all - its rectangle, the stockpile's cobblestone or a pit's dirt - nor anything to make, whose walk to a workshop would take it off the stair (live, an iron pickaxe walked one off its stair up every second),
past it, as on a stair down (live, two in a cave under the mine's stairs held theirs for both, with
no route to either, and stood; and one on a ledge with its stair down laid out held its for a
stockpile, its order the stair's, and stood) -: the cells to dig, one block up and one along a step to open ground, up to 136
steps - a tunnel to the surface from a dead end at a mine's bottom, as deep as a mine goes, just over
bedrock (live, one at y=25 under a head at y=70 was five short of 40, and one in a cave at y=-52 was
still under the ground at 64) - winding left or right of its
heading where a cave across the way or gravel over it stops it going straight (live, every one of
the four straight flights was), and never under sand, gravel, water or lava (the operator's rule:
cut above only toward what's known) - a cell of gravel itself is dug like any other, and gravel
over a cell the stair digs anyway falls into the hole and is dug again; what counts is what's over
the head room (live, the pocket at the mine's bottom was walled and roofed in gravel). With no way
out, the log says for each heading how far it got and what stopped it there. Carrying a pickaxe, the
stranded soldier digs it itself; otherwise the nearest squadmate with one digs it from the top, as
an `Order.Dig`. Live, a soldier waited two runs in a pocket walled partly in cobblestone, and
another, with a pickaxe and 263 cobblestone, stood a day in a dead end 30 blocks under the camp, a
12-step stair short. A squadmate is sent where no stair or cut is laid only to one up on a ledge -
a carrier from below, whose own route builds the steps it finds - never down to one in a pocket:
live, two squadmates in turn walked down to one and were trapped beside it. Stranded means cut
off: a soldier reporting no route that can walk no more than 128 cells from where it stands, by the
planner's own moves (`SoldierRunner.cutOff`, WayOut's measure of a pocket; the flood kept ten seconds while the soldier stands anywhere in it, `SiteGeometry.Flood`) - or, sent more than 6
blocks above itself, can walk to nothing within its order's height of that point, a cave of any
size under it, by a flood that ran out of ground and not of budget (one on a mine's stairs whose
flood filled the tunnels first was read as cut off): live, two soldiers stood a night shift in one of 866 cells at y=44, sent up to y=64,
and no stair up was laid. In a mine's galleries - under a squad's mine head, within 200 across of it - only the pocket
counts: the mine's stairs are its way up, past the flood's span (live, miners at their faces 90 blocks out were read as
buried a dozen times a night, given stairs up through the rock, and three crews stood empty) - and a sealed cave,
there or anywhere under the ground - its flood out of ground well inside its span, all of it under the ground, and
in a mine none of it within 4 of the mine's head - is cut off too: the soldier digs its way out by the drill's stair up (operator, 2026-11-20; live, field492-496, Eli in a cave of 313 cells
at y=20 a day and more, hurt where he stood; `SiteGeometry.closedPocket`). One with the ground to
walk - its order's goal out of reach, a squadmate in a pocket, a plot across water - isn't
stranded, and nothing is cross-levelled to or from one the drill has: live, the keep's foreman
spent a day on the stairs with rations for one in a dead end, "stranded" every minute on its way.
The drill's order - its own stair or cut, or a squadmate's - outranks ground work: live, a builder
in a dead end kept its keep strip's dig, 50 blocks off and up, over the stair out. A stair up outranks a
mining squad's walk to its mine too, since the rule above has already left its miners in the galleries be
(live, field671-676, Eli sealed in 60 blocks from Bravo's mine had his stair laid out at every restart, and
not a block of it cut). Without a pickaxe
and with nobody carrying one to come, the stranded soldier digs the cut by hand. With nobody to
fetch it and nothing to build with, the stranded soldier
goes down to its nearest squadmate itself at MEDIUM risk, over its own routine's stand: a fall
that leaves it half its health or more. Live, soldiers stood for an hour on hut roofs, the wall
and a canopy over the camp, a 4-block drop from the ground that the squad's LOW risk wouldn't take. With nothing
laid out, its stair or cut is looked for again after 30 reports (`Recovery.REPLAN_LOOKS`); and one the drill has
stays in its unit till it's out - a miner isn't dealt to its squad by day and its miners' unit by night, each move
beginning the drill afresh (live, one was dealt back and forth at every dusk and dawn, its stair never cut) - nor
sent off with a load for the depot, its hands taken from the stair each time (live, 49 times in ten minutes), nor
given rations across squads, a squadmate walked at it where nobody can reach (live, a level's only miner, all night);
and a giver isn't sent again for five minutes at one it couldn't walk up to (`Handover.UNREACHED_TICKS`; live, a
miner walked ten times at another squad's, near as the crow flies with rock between): the ground round it
changes - water it plugs, a squadmate's dig - and live, a soldier plugged the water barring its pocket and stood on
its walk down, the stair up never looked for again. A recovery lasts until the
stranded soldier has moved two blocks off where it was stuck. Its own report flickers as it
retries its route, and a recovery that ended with each flicker would pass the stair from one
squadmate to another. A soldier that reports CANTCO prices the riskier
order that would free it, for example "a route with falls costing 8 of my 20 health exists (MEDIUM
risk)". When the route it finds has no fall in it, the risk isn't what holds it - a squadmate in the
way, a stuck step - and it says so ("a route with no fall in it exists - held up on the way, not by the
risk"), asking for no riskier order. The squad leader then decides whether the mission is worth that. It can set risk for one
soldier (`SquadOrder.soldierRisk`), so freeing a stuck soldier at MEDIUM doesn't expose the rest of
the squad to falls. No fall is planned onto a stalagmite's tip at any risk: it adds 2.5 blocks to the fall and
doubles its damage (`WorldView.isStalagmite`; live, two soldiers dropped 13 and 22 blocks into caves onto one).

## 8. Actions on contact and the react-to-contact drill

| Practice | Content | Source |
|---|---|---|
| **Actions on contact** | The element in contact returns fire and takes cover immediately, without waiting for orders. | ATP 3-21.8 |
| **React to contact** (battle drill) | The rest of the unit moves to support the element in contact. The leader then decides whether to assault, bypass or break contact. | ATP 3-21.8 (battle drills) |

*How we use it:*
- **A squad's contact is over once it has settled, not between its bursts.** The squad is in contact from
  its first soldier's contact until none of its soldiers has been in one for 10 seconds
  (`command.SquadContact.SETTLE_MILLIS`), long enough that a phantom's passes or a skeleton's bursts are one
  contact; consolidation and reorganisation - the squad leader's rearming - follow that, and each soldier's
  contact is a contact report to a squad leader by rules once in it (`app.SquadCommand`). Live, a soldier alone went
  between fighting and not 262 times in an hour of night. The squad loop's own drills still read each
  soldier's report as it stands that second (`SoldierRunner`'s `squadInContact`, `ReactToContact`,
  `LinkUp`, `CrossLevel`).
- **Off the open before dusk.** The night's rule starts ninety seconds before dark, the walk from the
  keep's site to the mine and down its stairs (`ChainOfCommand.SHELTER_LEAD_TICKS`; operator,
  2026-11-17; live, two were shot on the open flatten floor after dusk).
- **No errands across the dark.** After dark a soldier on the surface makes nothing at a workshop more
  than 32 blocks off - a weapon for one bare-handed aside - nor draws metal from a chest more than 32 off,
  as no resupply walk goes that far; a respawn far from its squad goes down its squad's mine (operator,
  2026-11-17; live, two were shot on their way to a workshop for kit, and a miner set off 24 times in a
  night for two iron ingots in a depot 80 blocks off).
- **Never through a squadmate.** An arrow waits while another player stands within 1.2 of its line to
  the mark (`Ballistics.inTheLine`): live (field463), Ned was killed by Alice's arrow at a mob beyond him.
- **A creeper is got clear of at a sprint, past where its fuse goes out** - 7.5 off, not the 4.5 of where it
  lights: a creeper walks faster than a soldier backs off at a walk, and a lit one stands while it swells, so a
  sprint of its 1.5-second fuse outruns the blast (`ContactThresholds.CREEPER_DEFUSE`) - once it's come within
  4.5, where one lights; one never come that close is gone round, the route kept. Held within reach ten seconds
  all the same - followed down a tunnel - it's closed on. A soldier afloat can't sprint, so in water
  it doesn't get clear (the matrix's pond cells); and one followed keeps getting clear rather than working. One
  within 4.5 comes first, whatever's nearer - live (field595), Olga fought a skeleton 0.8 off with a creeper 1.3
  off, and its blast took her from 16 health to 2. And an archer comes before a hand-to-hand hostile out of reach:
  live (field598, field602), Jack, Mia and Ned stood "fighting hand to hand" a zombie 5 above or below them while a
  skeleton shot them dead - replayed on Mia's kept ground (`app.RecordedContactTest`), she stood; now she goes at it.
- **A soldier with a bow shoots far-away enemies** (operator, 2026-11-18) - a creeper too, from outside its
  blast (past `ContactThresholds.CREEPER_CLEAR`); one at arm's length is still got away from. Live, six
  soldiers were killed by creepers in melee in a few nights.
- **Boxed in within 4 blocks of an archer, it assaults** (`Contact.NEAR_AMBUSH`; ATP 3-21.8, react to a near
  ambush: in the kill zone with no cover to get to, assault through): hurt where it has stood a second with no ground
  gained toward cover or away, there is no getting clear of that one, and it is fought with what the soldier has - a
  sword, or its hands - unless it is out of a blow's reach with no walk to it. Past 4 blocks the exchange says, as for
  any soldier that can't get away: armed it closes, unarmed it keeps to what cover it has. Live, a soldier shut in down a mine with a bow and no arrows "took cover" where it stood for 37 seconds and
  was shot dead, and one in a pit at 3 health went between fighting and cover with the archer's range and did neither.
- **Boxed in under an archer more than 4 below, it backs off the lip** (`Contact.OFF_THE_LIP`; operator, 2026-11-28;
  ATP 3-21.8, break contact): armed, hurt where it has stood a second with no ground gained, the archer too far down
  to assault, it goes straight away from the archer - the heading that gains ground and leaves it over no drop - at a
  sprint, till out of the archer's sight, and holds there. A step that gains nothing is not tried again: after a
  second with no ground gained it walks a planned route to the nearest cell out of the archer's sight; after another,
  it says so - an alert, "no way off the lip", with the server's set-backs in the contact counted - and holds
  (`bot.OffTheLip`; each try is a contact's incident, "off the lip", with its means). A tick out
  of the archer's sight - its eye seeing neither the soldier's eye nor its body - spends no try. Ground gained is half
  a block from a mark over a second, a tick the server puts it back counting as none (`bot.Headway`); measured so for
  every archer it takes cover from, a soldier jittering along a wall or put back as it goes is boxed in a second after
  it is hurt there. Where the two sights differ - a band a few tenths of a block wide at a lip's edge, the soldier no
  longer seeing the archer's chest while the archer still sees its eye - the contact's own sight (the soldier's of the
  archer) is what ends it, and no hold left from taking cover keeps it standing there.
- **An archer with no shot is no contact** (`Contact.QUIET_SECONDS`): one no walk reaches, that hasn't hurt the soldier
  nor had an arrow in the air near it in 30 seconds, is let be at any range by a soldier at 10 health or more, and the
  soldier's work - and its squad's - goes on; an arrow, and it is contact again. Hurt, it keeps its cover. Live, a soldier down a gallery was held 32 minutes by a skeleton through the rock:
  cover inside the contact radius, carrying on outside it, as the skeleton shuffled across the line, her squad in
  contact all the while.
- **With no melee weapon an archer is fled at a sprint** - to cover in reach, else straight away - and on past
  its range, to 20 off, before the soldier goes back to its order (`ContactThresholds.FLED_PAST`): a walk away
  stays inside a skeleton's 15 blocks, and one that left contact at 9 off walked back into its arrows. In the
  combat eval matrix, bare hands against a skeleton come through 11 or 12 times in 12 on every ground - its
  follow range 16, so a flight past 20 breaks contact - and against a pillager among trees; against a pillager in
  the open, on hills and in a pond a third or less, its follow range 32 past the flight's 20.
- **An archer out of reach is closed on only when the exchange is won** (`bot.Engagement`): its time to kill - the
  walk to it, then its blows - against its time to die under the archer's shots after its armour, as the server's
  `CombatRules` cuts them. Not begun, it closes with half again to spare, else takes cover; begun, it finishes the fight
  while it outlasts the kill, and gets clear only when it would die first and can get clear alive. Getting clear is
  priced at the soldier's pace - a sprint, a walk, a swim, none boxed in - against the archer's, which follows to keep
  its range at about 2.2 blocks a second, out to 20 off (`Engagement.CLEAR_OF`): a swimmer can't, and fights (in the
  matrix's pond a soldier swimming off a skeleton was followed and shot dead). One whose steps at it gain no ground for
  a second isn't closing, and is reckoned to strike nothing. Live (field611), Eli at 0.6 health closed on a skeleton 6.4
  off and was shot dead; replayed on her kept ground she lives in cover. A health line in its place broke off fights
  soldiers would have won - four combat-matrix cells lost.
- **One that fights hand to hand is fought unless the soldier would lose outright and can get away** (`Engagement`):
  the margin is for closing on an archer under fire; one that follows brings the fight anyway. Getting away is priced
  at the difference in pace - a zombie keeps up with a walk, so only a sprint, food over 6, opens the gap - and one
  that can't be got away from is a fight forced, and fought. Backing off it whenever the exchange was short, a soldier
  with bare hands fled two zombies for good and was caught on hills (67% of that cell).
- **A lost exchange is a withdrawal, not a flight** (`Engagement.withdrawal`, `DeterministicSoldier.withdraw`): the
  soldier breaks contact - to cover from an archer, till cover proves none by its being seen or shot in it, else the
  heading that gains most - and keeps going while the hostile is near and in sight, or follows; clear of it, it holds
  where it is. Held there out of contact, the runner's rations are eaten - never with a creeper within 8 blocks, seen
  or not (`Rations.creeperNear`: a meal holds a soldier still a second and a half; live, one at 0 health began hers with
  a creeper 7.8 off behind a pillar, and it blew as she finished) - and in cover from an archer that can't see
  it, nothing within a blow of it, hurt (`DeterministicSoldier.eatsInCover`; live, field666, Eli sat a minute in cover at
  1 health with 12 rations uneaten and was shot dead) - not in the open of a fight, so a soldier in a long one goes hungry - in the combat matrix three archer cells on hills fell to 83% when the body stopped eating mid-fight,
  as no live soldier does) and it heals; past its line - the health it would close at, not begun, with the margin
  (`Engagement.line`; a stone sword's against a zombie about 11, bare hands' a whole 20) - it goes back to its work, and
  meets the hostile afresh if it's still in the way. Each step of the withdrawal is still the exchange's: one it can't
  get clear of after all - in the water, boxed in where no step gains ground - is a fight forced, fought to its end. With
  nothing to heal on (below 18 food, none carried) the withdrawal is over: no soldier holds for good.
- **An archer well below** - more than 4 blocks under the soldier, across a cave's drop - is out of a sword's
  reach whatever route might go down to it: the soldier takes cover and carries on, as from one it has no route
  to (the engagement doctrine's it-can-I-can't cell; `ContactThresholds.ARCHER_BELOW`). Live, three miners
  closed on skeletons in the caves under their faces and were shot 12-28 blocks down.
- **In water too.** A hostile treading water is closed on by swimming, as on foot: in the bot's battle
  simulation a soldier with a stone sword on a bank kills a pillager in a pond 1-4 deep wherever it is
  (`WaterCombatScenarioTest`).
- **An archer in sight within 16 is closed on** by a soldier armed for melee, shooting or not - a skeleton or a
  pillager, past the 8 blocks of contact (operator, 2026-11-20; `DeterministicSoldier.ARCHER_ENGAGE`): live,
  pillagers floating in a pond held soldiers off their work, fought by none. One it can't close on - below,
  or no route - that's out of contact and not shooting is let be, and the work goes on: not hidden from - but by a
  soldier under half health it is, as by one with no weapon (`ContactThresholds.HURT_HEALTH`; live, field568,
  Eli at 1 health walked back to his cave edge in a skeleton's line between its shots and was shot dead).
- **One that fights hand to hand, in the air overhead and higher than a sword reaches, is let be** till it comes
  down within reach - a phantom circling: a walk to under it is no way to it (`DeterministicSoldier.overhead`). One on
  a ledge, with ground under it, is the no-way-on-foot rule's.
- **The combat eval matrix** (`CombatMatrixTest`; operator, 2026-11-20): one soldier against one hostile, by
  its type (zombie, skeleton, creeper, pillager), the soldier's kit (bare hands, wooden or stone sword, sword and
  shield, sword and iron) and the ground (flat, hills, forest, pond) - each hostile following as far as vanilla's
  does, a skeleton 16, a pillager 32 - each cell held to what correct is there -
  never killed; never in a creeper's blast; armed against a zombie, it's killed; bare-handed, alive however it
  gets away - at 90% of its seeds, and printed as one table. Cells short of it are listed known, and come off
  with their fix. A fight's world goes on past the scenario's box (`SyntheticWorld.open`): a closed box's wall at 48
  cornered flights the open live world wouldn't. Each soldier has the server's body (the battle simulation's
  `scenario.Body`): food, saturation and exhaustion, regeneration, armour worn down a blow at a time, and its rations
  eaten as the runner eats them - below 18 food, out of contact only. Short now: the creeper on hills (83%) and in a
  pond (17%), where a sprint doesn't get clear, and a wooden sword or a sword and shield against a pillager on hills
  (75%) - a pillager keeps 6 off and follows at a walk, and on hills a soldier closing on one stalls on the ground or
  takes cover a crossbow still reaches. An archer is closed on straight while that gains ground, and
  by the walk to it - round a drop, down a ramp - once a step at it gains none (live, field597, Alice stood 46 s on a
  ledge 4 over a skeleton, stepping at the drop, and was shot dead); with no walk to it at all - a route only by
  building or digging - it's pinned, and taken cover from. Two at once (`CombatPairsMatrixTest`, correct: alive):
  short now, on hills, a creeper with a zombie, bare-handed (83%); every other pair comes through. By the soldier's
  condition (`CombatConditionMatrixTest`), and a zombie and a skeleton together by it too (`CombatPairsConditionMatrixTest`:
  met at 20 or 8, bare hands, a stone sword or full iron, on the flat, hills, a ravine, a cave - a roof three
  up, pillars floor to roof (`Terrain.CAVE`) - and a miner's one-wide branch; short, bare hands in the ravine, the cave and
  the branch):
  a stone sword against each hostile, met whole, at 12 and at 6, in no iron, a
  chestplate or the whole set, on the flat, hills, trees, a pond, either side of a ravine and under a cliff - correct as
  above, and against a zombie met hurt, got away from counts, as does one let be across a ravine with neither touched. A
  zombie's blow reaches only a body level with its own (`Battle`, vanilla's attack box): one in a trench under the
  soldier's feet doesn't hit it. Short now: the creeper on every ground but the flat and the trees, whatever the
  condition; met at 6 unarmoured or nearly, a skeleton in a pond (33%, the swimmer can't get clear and fights) and a
  pillager on hills, among trees or afloat (50-83%). A squad's melee (`CombatSquadMatrixTest`): two or three against a
  pack, every hostile killed, none of the squad, and no squadmate hit by a sweep in any cell - the swing struck as the
  server strikes it (`Battle.swing`); its sweeps took 22-92 hostiles a cell where they hit none of ours.
- **The response is one decision** (`bot.Contact.respond`, pure): which hostile is answered first, and what is done
  about it, from the soldier's kit and health, the hostile's kind and place, and what the ground says - asked of the
  soldier (`Contact.Ground`) only when it decides something, so the walks it plans stay on their one-second clock.
  `DeterministicSoldier` carries the response out. Its answers are tabled a row a combination (`ContactEvalTest`).
- **Each contact is an incident** (`bot.ContactLog`, a contact `incident` row), for an eval of it: when it starts and whenever the
  response changes, each hostile's type, place, distance, height off the soldier and whether it's in water;
  the soldier's health and kit; and the rule that chose the response - fights, shoots, takes cover (and why),
  backs off, gets clear of a creeper, carries on (no way between them; overhead). And when it ends - 2 seconds with no
  hostile, so one at the edge of contact isn't said begun and over each second - how long it went on and the
  health it cost.
- **A soldier hurt with nothing in contact says what's round it** (a contact incident, `hurt unseen`):
  every hostile out to 20, in its sight or not, so the shooter it didn't count is named for the eval of it - its
  ground kept at its death (`app.WorldRecords`; live, field605, a skeleton no line named shot Olga dead).
- **What's hostile.** The curated list (`tools/entity-hostility-generator`, `HostileMobRegistry`): what
  attacks on sight. The enderman, neutral till its eye is caught or it's hit, is on it for self-defense
  only - in contact within 3 blocks once it has hurt the soldier, never one merely passing at hand, never sought (`HostileMobRegistry.fightsOnlyAtHand`,
  `EntityTracker.AT_HAND`): live, endermen killed seven miners at the mine's base in two nights, none
  striking back - with a weapon: bare-handed, a soldier backs off instead (live, one punched one ten times and
  was killed; and live (field451), one armed soldier swung at three passing at the mine's bottom and was
  killed by them). And never looked in the eye, which is what provokes one: a soldier's facing as it's sent
  is turned down off any enderman's eyes within 64 (`bot.EndermanGaze`, vanilla's own test with a margin).
- **The soldier's reflex.** A soldier in contact fights the nearest hostile at arm's length
  (`DeterministicSoldier.tick`): it closes to its 3-block reach at a sprint, strikes when its attack has
  recharged, backs off inside 2.5 blocks, which is outside a zombie's reach, and holds in
  between. It gets away from creepers instead: of the headings round straight away, the one that
  gains it the most distance, so a wall at its back turns it sideways, and when no heading gains
  any it strikes the creeper, knocking it back out of its blast's reach. One that holds it inside
  its reach for ten seconds (`ContactThresholds.CREEPER_STANDOFF_TICKS`) - in a tunnel it can't
  be gone round, and backing off only keeps the distance - it engages: closes, and strikes (the
  engagement doctrine: both can reach, blocking the path; live, a miner stood a minute 2.9 blocks
  from one in a one-wide tunnel). No step in a fight -
  closing, backing off, getting clear, taking cover - is taken over a drop deeper than 3 blocks,
  the most the server charges nothing for, unless water lies under it, nor over lava, fire or
  powder snow before the ground, however short the fall (the operator, 2026-12-01: a soldier does
  not drop into a hazard; a waterlogged block is water): a route plans its drops,
  a fight doesn't, and soldiers fighting on the roofs of the camp's huts backed off their edges.
  Losing health with no hostile within 8 blocks
  means being shot at, so for 5 seconds it looks out to 16 blocks, beyond a skeleton's 15-block
  bow range, and goes for the shooter. Only a hostile it can see counts - nothing solid between
  its eyes and the hostile - so a squad walled into its patrol base (§14) isn't in contact with
  the monsters outside. A soldier with no melee weapon doesn't close on an archer (a skeleton or a
  pillager), which out-fights a bare hand from any range: it moves to the nearest spot within 6
  blocks the archer can't see, or backs off if there's none, and holds there while it's under
  fire. An armed soldier does the same when no route reaches the archer - water, a drop or a wall
  between them - checked once a second while in contact. Across water among trees, that cuts
  deaths from 36 in 40 to 12. A fighting soldier never jumps over water or lava: a jump is only
  ever up a block, since nothing says where one over a gap comes down. It swings each weapon at its full recharge, since a hit's damage scales with the charge
  (`bot.world.WeaponStats`, measured on the live server).
- **The bow.** A soldier carrying a bow and arrows returns fire: what it can see within 16
  blocks is contact, and one beyond 5 blocks - or one it can't close on, or any at all with no
  sword - it stands and shoots at rather than closes. It aims along the arrow's own arc, flying
  it as the server does (3 blocks a tick at full draw, drag, gravity), draws 20 ticks for full
  power, looses, and draws again; the bow goes in hand for it and the sword comes back after
  (`bot.supply.Quiver`). Seen live in `bow-against-skeletons`: skeletons on pillars no sword
  reaches, 17 arrows from five soldiers, both down.
- **The shield.** A soldier with a shield in its off hand raises it while an arrow is in flight
  within 16 blocks, facing it, and lowers it as soon as the arrow is past. An arrow seen counts
  as being shot at, as a hit does, so it goes for the archer. A raised shield stops a blow from
  in front once it has been up 5 ticks. Meanwhile the soldier walks at a fifth of its pace and
  can't swing, as the vanilla client can't, which is why it isn't held up longer: an archer it
  can't close on keeps shooting.
- **Out of reach both ways.** A hostile that fights hand to hand or explodes, out of a sword's reach with no
  walk to striking distance of it - no steps put, no block dug, since it can do neither - - water, a drop, a wall between - has none to the soldier
  either: it isn't contact, and the soldier carries on with its order - its work too, not paused as for a threat
  (`DeterministicSoldier.lettingBe`; live, field652, Eli's mine stood five minutes for a zombie 7.7 off) - and work
  pauses for no hostile past the soldier's own contact radius, 8, in sight or not (field654: 23 minutes for zombies 9 off); once it's within reach, it
  is (live, the farm squad stood a night's start "in contact" with one across from it, each
  stepping at it into what stopped it, none striking). It's looked for swimming too, not only on
  the ground: one in water stood "in contact" across two restarts, its drill held off; and three
  of a squad in a cave stood a night 5 to 8 blocks from creepers that had no way to them. And a
  creeper more than 4.5 blocks off, past its blast, is contact the soldier carries on through: it
  never closes on one, and one that didn't come on held three standing for hours; it goes on with
  its order, and closing inside that, it backs off. Its route goes round a creeper (operator,
  2026-11-16, the engagement doctrine: bypass): every cell within 5 blocks of one within 24 costs
  a route more, so a way round is taken where there's one, and a creeper newly in range has the
  route planned again (`Mover.CREEPER_BERTH`). Without it, a soldier walking past
  one closed to its blast, backed off, and never got by.
- **The squad's drill.** `command.ReactToContact` sends teammates within 24 blocks to support,
  ahead of the squad leader's next decision.
- **Work under contact.** The soldiers in contact drop their ground work - the keep's rectangle, the
  camp's ground, a levelling order - and answer the squad leader until it's over; the rest keep
  theirs, and aren't sent to support: that drill is for free hands. On the keep the ground under
  the fight is nobody's meanwhile (§17). The squad's side jobs - the wall, the lights, the mine's
  cutter, rearming past the basic load, the farm - pause for the whole squad as before. Live, one
  zombie at the keep's edge held eight builders off it for a quarter of an hour, every one of them
  answering the squad leader's "move to the keep" instead of digging.

In the combat simulation, three zombies on one soldier's flank kill a lone soldier 64 times in
100. A squad spread 10 blocks apart without the drill still wins, but loses its flank soldier 66
times in 100. With the drill it loses nobody.

A squad closing on one hostile stands round it, and a sword's sweep hits every body within a block
of what it strikes, squadmates included. The sweep has its place, and it's not always (operator, 2026-11-21): with
none of the force's in its box it's the swing - against two or more hostiles, the best there is - and with a squadmate
in it, never. The box is another player within 2 blocks of the target along each axis - as vanilla's, not a circle:
a block and half a player's and the widest mob's widths (live, field498-507, five soldiers were cut down by squadmates)
- its body meeting the target's box grown a quarter block up or down (`DeterministicSoldier.SWEEP_REACH`, `SWEEP_RISE`):
a flier two blocks over a squadmate's feet still sweeps it. Each swing is chosen by the server's own rules
(`bot.Strike`; `Player.attack`, `isSweepAttack` on the pinned 26.3): a hit is strong past 0.9 of its charge, a strong
hit sprinting is a knockback hit, and only a strong one that's neither that nor critical, on the ground, sweeps. So with
a squadmate in the box it strikes at full charge sprinting - full damage and knockback, no sweep, the sprint told the
server before the hit, which stops it - and with no food to sprint on, short of 0.9, its charge first started over by
the arm's swing alone (`PunchPacket`) if it's past that already. Never held: live (field584), four squadmates in one cell
of a slot each held fire for the others, and a zombie killed two of them. A sweep's damage to each body in its box is 1
and the sweeping ratio of the blow, the ratio Sweeping Edge's; a sword's knockback is an input to the choice too -
enchanted swords are to come (`Strike.Weapon`). It knows itself among
those players by its entity, not by where it stands: players don't collide, and live a squadmate a
tenth of a block from the swordsman was taken for it, and killed by the sweep at a third of a heart.

## 9. Pace control and supporting distance

A leader keeps the unit's elements within supporting distance, close enough to reinforce each
other in contact. When the unit strings out, the lead element halts or slows until the rest
close up (ATP 3-21.8, movement and dispersion).

*How we use it:* `command.Cohesion` halts the point man while a soldier who can follow is more than
24 blocks from him, the same distance the react-to-contact drill sends support. Every formation
slot is measured from the point man, so holding him holds the squad. Stuck soldiers (CANTCO),
replacements linking up and soldiers in contact don't hold the squad; each has its own mechanism.
The squad leader's prompt shows each soldier's distance from the point man, and the log reads
`[Alpha] HALT: point man waits for Bob`.

## 10. Close protection

| Practice | Content | Source |
|---|---|---|
| **Protective detail** | A team assigned to a principal moves with them, keeps a perimeter around them, and meets a threat before it reaches them. | ATP 3-39.35, *Protective Services* |

*How we use it:* the operator attaches the first squad (Alpha) to a player with `!escort` (or
`!escort <player>`) in game chat. `ChainOfCommand` takes it out of the platoon leader's command - the
platoon leader goes on commanding the other squads - and gives its squad leader the principal's
position as its objective, re-issued whenever the principal has moved 8 blocks. The principal
moves every tick, faster than any LLM decides, so `command.Escort` - a drill like the others - is
recomputed each squad cycle from where the principal is now:
- **The ring:** the soldiers stand evenly around the principal at half the squad leader's interval,
  at least 2 blocks out. TIGHT keeps them at arm's reach.
- **Interception:** each hostile within 12 blocks of the principal draws the nearest soldier not
  already fighting, stuck or linking up. The soldier's own reflex (§8) takes over once it's close.

A soldier who respawns goes straight to its slot in the ring rather than linking up with the point
man first (§6), and any soldier more than 8 blocks from its goal sprints, so the ring keeps up with
a principal on the move. Sprinting is the game's, at the game's price: the soldier tells the
server it's sprinting (Player Command), so the server charges the food it costs - 0.1 exhaustion a
metre, where walking costs none. An ordinary move is walked, whatever it carries: live, soldiers
sprinting every walk past 8 blocks ate eleven loaves a day each, about the farm's whole harvest.
An urgent one sprints: the ring's moves, an intercept, a teammate going to support one in contact
(§8), closing on a hostile it fights, and any move while under fire. Nobody sprints at food 6 or
below, where vanilla won't let a player, or with a shield raised. The squad leader still chooses the interval and the risk. The soldiers find the principal by its
offline-mode UUID among the entities they see; if none of them can see it, the squad holds the last
known position. Out of sight for 30 seconds - a principal who has left the game is gone from the
world - the escort ends, said on the net, and the platoon leader decides for the squad at once. `!mission`
ends the escort too and hands the squad back to the platoon leader.

## 11. Pre-combat checks

| Practice | Content | Source |
|---|---|---|
| **Pre-combat checks and inspections** | Before a unit is employed, every soldier is checked for the equipment the mission needs, and shortfalls are made good. | ATP 3-21.8, troop leading procedures |

*How we use it:* a soldier makes its own kit (`bot.supply.Armourer`, which also makes the pickaxe
of §12, several things at one opening of the table when it needs several). What it makes next is
a fixed table, the equipment ladder (`bot.craft.Ladder`), not a model's decision:

1. A weapon: a stone sword if it carries the cobblestone, a wooden one if not.
2. A stone sword.
3. A bow, from three sticks and three string, once it carries the string: string is a spider's
   drop, not something it goes and fetches. A soldier with a bow makes arrows - flint, a stick, a
   feather, four at a time - while it carries flint and feathers, up to 32. Short of arrows, it
   fetches the makings by day, round its squad's objective: with no feather, it hunts a chicken
   (§4's hunting, chickens only); with no flint and nothing else to gather, it digs gravel by hand,
   one block in ten giving flint, until it carries two.
4. A stone pickaxe, which mines iron ore.
5. A spare weapon, then a spare pickaxe, of stone - a wooden spare would spend the logs the first
   tools and torches want: a sword breaks in a fight and a pickaxe halfway down the mine, and the
   spare is in the pack. A
   piece of kit asked for is one more than carried when first asked, held to that while it's asked,
   so a spare is a second and not a third (`Armourer`).
6. An iron pickaxe, from the first three ingots (operator, 2026-11-14): it digs what stone can't
   - emerald ore, diamonds - and what it digs pays for the armour after it.
7. A shield, worn in the off hand and raised against arrows (§8).
8. Copper armour - chestplate, leggings, boots, helmet - from copper ore mined with the stone
   pickaxe and smelted: copper lies near the surface far more often than iron.
9. Iron armour: chestplate, leggings, boots, helmet.
10. An iron sword.
11. An iron axe, which chops a log in a sixth of the bare-handed time.
12. Two buckets (`Ladder.BUCKETS`), 3 ingots each, every soldier's and at any site's level (operator, 2026-11-22) - made
    next after the iron pickaxe (6), before the shield: the iron that feeds the force before the iron it wears - for water carried to a farm's holes (`bot.supply.WaterCarrier`): filled at
    a pond's source with two sources beside it, which fills again - never a lone one, which a bucket
    empties for good - up to 64 blocks off and 8 up or down, as a hole takes one bucket - and poured from the ground beside the cell, looking at the far side of it half way
    up: the server casts its ray along the look, stops on the ground beyond, and the water goes in the
    cell before it.
13. Diamond - a sword, then the armour, then a pickaxe - once it carries the diamonds: they're ore
    the miner takes beside its stairs (§16) with an iron pickaxe, not something a soldier fetches.
14. The tool load (`CrossLevel.TOOL_LOAD`): two each of melee weapons, pickaxes and shovels, of
    stone - a main and a spare: they wear out, and the next is in the pack (operator, 2026-11-15,
    the fighting load; four before it). What's past a soldier's load for its work goes to the
    depot (`bot.craft.LoadPlan`, below). Last, after the
    armour: protection first, and a rung whose makings can't be had is passed over.

A keep builder's work load - not the wood party's, whose load is its axe - comes before the ladder past its protection floor (operator,
2026-11-14: kit by role, protection and work apart; `bot.craft.WorkLoad`): once it holds a stone
sword, it makes stone pickaxes and shovels, whichever it's further short of, up to its share of the
keep's dig still to do, halved between the two, over a stone tool's 132 uses, plus one in hand,
the tool load of each at most.

**The fighting load by kind of work** (operator, 2026-11-15; ATP 3-21.18: the fighting load on the
soldier, the rest with the trains; `bot.craft.LoadPlan`, backlog/load-plans.md): surface work by the
base - the keep's hands, the farms, the woods, the camp's work - one sword, two pickaxes, two shovels, two axes, a stack of torches, armour worn and none
spare: surface work by the base is the safest there is, so its load is lean for room to work in
(operator, 2026-11-17: always have a sword, always have torches; no spares when working near the
base) - and a mine's cutters
mine - two swords, three pickaxes, a shovel, no axe, a stack of torches; food's basic load is
`Subsistence`'s. The best of each is kept up to its figure - an axe counts as an axe, not a
weapon - and what's past it, the worst of a kind, torches past a stack, and anything of no part of
a load - an emerald, a mineral of any kind, a diamond (`ItemClass.MINERAL`: redstone, lapis,
emerald, gold, quartz, amethyst), and armour carried rather than worn (live, a builder with 5 spare
pieces walked them to the depot and back every 70 s, his pack never emptied) - goes into the depot on
the soldier's next trip there with its loads, or on a
trip of its own once it's three slots: room in the pack for what the work digs, and the spare kit
in the depot for whoever's short. Only from what it carries, cobblestone and wood, never quarried or chopped
for. Live, builders climbed through copper armour while the dig's tools wore out with no spare.

No rung past what the camp's level authorises is made (backlog/sites.md, basis of issue;
`Ladder.authorised`): the iron pickaxe, the enabler, at any level (operator, 2026-11-15: it breaks the
keep's emerald - live, the camp fell to SHELTER when eight soldiers joined unarmed, with twelve raw
iron in a pack); at SHELTER nothing else that costs iron; at BUILDUP a shield, armour, an iron axe and a bucket too; diamond, and an iron sword, only once
it's ESTABLISHED (§ 17). Copper costs no iron, so copper armour comes at any level.

The rungs are ranked by survival gained per resource spent, as `CombatScenarioTest` measures it.
Against a skeleton, a stone sword over a wooden one saves 0.3 health a fight. A shield saves
2.1 more for one iron ingot, about what a chestplate saves for eight, and full iron armour 5.9:
the arrows on the way in do the harm, not the melee. Out of contact and out of a patrol base, a
soldier walks onto whatever lies within 6 blocks - a spider's string, a chicken's feather - and
leaves for a while what it can't reach (`bot.supply.Scavenger`). A rung is held
once something as good is, and one whose materials can't be had is passed over, not waited on.
A tool that wears out is made again, since it no longer holds its rung.

Off the ladder, a soldier without a bed makes one - three white wool over three planks. Each wool
can be made from four string in the grid (`Recipe.WOOL`), so a soldier short of it draws the
string it lacks from the depot, where the night's spiders' string is stored (`SoldierRunner.bedString`;
a keep builder keeps a bed's twelve), and, short of both, hunts sheep by day like the chicken for a
feather. Only white wool counts: a bed wants three of one colour, and most sheep are white. Placing
the bed and lying down in it are backlog/rest-plan.md.

A soldier on ground work - a dig of the camp's or the keep's ground, or dirt for a wall - makes a
shovel if it has none, stone if it carries the cobblestone: it digs soil and gravel with its
fastest shovel, a stone one in a quarter of the bare-handed time. Every other block it clears is
dug with the tool of its kind too (operator, 2026-11-13; `Hardness.Tool`, from the server's
`mineable/*` tags in the block registry): the best pickaxe for rock, the fastest axe for wood,
chests and tables, the fastest shovel for sand, a bare hand for glass. Fists are the floor
(operator, 2026-11-14: the best tool available, and sometimes that's fists): they break anything
but bedrock, slowly and for no drop - stone in 7.5 seconds for no cobblestone - so a soldier with no
pickaxe digs stone by hand rather than stand, for a way out, a snag or the ground. The one block it
leaves is ore whose drop needs a pickaxe of a tier it hasn't got (`needs_*_tool`: stone for iron
ore, iron for diamond), for a squadmate's pickaxe or until one is made, since dug with less the
drop is lost for good (`Clearer`, "leaves N ore block(s) its tools can't dig for their drop"). On the keep
such ore is set aside with the ground under it when no builder on the site, of any squad, carries
the pickaxe for it - one answer for the whole site, not each squad's nor each rectangle's holder's,
whose changes moved the site's highest ground and the level with them every second - and the site goes
on down past it - left in the dig it would hold the whole site at its level in lock step (§17) - and
with the pickaxe carried it's the strip's top again, cleared like any block. Set aside isn't done:
the keep's ground isn't flattened while any stands (operator, 2026-11-15), and its estimate (§ 17)
bills the iron pickaxe it waits on. Once ore set aside is at or over the level - in reach on its
pillar, or all that's left - or ore is left in a rectangle whose holder can't take it, the site's
nearest hand who carries the pickaxe for it takes it,
whatever its squad (`[Squad] Alice takes the ore set aside at 12 64 0`): live, the emerald was in
one squad's share and the one iron pickaxe in another's. A drop fallen where no
body can stand - into a gap a block high - is lost, not walked to: live, three builders in turn
stood a minute over one. A step or pillar it builds is of
dirt before cobblestone (`Footing.placeStep`): scaffolding, while cobblestone is a floor's and a
wall's. What stands in its cell that isn't solid and no block replaces - a flower, a torch, a
sapling - is broken first, at a touch (live, three builders stood minutes in the dig, each step into
a cell of wildflowers refused). One the server refuses eight times running in the same cell - the
soldier standing in it, say - isn't put again for ten seconds, and the line names the world
model's block there and under it, with its class (`RouteSteps.refusedStep`, "its step at ...
keeps being refused"); the blocks named in refused steps and stalls are counted, said at the 1st,
10th and 100th of a kind ("[Blocks]"), for the classes to fix: the soldier stands, and the stuck alarm and the recovery drill take it from there. Live,
a builder put one step every tick for four minutes, 700 times.

With no tree in reach for its kit's logs, or its torches' with ground to light and none carried, it draws 8 from the nearest surface chest seen holding
them, as metal is drawn, while the stores were last seen holding that many, or haven't been seen
since a restart (`SoldierErrands.drawsLogs`): live, a miner at the mine's head couldn't make a
pickaxe with 71 logs in the keep's depot, his own stockpile the camp's chest. The logs it draws it keeps
for its kit, up to a stack (`SoldierErrands.LOGS_KEPT_DRAWN`): only a soldier gathering wood stores its
16 as a load. Live (field452-454), a draw for 8 took a whole stack of 28 - a shift-click moves the stack -
and it went back in a minute later, the stockpile bare for the next.

A soldier on its order's work - cutting a mine, a wood or farm duty, building the keep - never digs
its kit's makings itself (operator, 2026-11-18: a farmer doesn't start chopping trees because it has
no hoe; `Armourer.digsItsMakings`): it says what it's short of, and draws it from the stockpile as
above - cobblestone too when it found no stone to dig, as logs when it found no tree
(`SoldierErrands.drawsStone`) - which the force's producers fill; what it can make of a batch meanwhile it makes - a farm's fence and chest
from its logs, its bucket set aside for the iron (`Armourer.makeable`; live, field508-512, the chunk farm's tender
gave up all three together, short of 3 raw iron). Live (field449), a night's mining took no ore while its
cutters went off to dig a log and iron ore for iron pickaxes, one killed out there. A soldier bare-handed - or short of a
stone sword, the phase's arms, with its own work CANTCO'd - still gets its weapon's makings itself: staying armed is
its own upkeep (docs/echelons/tenets.md; live, field536, a miner stuck with a wooden sword held the seizure a day). One
at work with a wooden sword keeps at it: farmers left their fences for stone in the squad simulation. Any other soldier
digs what it's short of and can dig itself: logs from the nearest tree within 16 blocks it can
stand beside, with its best axe if it carries one, and cobblestone or iron ore when its pickaxe is good enough and some is in reach -
a tree or ore looked for at any height it can walk to, up a slope or down the mine's stairs, and
ore met in a dig of the ground taken for its drop, not broken as a block in the way - every kind:
iron, copper, coal, and any other with the best pickaxe carried (`Digger.Target.ORE`), its drop
worth more than the dirt and cobblestone round it (operator, 2026-11-15) and never thrown away as
junk from a full pack -
only a block it can walk to a stand beside (`Armourer.spotFor`, a flood fill from where it stands):
live, builders left the keep for iron seen 40 blocks off through solid rock, and copper under a
blocked stair, and each stood 20 seconds at "no route" before giving up, every few minutes, all day.
It crafts what it can in its 2x2 inventory grid. What needs a table or a furnace it makes at one
standing within 16 blocks, walked to - only one of a kind the making needs, with a side it can walk to (live, a table left in a cave over a mine's bottom held a miner a minute): live, a soldier smelting copper walked to a table, and in its reach went on to the workshop, and back, for five minutes - or else at its squad's workshop. What's made is put on: armour worn, the best weapon in hand. And whenever its hands are
free, a soldier stands to: every two seconds it puts on any better armour it carries and takes its
best weapon back in hand, rather than the seeds or dirt its last job left there. A first wooden sword takes
about a minute. While crafting or smelting, the soldier stays where it began, since a window closes
on a player who walks away from it. A furnace burns one kind of fuel at a time: the soldier feeds
it coal (or charcoal) it carries first - eight smelts a lump - then a stack of planks that covers
the smelts, or failing that of logs, which burn as long; and its plan counts coal carried as the
furnace's fuel before it asks for planks, so a soldier with ore and coal and no logs smelts.

The squad climbs together. Nobody works above the lowest rung a squadmate is still working toward,
so the first soldier up the ladder doesn't dig out the ore the rest need for their shields. A
table is shared, since each player's crafting grid is its own, but a furnace isn't: whoever opens
it can take what's in it. So a soldier holds the furnace it smelts in until it has collected what
it left there, and a squadmate waits for it.

**Workshops.** A soldier never chooses where a table goes: the engineer sites each workshop
(`bot.engineer.Workshop`), and the soldier is sent to it.
- **The camp's**, at the camp's ground: for every squad whose objective is within 48 blocks of it.
- **A hasty one** at the objective's ground otherwise. It is sited round a table already standing
  there, if there is one, so the same workshop is found after a restart, and never in the squad's
  patrol base or on its wall. Its stand has a walk out to open sky (`Workshop.usable`): looked for from
  3 below the ground to 8 over it, a heap's top before a pocket sealed under the heap, which no walk
  gets into without digging - and the camp's workshop is sited again once its stand isn't usable.
- **The mine base's**, at the bottom of the camp's stairs (§16): for a soldier more than 3 blocks
  down, once the landing is cut. By night it's a mining squad's only workshop, so nobody climbs
  out into the dark for a tool - and no armour is made there: the shift's work is the ore, and
  armour waits for the day's workshop (live, the night's ore fell from 51 to 18 as miners queued at
  the base's one furnace for copper armour). Only for a soldier under the ground or within 32 across of the mine's
  head: one on the surface elsewhere uses its squad's own (live, a soldier on the surface 70 blocks off was sent down to a
  dried-up mine's base at y=-48, walked through the caves, and was stranded).

Each names a cell to stand in, and a cell each for the table and the furnace, on adjacent sides so
the stand stays open on the other two. A surface workshop also names a chest's cell, behind its
table or its furnace and in reach of the stand: the site's store (§12) - a chest already there a
block up or down first, since the ground at a depot moves, and no block is ever put against a
chest's face, whose click opens it (`Builder.support`), nor a chest's row cell named over another
chest, which it would shut. Live, a depot sited a block higher took its
own chest for none, and the chest put in its place, against the old one, never went in all night. A fixture not standing yet is fitted by the first soldier
that needs it (`bot.supply.Fitter`): it crafts the item - the table in its grid, the furnace from 8
cobblestone at the table - and places it into its cell. A fixture counts as standing only when its own block is in the cell:
another block there - a wall's cobblestone - isn't the chest. With no workshop sited, the soldier says so
rather than putting a table down where it stands.

Unordered, out of contact, a soldier makes only the weapon or the pickaxe it has none of
(`SoldierErrands.madeOnMission`): what it can't work or fight without - and its armour and shield from what's in its
pack, a rung under them it doesn't make passed over rather than barring them; armour and a shield from the stores too on the
platoon leader's armour check (docs/echelons/platoon-leader/decisions.md, "Armour"). The rest of the ladder - a bow, spares, buckets, a
shield or armour to be fetched for, the tool load - is climbed on the squad leader's order (`SquadOrder.rearm`), given by day, out of
contact, to a squad holding with no task (operator, 2026-11-22: soldiers do nothing without a command; a squad given
work does the work). Nor is a rung made that the soldier's load would put away (`LoadPlan.putsAway`). Each soldier also keeps back its share of the cobblestone its
squad's base still needs, so a stone sword never costs a wall. A soldier at it reports `Rearming`,
and the squad doesn't halt for it.

Contact outranks this work, as the react-to-contact drill (§8) outranks priorities of work. A
hostile it can see within 16 blocks, or the squad in contact, pauses the job (one out of sight - in a mine shaft below, behind a hill - doesn't): windows close, and the soldier
fights with what it has. Once clear, it picks up where it stopped. The exception is a soldier with
no weapon standing at an open table: the weapon is a click away, so it finishes it first. A fault,
such as no tree in reach or an answer from the server that never comes, ends the attempt. Any
half-crafted items go back in the inventory, and the soldier tries again a minute later. A failed
sword isn't reported as CANTCO: the check is the soldier's own, not its order, and the squad's
LOGSTAT already shows it bare-handed. A failed pickaxe is, when the order is to quarry stone.

## 12. Gathering materials

| Practice | Content | Source |
|---|---|---|
| **Class IV supply** | Construction and barrier materials - lumber, sandbags, wire - requisitioned or, in the field, obtained locally. | FM 4-0, *Sustainment Operations* |

*How we use it:* the platoon leader can give a squad an objective with `gather: WOOD` or `STONE`
(`command.Objective.gather`). Its soldiers gather nearest the objective on their own - within 16 blocks, and
when that's bare within 32, then 48, before reporting nothing left - dirt, which is everywhere, only
within 16: live, one dug dirt for its squad's hut forty blocks off by night and met a witch there;
a soldier digging for its own
tools' makings looks as far (`bot.supply.Gatherer`, digging with `Digger`, shared with §11): each works a log or a block of
stone no squadmate has claimed, checks it actually broke, walks onto the drop wherever it landed
(done once it's off the ground - a squadmate working the same trees often gets there first), and
stops at its load (16 logs, 32
cobblestone) or when anything nears. Logs are chopped bare-handed - a sword wears, and digs no
faster. Stone needs a pickaxe, or it drops nothing: a soldier without one makes a wooden pickaxe
first, the way it makes a sword (§11), from logs it carries or chops. Break times are the
server's - hardness over tool speed - with a margin, since the server times each dig. A soldier at it reports `Gathering`. One that finds nothing left in reach goes, while that order
stands, to one of the places its squad saw the resource, as for torch-makings (§15); with none seen
beyond the objective's reach it reports CANTCO, which the squad leader passes up so the platoon leader
can choose another place. To choose, the platoon leader
reads what each squad can see within 64 blocks of the soldier at its middle height: for trees and for stone open to
the sky, the nearest site and the two biggest (not cave walls, which no gatherer can
reach; and trees only where logs have leaves near them - a structure's logs, an ancient city's dark oak deep
under the miners, aren't wood: `ResourceSurveyor.leafy`; nor is a log a gatherer cuts but one under the sky,
`Digger.Target.underTheSky`), each with its count, distance and direction (`bot.supply.ResourceSurveyor`,
`command.SquadStatus.resources`). A soldier that can't make the pickaxe it needs - no trees in reach
- reports CANTCO too.

**Wood by duty** (operator, 2026-11-18; `command.WoodDuties`). A squad sent for wood works the forest
48 blocks across round its objective by duty, not as one body: each woodcutter has a strip of it to
itself - no two on one tree - stands only inside it (`Gatherer`'s box), takes a load of 16 logs to the
stockpile at a time, replants each stump it fells, and is exhausted once its strip is cut out, as an
`Order.Gather` from a box is. The strips are dealt once and kept (`DutyBook.wood`). A strip its own woodcutter
has looked over and found nothing in (`Gatherer.searchedEmpty` - given other ground, it looks that over first)
is cut out, and that woodcutter alone is moved: onto half of the strip with the most trees standing, cut along a
line between them (`WoodDuties.split`), whose woodcutter keeps the half its tree is in - the others' strips as they
were. One with no strip left to share stands by (`WoodDuties.Kind.STANDBY`), felling nobody else's trees. With no
strip left and logs still standing the wood is dealt out whole once more, five minutes on; with none standing, or
that second deal cut out too, the squad
leader says the wood is spent: the platoon leader's wood sightings drop it for a day, across restarts
(`ChainOfCommand.onWoodSpent`, `WoodSightings.spent`, `WoodsBook`), and the survey leaves its trees out -
looking for trees out to 112 blocks once every wood within its 64 is spent (`ResourceSurveyor.survey`) -
so the next squad sent for wood goes to the nearest other - and the squad's task reads DONE ("every strip
of the wood is cut out"), so the platoon leader gives it its next. With two or more, the last on the roster is the planter: it plants
the grid cells across the whole forest that the felling has opened to the sky (`TreeFarm.site`),
taking a sapling from leaves when it has none, while the scavenger picks up what dropped; with no opened
ground to plant, or all of it planted, its share isn't behind (`DutyBook.plantsNothing`). The wild
forest first; a grove once there is one (backlog/renewables.md).

The supply point's chest is also the stockpile; with no supply point set up, the stockpile is the
chest of the soldier's workshop (§11), fitted by the first soldier with a full load and nowhere to
put it, or a producer with its yield whose duty order has no dump yet (a camp just moved) - crafted from 8 planks at
the workshop's table, placed in its cell. A soldier with a full load walks it over - to
the nearest cell within reach of the chest it can stand in and get to (`app.ChestStand`), not the chest's own
cell, which no one can stand in - and puts in
the material it has a full load of (`bot.supply.Depositor`), and the rations beyond its basic load
(§4, Class I) - only that, so a soldier quarrying stone keeps the logs for its next pickaxe, which
wears out in 59 blocks. A trip past halfway is finished though its reason has gone - the squad put on other work -
since the walk back costs what the rest does (`Depositor.pastHalfway`; live, field618, Mia walked a load 40 blocks
out and back); a threat, the night or a routine before it still stop it. What the chest holds when it's
opened goes to the platoon leader (`PlatoonLeader.receiveStockpile`), shown with the supply point. It's drawn on
too: a mason out of blocks, when the stockpile was last seen holding a load of cobblestone, walks
over and shift-clicks stacks out until it carries a load (`Depositor.tickDraw`) before it digs any
dirt - so one squad's quarrying walls another's camp. Raw ore and ingots go through it the same way
(`bot.supply.MetalPool`): a soldier keeps the iron or copper - ore or ingots - its next piece of
kit takes only if it can make that piece with it, or with what the surface chests hold added -
which it then draws, ingots before ore, from the nearest chest last seen holding it (an outpost's,
the camp's, the main depot's) and still standing - one the world no longer shows is forgotten, not
walked to (live, a draw went seven times to a mine's old stash at y=24 that wasn't there), its armourer waiting rather than walking off to dig. Any other ore or
ingot it carries is the force's, and goes in once it has 3. Live, eleven raw copper lay in four
packs, none enough for a piece; and (field300) 74 raw copper lay in outpost and camp chests while
draws looked in the main depot's alone, and three soldiers wore no armour. Logs carried show in each
soldier's LACE (`Kit.logs`) and in the squad's LOGSTAT as materials.

Food is grown as well as gathered. The survey also reports ground to farm: the largest plot of
tillable ground, dirt or grass, with nothing solid above, at one height within 4 blocks of a water source, as a
"ground to farm" site with its cell count, at a plot cell beside the water (`bot.farm.FarmPlan`).
An objective's task can be `FARM`. The squad keeps the plot round the water nearest the objective,
the same plot while the objective stays put. Each soldier does the most pressing job left on it,
one cell at a time (`bot.supply.Farmer`), in this order:
1. With a bucket, its water holes (`FarmPlan.holes`): each dug from the ground beside it, a block of the
   cobblestone or dirt it carries put under one with open ground below - a cave - so its water stands (operator,
   2026-11-20: something under the farm's water), then filled from a pond (`bot.supply.WaterCarrier`); a fill
   or a floor that fails passes the hole over a while, and so does one whose pond has no route to it (field563,
   one watered 1,321 times in a quarter of an hour). A hole with no ground beside it to pour from - the farm's
   heaped ground standing round it - waits on the earthwork that clears it, not tried and failed (field566, 614
   failures at one took its farmer off the farm).
   Then its trenches (`Farmer.trenchToCut`), out from the pond a cell beside water at a time, so each
   fills as it's cut - a cell cut ahead of the water is a hole, and a route fills it in again -
   from the ground across the trench. The farmer cuts them itself: its earthwork, a clearing, never
   makes a cut that lets water in (`Clearing.letsInWater`), and a trench is that cut.
2. Its earthwork (`Farmer.earthwork`): digs off any cobblestone or soil on a plot cell - the whole heap, to its
   top, as the clearer cuts the highest first (live, field574, a cell's dirt under more dirt left 13 blocks no cut
   could take); from off the farmland, and from it at its level when no stand off it reaches (field576, a pillar
   two high on a plot cell, farmland all round, never cut); a heap at a time - the blocks whose columns touch - the
   nearest first, and one nothing reaches from off the farmland or on it - looked at from within 6 of it, not from far
   off (field592) - set aside a while for the next (field579, a
   heap's top out of reach at one corner of the camp farm held up a pillar 27 blocks off, the clear highest first) - and cuts
   the ground beside the plot down to its level, up to two blocks - an apron, so every cell is
   walked onto on the flat - but never a step the squad built (`SoldierRunner.scaffolding`), unless it's stacked on
   earthwork that isn't one, a pillar's top (field580, four one-block heaps capped by steps, the clear taking ground
   only from an open top, never cut): in
   the squad simulation a farmer dug its own step out of the hollow as dirt over the plot, its
   route built it again, and every jump up it that fell back trampled the farmland. Landing on
   farmland from over half a block tramples it back to dirt,
   and a route steps down onto it only at a price - a detour of 40 blocks is taken first
   (`Pathfinder.TRAMPLE_COST`), never a wall: with the farm tilled to its rim, every soldier at the
   camp stood with "no route" to the keep - and never builds a step on it, so a farm in a hollow
   was reached only where the ground happened to be level, and steps built out of it buried a
   third of the camp's farm. A chunk farm's ground is levelled to its template the same way: what stands over it,
   three high, dug top first, and its open or flooded cells - but its trenches - filled with dirt alone, farmland's
   ground (`Farmer.groundToFill`, walked to); what its fence, gates, field torches and chest stand on
   (`ChunkFarm.footings`) is cobblestone instead (operator, 2026-11-23, 2026-11-24), paved by whoever keeps the farm as
   a floor's cells are (`ChunkFarm.footingsToPave`, `TemplateGround.footings`) - open, or of ground a hoe tills - so no
   footing is tilled or sown, and none is ever in the farm's plot (`FarmPlan`); and what stands where a fixture goes -
   ground, rock or a chest in a post's or gate's cell, anything on a post but its torch, anything in a field torch's
   cell - is in the way, and dug (`ChunkFarm.obstructions`). A chunk floored a block below has its whole level laid and
   its footings paved (FarmSite's SURVEYED stage) before any of it
   is tilled, then planted (`FarmPlan.withChunkGround`: a footing left among farmland had no stand a route would take) - cobbled deepslate as cobblestone, the item a soldier places as it - and what roofs a
   water hole, a step included: the pour aims down past the block over the hole, and a roofed hole isn't poured, it
   waits on that earthwork (field581-583, a step over a hole and deepslate over the ground kept the camp's chunk farm
   SURVEYED for days). Then its chunk farms' fence, gates, chest and torches - four in the field a
   step in on the diagonal from each water hole, and one on every fourth fence post's top (`ChunkFarm.torches`)
   - with what it carries (`Farmer.fixtures`): a cell the builder can't place in passed over a while, the rest
   put up, and any of their gates shut, opened. The cell over a post reads solid to the route planner - a fence's
   collision is 1.5 high - so a fixture's cell is open when nothing stands in the cell itself (`solidHere`), and a
   torch or a gate, neither solid, is seen to have landed by what it is.
3. Harvests ripe wheat, for wheat and seeds to plant again - and whatever its job, breaks the ripe wheat of its plot
   within 4 blocks of its eyes as it passes, one every second tick (`InPassing.harvestInPassing`; operator, 2026-11-20:
   harvest moving forward): in the squad simulation a ripe field of 96 came in at 49 a minute, against 25 stopping at
   each crop.
4. Plants seeds on bare farmland, the nearest first, seeds in hand before it walks - and with seeds in hand, whatever
   its job, sows the bare farmland of its plot within 4 blocks as it passes, one every second tick
   (`InPassing.sowInPassing`): in the squad simulation a tilled field of 96 was sown at 213 a minute, against 45 stopping
   at each cell. Its seeds all sown on the way, the job's over, not failed.
5. Tills the plot with a hoe, breaking first any grass or flower on the cell: the server tills
   only under open air.
6. With no seeds, breaks grass for them, since one in eight drops some - out to 32 blocks, as a
   squad soon clears what grows near; with no grass there either, it draws 64 from the nearest chest holding some
   (`Farmer.outOfSeeds`; live, field603, the chunk farm's tender stopped, 187 cells to sow, the farm chests' seed unused).

A plot cell whose job fails - its place not walked to, the server not answering, a ripe crop it
can't reach - is passed over for two minutes, longer each time it fails again, by every soldier
farming there, and the rest of the plot is worked first. A walk to a cell with no route at all is
given up at once (`Farmer.unreachable`), not after the walk's allowance. A cell with a block at head height over
it - a hut's wall over the farm's edge - isn't tried at all: no one can stand on it.

**The farm by duty** (operator, 2026-11-18; `command.FarmDuties`). The soldiers on a farm are its
harvesters, each on a share of the plot of its own - a run of the plot's whole columns of x, so no
cell is in two shares and its walk stays short; shared among everyone farming the plot or one
overlapping it, whatever their squad or the water it's round, so two squads on one stretch of farm
have one set of shares and one baker (`DutyBook.onOneFarm`) - which it harvests and replants in one pass, keeping its seed and taking its wheat to the stockpile.
With three or more on the farm, the last on the roster is its baker: it draws wheat by its duty order (below) and
bakes it, keeping only its own basic load of the
bread, not the share any other soldier carries (`Depositor.keepsFood`; field664, its baker carried 162, the stores none), and the bread past its own load goes in. A harvester below its basic
load still bakes for itself - that's its own upkeep. With two, both harvest and bake as they go.
A chunk farm on the farm has one tender (operator, 2026-11-19: a single soldier at a time works a
specific farm; `FarmDuties.Tended`): the last harvesters on the roster each tend one - its chunk and
fence lines its ground, its chest its dump - while one harvester is left for the rest of the plot,
which the others share; the baker is kept. A lone harvester keeps the whole plot, chunk farm and
all. A tender's field is its chunk's plot, holes and fixtures; another harvester's field leaves out
every tended chunk its ground's box takes in (`DutyBook.field`) - and a chunk farm no tender has and no share holds
the chest of, its ground not level yet and off every strip, is the nearest harvester's.

Each producer's duty reaches it as one value, its duty order (`command.DutyOrder`, `FarmDuties.orders`,
`WoodDuties.orders`): the duty (harvester, baker, woodcutter, planter), the ground it works and the dump
its yield goes to - where the squad's yield is stockpiled (its workshop's chest), else the camp's dump
(docs/echelons/platoon-leader/decisions.md); a chunk farm's tender's, the farm's chest. A baker's names its makings too
(operator, 2026-11-21: the soldier is how; where, what and how much are the squad leader's): the chest it draws wheat from -
the nearest the stores book knows holding some, re-pointed to the next when it runs dry - the table it bakes at, the camp's
workshop's while it stands, else the keep's ("no table standing" with neither), and
its batch of 8 loaves (`DutyOrder.making`). The baker executes it and decides none of it (`command.BakerDuty`): it draws
from that chest only, whenever it carries less than a batch's wheat (live, field657, drawing only below a loaf's, its baker
sat on 15), up to the most whole batches a stack holds; it bakes once it carries a batch's; and it bakes at that table only -
no other table is used, and one out of sight is walked to by its workshop's stand (`Crafter.workAt`). A producer puts its
load in at its order's dump while a chest stands there, else stockpiles as any soldier does (`DutyBook.dump`). The squad
leader writes it each cycle, and says it when it changes: `[Alpha -> Alice] DUTY: harvester over x
6..8, z -4..4, the dump at (3, 64, 2)`; `[Alpha -> Dana] DUTY: baker, the dump at (3, 64, 1), drawing from
(3, 64, 1), at the table at (1, 64, -2), 8 a batch` (`app.DutyBook`).

**Timeliness** (operator, 2026-11-18; `command.ShareWatch`). The squad leader holds each share, spell by spell of three
minutes, to what it should yield in the spell (`command.DutyYield`), by what's in it to work as the spell opens: a baker
its batch while a batch's wheat is stored or carried (fewer for less), a harvester a sweep - 8 - once that many of its
cells stand ripe, a woodcutter 4 logs, a planter a sapling while its wood has ground opened to plant. What it yielded is
the errand ledger's count (`ErrandLedger.made`): what the duty's routine - the armourer's bread, the farmer's wheat, the
gatherer's logs, the forester's saplings planted - added to the pack tick by tick, and what it picks up within 3 s of
letting go (a felled log reaches the pack after its dig); not a draw's or a deposit's, and not a product merely
changing. A spell ended short is the share behind, alarmed once for each cause and answered by its rule - the
table, the source, the ground, other work, or a gap report up (docs/echelons/squad-leader/decisions.md); a spell that
meets it after is `back at its share`. Nothing to work - a plot growing, no wheat stored - is no spell, and a share
behind is behind no longer. A fight isn't nothing to work: its time is the hands' `CONTACT`'s, the cause it's said as.
A soldier of a squad on FARM, TREE_FARM or WOOD with no share for three minutes is alarmed as holding
without one. The platoon leader's part is the squad's: with half or more of its producers behind,
`[Alarm] [PL] Alpha's gathering wood is behind its order`, and the squad's progress - what the platoon
leader is shown - says how many are behind.

Each job is an expect script: stand on the cell - landed, not still coming down onto it - item in hand, use it on the cell, and done when
the server's block update shows farmland or a sprout. A ripe crop within 8 blocks is harvested at once; one farther
waits for 8 ripe to sweep nearest first, since ripe wheat keeps (`Farmer.HARVEST_BATCH`; live, field617, a farmer walked
27 blocks for each crop as it ripened). Sowing the same: a bare cell far off waits for 8 bare (live, field631, 30 to 38
blocks for a seed). A soldier without a hoe makes a wooden one,
and one carrying eight loaves' wheat bakes it into bread, the ration every soldier eats (§11) - on an
errand of its own, never held up by other kit it's short of the makings of; a bare-handed soldier's
weapon still comes first. It reports
`Farming`. Each ripe wheat gives seeds back, more than its cell takes to sow again, so a soldier
keeps two stacks (128) and, at three or more, throws the rest away a stack at a time
(`bot.supply.Pack`): live,
farmers carried up to 580 seeds, packs full, and a harvest's wheat had no slot to go to. And a
pack down to 2 free slots throws away its smallest stack of what no routine uses - rotten flesh,
bones, gravel, phantom membrane: an item of no class (`bot.world.ItemClassRegistry`) - never the
one in hand, and an item it threw away and picked back up isn't thrown again for 5 minutes, a drop's life on the ground:
live, one standing still picked it straight back up, and threw it 454 times. With none of that to
shed, a full pack sheds its bulk, worth least first: dirt past two stacks (`Pack.DIRT_KEPT`), then
seeds past theirs, then cobblestone past five stacks (`Pack.COBBLESTONE_KEPT`) - never ore, ingots
or tools (operator, 2026-11-15: almost never dirt over iron; live, a soldier with twelve raw iron
carried 586 dirt and had no slot for the pickaxe it was crafting). A keep builder keeps less in
its pack: a stack of dirt to climb on, a stack of seeds, 16 saplings, no fences, 8 string, 16
flint, one crafting table (`SoldierRunner.KEEP_PACK`; operator, 2026-11-17: fill a slot, dump it
when something better comes along, and optimize the travel away - live, builders walked a few
dirt, three slots of seeds and five tables to the depot and back). Past that, what the depot is
under its most of goes in on the builder's next trip, and only what it's at its most of is thrown -
from one slot more than the load trip's mark, so the trip carries what's worth the walk (the
stockpile's levels, § 4). Everyone else stores what it carries past its own keep the same way
(`SoldierRunner.CARRIED`, `MINE_CARRIED`). What's thrown is left where it lies, no squadmate's
scavenger fetching it back to be shed again (`SoldierRunner.thrownNear`). And part-stacks of one item are
merged, the smaller onto the larger (`Pack.mergeable`), for what stacks to 64 only - a tool put on
a tool swaps them - and an item merged isn't merged again for 5 minutes, so one the server
didn't merge never holds off the rest of the pack's keeping. The hotbar is kept as the operator keeps
his (2026-11-15, 2026-11-22; `bot.supply.Hotbar`): the tools of the trade a switch away, never fetched
from the pack while the work waits. The best weapon in the first slot, always - an attack comes at
any time; the best pickaxe in the second, the fastest shovel in the third, the fastest axe in the
fourth, the bow in the fifth; a stack of blocks in the sixth, dirt before cobblestone, to stop lava or water with at once;
food in the second to last, torches in the last. The seventh slot - and the fifth with no bow carried - is for a hoe or a
bucket and what a routine swaps in for the moment; anything else between, an emerald or a spare
sword, goes to the main pack. A dig takes its tool from where it lies: in the hotbar it's selected,
no swap (`Footing.hold`). With its hands free a soldier makes a swap a tick till it's laid out. Food to
eat, a block to place, a hoe are swapped into a slot between first (`Inventory.spareHotbarSlot`,
one rule for every routine), else a second of a kind carried elsewhere - never the one in hand:
live, a soldier whose hotbar was nine weapons and tools couldn't eat or build. And no
position goes to the server with a coordinate or angle that isn't a finite number: it's said as an
error with what the soldier was at, and not sent - the server kicks for it, and live one soldier
was kicked and rejoined 671 times in forty minutes.

Wood is grown when it runs out. An objective's task can be `TREE_FARM`: the squad plants saplings
round the objective, on the world's grid of every fourth block both ways - x and z each two past a
multiple of four, so groves sited apart or again line up (operator, 2026-11-14) - of open dirt or
grass within 8 blocks, with room to grow: its trunk's column open seven blocks up, and the ring a block round it open
over the trunk's top three, where a birch's leaves form (`bot.farm.TreeFarm.plantable`) - leaves not counted against it,
since a felled tree's decay in minutes and its stump is replanted under them (operator, 2026-11-21).
Birch is the farm's first tree - one straight trunk to a predictable height, with no giant form -
and spruce its second. A soldier plants birch if it carries any, then spruce, then any other. Out of saplings
while it plants, it draws a stack from the nearest chest holding them, birch first, then spruce (operator,
2026-11-25: look in the chest before planting; `SoldierErrands.makingsDrawn`, `Depositor.takeOrder`, one ranking,
`Forester.saplingRank`) - it breaks no leaves while that draw is to come (`Forester.drawing`); with no chest to
draw from, or the one that holds them barred, it breaks leaves for one, birch leaves first, then spruce; one leaf block
in twenty drops a sapling (`bot.supply.Forester`). Past its stack, the least wanted go back first
(`StockLevels.toStore`). What it hasn't planted goes back to the stockpile with its loads once it's off the planting,
a stack a load whatever the stores hold, a miner's too (`SoldierErrands.PLANTER_CARRIED`: no one else carries
saplings); a keep hand planting keeps its saplings through the dig's trips, the rest of a digger's strip as before. A cell one forester couldn't plant - not stood in, its sapling refused -
is passed over by every forester for a while, as a farm's cells are (live, field618: one walked at 22 times in turn).
The camp's grove is a tree chunk (`bot.farm.TreeChunk`, `app.CampTrees`): one chunk within 64 blocks of the camp,
beside a wheat chunk, flat with half its trunk cells at the least able to take a sapling - the more the better, and
its plot those cells, none buried walked at (`TreeChunk.plantable`) - then sea level, then near - 16 birch at local 2, 6, 10 and 14 both ways, nine ground torches,
a chest, the chunk farms' fence - its trunks the wood standard's and a TREE_FARM squad's wherever its order points - and the order itself moved
to the bare grove when it points more than 24 blocks off (`DayGuardrails.GROVE_NEAR`; field647, squads led away from their foresters) (live, field645, a squad sent
onto the camp's hill planted the ground being flattened); once its trunks are in, its forester puts up the torches
then the chest with what it carries, and has them made when it has none - a chest, torches from coal (`Forester.wants`); and the keep's grove left out of
the count while the camp has it (operator, 2026-11-21: the renewables close by; live, field630, foresters walked 200 to
330 blocks to the keep's grove at (-34, 68, -113)). A planter with no saplings is handed 4 by the nearest squadmate carrying any -
cross-levelling's, as logs and tools are (`CrossLevel.Item.SAPLINGS`; live, field630, foresters failed for want of a
sapling 117 times in a run while squadmates off the grove carried 6 and 11). And only a planter carries saplings - a stack; anyone
else's go into the stockpile with its next load (`SoldierErrands.PLANTER_CARRIED`; operator, 2026-11-21).
Planting is an expect script like the farm's. The trees that grow are logs like any others, for a
squad sent for WOOD there. A squad that sees no trees is told, on its resources line, that its
wood has to be grown. The soldier at it reports `Planting`.

## 13. Cross-leveling

| Practice | Content | Source |
|---|---|---|
| **Reorganization** | After contact the leader redistributes ammunition and equipment, so no one fighter runs dry while others have plenty. | ATP 3-21.8, consolidation and reorganization |
| **Cross-leveling** | Supplies move laterally, between units at the same echelon, rather than waiting on resupply from above. Doctrine describes it at company level and up; here it's the same idea within a squad. | FM 4-0; FM 4-93.51 ch. 9 |

*How we use it:* a soldier that needs logs for a tool (§11, §12), has tried to chop them and found
no tree in reach, is short; so is one below its resupply mark of 32 rations (§4). `command.CrossLevel`
pairs each with the nearest squadmate carrying more than it needs: a giver keeps 3 logs, enough for
its own next pickaxe, and hands over the logs short; rations go one at a time from any squadmate
carrying two more than the one short, no keep held back in a famine (operator, 2026-11-17: use it
if you need it, the reserve included; live, 12 of 16 had none while the farm squad's 12 and 13 sat
under a keep of 15) - rations go across
squads too (§4, Class I). A bare-handed
soldier - a replacement respawns with nothing - gets a squadmate's spare melee weapon: the worst
of those it carries beyond its best (`Inventory.spareWeaponSlot`), never the one in hand. Weapons
are paired first, then logs, then rations, and a soldier is in one hand-over at a time, giving or
receiving. Then the tool load (§11): a soldier with fewer than two pickaxes or two shovels gets one
from the nearest squadmate with more than two, the worst it carries (`Inventory.spareToolSlot`),
one at a time. A weapon goes only to one bare-handed: two soldiers each holding one would hand a
sword back and forth. A replacement still linking up gets nothing until it has: the squad reorganises round
it once it's back. Nor does a soldier making its kit (`Rearming`): mid-craft its weapon can be on
an open window's cursor, where it isn't counted. Nobody cross-levels while
the squad is in contact, or from a soldier linking up - nor with one more than 6 blocks up or down
(`CrossLevel.HANDOVER_HEIGHT`): a hand-over is a walk, not a climb, and live a giver built steps up
a hillside to a squadmate fourteen blocks over it, for one ration.

The giver (`bot.supply.Handover`) walks to 2 blocks short of the receiver, faces it, and throws the
logs across one at a time (a THROW click on its inventory). It then backs off, because the server
gives a thrown stack, two seconds after the throw, to whichever player touches it first. The
receiver walks onto dropped items within 4 blocks of it. With the logs in hand, its tool attempt
restarts at once instead of waiting out the minute's cooldown after a failure.

The giver reports `CrossLeveling`; each soldier's LACE shows the logs move. The squad leader isn't
asked: pairing is bookkeeping, done deterministically like the other drills.

## 14. Patrol base

| Practice | Content | Source |
|---|---|---|
| **Patrol base** | A defensible position held for a set time. Security first, then the leader's *priorities of work*, each a task with a time and a measurable standard. | ATP 3-21.8 ch. 7; FM 3-21.8 (2007) |
| **Survivability** | Positions start hasty and are improved toward deliberate; overhead cover matters most. | ATP 3-37.34 |

*How we use it:* the platoon leader knows the time of day: Set Time's overworld clock, advanced with the
game time between the updates that carry it (`app.OverworldClock`), becomes `command.TimeOfDay`. Dark runs from when the server's day timeline dims sky light enough for monsters to
spawn in the open, tick 13178, to sunrise, tick 24000: spawning stops at 22822, but what spawned
walks until the sun burns it, so a squad stays in until then - the stand-to before first light. The platoon leader's and squad leaders' prompts say how many
minutes until that changes. At night, each squad not sealed in a patrol base is told so on its own
line of the platoon leader's prompt, rather than left to be worked out from the time and its state; by
day, with more than two minutes of light left, each squad still in or ordered to a patrol base is
told the night is over.

An objective's task can be `PATROL_BASE`. `command.PatrolBase` lays out a hasty hut around the
squad: a 2x2 floor for up to four soldiers (3x3 for up to nine), walls two high, and a roof over
walls and floor, so each roof block has a neighbour to go against. That's 40 blocks for a squad of
four. The site is the nearest level footing within 8 blocks of the platoon leader's point: every floor
cell standable at one height and walkable to from where the squad is - not an old hut's roof two
blocks up - never rubble or a slope, since the model's point is a guess - and a
block clear of any other squad's hut, since the platoon leader may send two squads to one point. Each
block of the hut already standing counts as a block nearer (`PatrolBase.Plan.standing`), so a hut
built before a restart, its doorway cut on the way out, is taken back and only the doorway rebuilt.
A re-issued objective whose search square holds the site already laid out keeps it, so the
outline doesn't move under the soldiers.

Each soldier goes to its own floor cell. Once all are inside, each builds from where it stands
(`bot.supply.Builder`): cobblestone first, then dirt, then planks, then logs. A soldier carrying
less than its share of the hut's blocks first digs dirt by hand (`Resource.SOIL`) - from the camp's ground over
its level within 24 blocks, ground that has to go anyway (`app.CutFirst`; operator, 2026-11-20), or else a few
blocks off the site, clear of the walls - and one that runs out with the hut still open goes out for more, so a
squad with nothing to build with still shelters by night; the
platoon leader's LOGSTAT counts dirt, and tells it so. Each block is placed against a
solid neighbour's face and checked against the server's block updates; a cell that won't take a
block after three tries, or whose stand it can't get to, is skipped - for a minute, twice as long each time again,
up to ten (`Builder.SKIP_TICKS`), never for good; after the first miss the soldier digs the cell, since a flower
or sapling there blocks a placement until it is broken. A soldier at it reports `Fortifying`, or CANTCO when it runs
out of blocks. The platoon leader's LOGSTAT says whether the squad carries enough for the base it still
has to build - a whole one, what's left of one under way, or nothing once it's built - so the model
never has to add up the numbers itself, nor read blocks spent on walls as a shortage.

The standard is re-checked every second while the squad holds its base, not just once, since
anything can break a wall after it's built (`PatrolBase.Plan.breaches`). A flood fill from the
floor finds every way in: a missing wall or roof block, a dip under a wall, a hole in the floor.
Each goes back on the build list. A soldier whose finished build loses a block logs the repair,
usually within a second. Soldiers stand on the exact centre of their places, since a body off
centre leans into the wall cell beside it and the server won't place a block there. While the
squad holds its sealed base, its squad leader isn't asked to decide anything and the squad reports
InPosition. From inside a sealed hut no ground is reachable, which would otherwise read upward as
CANTCO.

Where the operator sets it, no squad spends the night in the open: every squad works the night
shift down the camp's mine, and comes up as the sun does. The rule and its timing are in
docs/echelons/platoon-leader/operator-rules.md.

The base is lit as well as sealed. Light is checked alongside breaches (`PatrolBase.Plan.unlit`):
a torch gives its cell block light 14, which falls by one a block through open cells. A floor cell
left at 0 is ground a monster can spawn on once no soldier is within 24 blocks. Overworld monsters
spawn only at block light 0, and never within 24 blocks of a player.

A squad with a base to light and no torch has one soldier make them before it seals itself in
(`bot.supply.Torchmaker`), using what squads carry: 3 logs, and 8 cobblestone if the workshop has
no furnace yet. The soldier makes them at its squad's workshop, sited clear of the hut (§11):
1. Planks and sticks in the 2x2 grid.
2. The workshop's table and furnace, fitted if they aren't standing.
3. A log smelted to charcoal, with a plank for fuel.
4. Charcoal over a stick: 4 torches.
Contact pauses the work as it does a sword
(§11). A furnace keeps smelting with nobody at it, so the soldier collects what it left there before
anything else when it comes back. The others wait inside, since building starts
only once all are in, and a bare-handed one may make its sword meanwhile. Once the base is sealed
and dark, a soldier inside with a torch puts it down where it stands.

A squad sealed in with no torch - after a restart, or after its torchbearer's run failed - lights
the base the same way. A soldier who carries the makings cuts a doorway toward the workshop
and goes out; the doorway stays off the build list until a torch is back inside, then is rebuilt
and the torch goes down.

The log reports "SEALED and LIT", or "UNLIT at" with the dark cells. While the squad holds the
base, its walls and roof are off-limits to digging: a soldier short of wood looks for a tree, not
the log wall it shelters behind.

When the platoon leader moves the squad on, the soldier inside nearest the doorway breaks a doorway out
(`bot.supply.Breacher`): two wall blocks, on the side facing the platoon leader's new objective, preferring
a side whose outside cell has room to stand and ground under it (`PatrolBase.Plan.doorway`). It
uses a pickaxe if it has one (1.5 seconds a block), bare hands if not (10). A fight only pauses the
base: the squad doesn't cut its way out mid-contact, and it keeps the site, so when the fight is
over it goes back to the hut it was building rather than laying out another in the open. A squad needn't remember its base to leave
it: a soldier the world shows shut in a small room (`PatrolBase.enclosing`: a flood fill from where
it stands, through gaps a body fits through, down into a hole and up a step with headroom, runs
out within 16 cells - a pit in the floor is part of a roofed room, not a way out, though a drop
in the open is: a trench by a wall is one a soldier pillars out of) cuts
its way out the same way, so a squad that wakes up sealed in after a restart, or walled in by a hut
it never finished, walks out - but not one down its mine, whose tunnels wall every soldier in them
(live, a miner at y=30 was taken for shut in, the mine for the squad's base, and its way out cut
from the stairs' top for an hour), nor anyone on the flatten's ground or its bench, walled by its
trenches and steps; one of either boxed in is the recovery drill's. And a soldier the squad's drill misses - reporting "no route" from a
pocket it can walk no more than 128 cells of by the route planner's own moves, under the walled
camp's own floor - breaks the wall
nearest where it's sent from where it stands (`bot.supply.WayOut`), keeping to that break until
it's made however its reports change, and never through a wall's line, the camp's included. Only
toward a goal within 3 blocks of its own level: one far above or below isn't a wall away, and the
way there is the recovery drill's stair (§7) - in the squad simulation a soldier in a gallery 25
blocks down broke tunnel after tunnel sideways toward its slot on the surface. A
pocket with a drop beside it is a ledge, not a box: that soldier builds its stair down instead: live, after a restart, three
soldiers stood a day in a three-cell pocket the drill never saw, the squad still holding its night
base's record; and three more in a trench between the camp's wall and old cobblestone heaps. And a
soldier stood in a block breaks it first, whatever its orders: one at its head, or one at its feet
alone that lasts two looks a second apart - a step it puts under itself mid-jump is at its feet for
a tick. Live, four soldiers stood a day and a night in dirt at the farm, suffocating as fast as they
healed; and two stood a day waist-deep in gravel fallen into the pocket at the camp mine's bottom,
heads clear, nothing to reach a stand from, every route "no route".

## 15. Securing the camp

*Patrol* (ATP 3-21.8, local security patrols): a squad holding ground it works on doesn't stand -
it walks a round so trouble is met before it reaches the workers. An objective's task `PATROL`
lays a round out: the corners and midpoints of a square 6 blocks out from the camp's ground, just
inside its wall line, each on the ground there. Each soldier starts at its own point of the round,
spread round it by its place in the squad, and walks waypoint to waypoint, turning for the next
within 2.5 blocks of one, reporting `Patrolling`. Contact interrupts it like any order. It never
reports DONE: the platoon leader gives the squad other work when the camp needs it more.

| Practice | Content | Source |
|---|---|---|
| **Secure** | A tactical mission task: prevent a unit, facility or location from being damaged or destroyed by enemy action. | ADP 3-90 |
| **Base camp** | An evolving area that supports operations over time, as against a patrol base held for a night. Security is continuous and improved. | ATP 3-37.10 |
| **Priorities of work** | Security first, then everything else, each with a measurable standard. | ATP 3-21.8 ch. 7 |

*How we use it:* a place the squads come back to - the camp, its patrol bases, its farm - is
secured with light, the Minecraft form of local security. An overworld monster spawns only where
block light is 0. A torch gives 14, falling by one a block, so ground lit everywhere grows nothing,
and the monsters that come are the ones that walk in from the dark beyond.

An objective's task can be `SECURE`. Each squad-leader cycle, `bot.supply.Lighting` plans the
torches the ground within 12 blocks of the objective still needs - of the camp's ground, for an
objective within 12 blocks of the camp, so the task lights exactly what the foothold's standard
measures (§ 17) - every cell the squad can walk to that isn't within 7 blocks (taxicab) of a torch. That's half a torch's reach, so a wall or a step
between them still leaves the cell lit. Torches go first on the lattice where taxicab circles of
that radius tile the ground exactly, then on any cell the lattice left dark. Torches already
standing count, so the plan shrinks as torches go down and a secured place needs nothing more.
The plan is worked out again every cycle, so a torch that's gone - washed away, broken, dug out -
is planned again. And the camp is kept lit whatever the task: by day, a soldier within 24 blocks of
the camp with torches in its pack and no other work - not farming, walling, planting or gathering
(a gather that's found nothing isn't work) - puts one down wherever the camp's ground has gone dark.
Farmland and leaves are left bare: a torch won't stand on either, and nothing spawns on leaves. Light is worked out from where torches stand, not read from the server's
light data.

No torch is planned on a wall's line, one laid out or the camp's still to be, where a torch
would hold a cell the mason needs: a cell beside the line is lit from the nearest cell off it, and
the line's own cells aren't counted dark. Each soldier takes the nearest planned cell no squadmate
has taken - nearest counting a block up or down as two across - walks onto it, given 20 seconds and
8 ticks a block of the way (live, cells down the mine 70 blocks off were given the 20 seconds a cell
beside it gets, and every one failed), and puts a torch down where it stands (`bot.supply.Lamplighter`). The server's block update confirms it. A soldier
out of torches makes eight at a time where it stands (`bot.supply.Torchmaker`, the same run as a
patrol base's), and reports `Securing` meanwhile. One short of the makings gathers them first, where
its squad last saw them nearest the objective: logs, then the cobblestone for a furnace (making
itself a pickaxe for it). One that
still can't make any reports CANTCO with why.
The log says how many torches are still to put down. A plan down to 2 torches or fewer that hasn't
changed in 2 minutes is done, its progress saying how many cells no soldier reached: live, a squad
stood a day in a lit camp for one torch it couldn't put down.

A lit camp still lets in what walks in from the dark beyond the light. An objective's task can be
`FORTIFY`, which makes the camp a deliberate base: a wall two blocks high - one more than a
jump - on a square 8 blocks out from the objective, laid on the ground of each of its columns, with
a doorway a column wide in the middle of its south side: the squads' way in and out, rather than a
step cut through the wall (`bot.supply.Perimeter`). It's laid out once, by whichever squad comes to
it first, and shared, and it's kept by the objective's x and z, not by the ground it was laid on:
that ground moves as the pits are dug and the wall goes up, and laid out again it would lose what's
built. So the
layout is kept on disk too (`app.WallStore`, under `minecraft.state-dir`), and a restarted garrison
builds the wall it laid out before rather than a second one on top of it. The camp's wall is read
from there too, whether or not a squad is ordered to FORTIFY that run - of the layouts kept round
the camp, one for each place FORTIFY was ordered, the one the world shows most built, then most of
stone - and FORTIFY ordered near the camp works that same layout. A wall is the platoon leader's to
order, not a standard of the camp's (§ 17). Each layout is written whole or not at all. Its
cells join the ones every dig skips, so nobody quarries it, and so does the camp's ground inside
it, solid when the wall is laid out: a dig takes the nearest dirt first, and a pit outside the wall
would otherwise eat in under it. Where the ground under a wall cell has gone anyway, the cells
down to what's left are its footing, built first (`Perimeter.open`). Each soldier takes the nearest open cell no
squadmate has taken that has a block to go against - so each column rises from its own ground,
and on a slope the rows stand at many heights - stands just inside it (or just outside, or a
column along either way, where the camp has been built over its own; never one it lately couldn't
get to), within 0.15 of the place's centre as a hut builder does, and puts a block there,
cobblestone first, then dirt, breaking first whatever stands in the cell that a block can't
replace - a torch, a flower (`bot.supply.Mason`); one down to fewer than 4 digs dirt outside the
wall, each mason on its own side of the camp so no one pit is dug out under all of them, and once
digging it digs a load of 32 before it builds again, rather than walking back with every fourth. A cell that fails - its place not walked to, inside an old hut or across water, or its block
refused - it passes over for two minutes, longer each time it fails again, and builds the rest. On top goes a lip, a
ring of blocks one out from the wall's top row, against its outer face: an overhang a spider
climbing the wall can't get round. None outside the doorway, where it would stand at head height
in the way out. A mason places each lip block from the column nearest it just inside the wall,
never from the wall's top; where the ground inside has been dug away, from the column just outside.
A stand counts only if a route reaches it from where the mason stands, as it gets about - on foot,
pillaring on the blocks it carries, cutting steps with a pickaxe: one sealed in a hill is passed
over at once for the next, rather than walked at for 400 ticks by every mason in turn.
A mason with blocks and cells left that it can't build says why: how many have nothing to go
against, and how many nowhere to stand. The log says how many blocks are still to place. Seen live in `wall-the-camp`: two squads close a 128-block wall
together.

Fortifying starts with the sky. Zombies and skeletons burn in daylight only under open sky, so a
tree over the camp is shade for whatever the night left inside the wall.

The ground work is handed down as concrete commands, not "level the camp": the engineer's two
boxes (`command.Groundwork`) - a dig box from the camp's feet level 24 up, and a fill box from 16
below up to the ground, both inside the wall line; once that box is level, dug and filled, the dig goes out a
ring of 4 at a time to the camp's 24 blocks (`app.CampGround`; operator, 2026-11-20: the ground a bit flatter),
dug down only - nothing filled past the wall line - and never the camp's farm's plot, trenches or water, its
chunk farms, or a planted grove cell a cell round, past the wall line their whole columns, inside it a farm
cell's ground and crop only, the heap over it dug with the camp's (field584, plot cells under the camp's hillside
kept whole and out of the farmer's reach) - and the squad's drill (`command.Tasking`)
splits the work left in them into a strip for each soldier. Digging first: while anything in the
dig box is left, each soldier's command is `Order.Dig(box, except)`, every block in its strip that
breaks by hand within 20 seconds (`Clearing.diggable`) - soil, stone, sand, glass, planks, a chest
or a table left there (operator, 2026-11-13: the squad's own are `except`; live, six tables and two
chests left on the keep held eight columns of it, 126 blocks, since what a dig leaves, the ground
under it is left too) - and
the cobblestone put down over the floor - old huts' walls, pillar steps - which shut the camp's
chest in on three sides; that, and the steps the soldiers have built and not yet taken down
(`SoldierRunner.scaffolding`, known by where each went, since a dirt step reads as the ground's
dirt; a gatherer never digs one for its dirt either), only while no wall is going up,
since the masons stand on steps inside it. Then filling: `Order.Fill(box, except)`, every open cell in each
column of its strip from the top down to the first solid block or water. The strips are cut from
where the work is left, not the whole site, so no soldier is handed a strip with nothing in it.
`except` is what neither touches: the squads' huts, built or going up, on the camp's level - its template, a hut taken
back each night (operator, 2026-11-21: fixed huts, kept); one put up on ground still over the level, before it's dug
down, is that night's only, dug with its ground (`CampGround.hutKept`; live, field609, two huts on the hill at the
camp's centre kept the hill under them) - the workshops, the farm, the wall line, the
mine - the 3x3 columns round its head, where the night shift cuts it, and its walkway and
landing - so it's the camp's whatever the squads' tasks. A soldier reports `Working(command, cells left)`.

A dig (`bot.engineer.Clearing.toClear`, `bot.supply.Clearer`, a `Digger` job; it outranks the
mason for the hands) fells a tree from the bottom and takes the ground from the top down. It
stands on the ground, never on the tree or the block, and reaches a block whose nearest face is
within 5 blocks of its eyes: from the ground, six up. Leaves out of reach go by themselves once
their tree's logs do, since cut-off leaves decay. A log with a block over it - no gatherer's
wood (`Digger.Target.underTheSky`) - is dug as a log all the same, its sky
not asked (`Digger.Target.ROOFED_LOG`, `Clearer.targetFor`). One already up in a canopy cuts what it reaches
from where it stands, never the block under its feet, and so works its way down: sent to stands
on the ground, a soldier in a canopy over the camp had no way to them. One on the force's own
steps does the same, the step under its feet too - straight down onto known ground - and so
takes its climb down with it (live, a builder on its steps, sent to a stand beside the step under
it, built another to reach that: twenty steps in two minutes); a hump of ground is still dug from
beside it, not from on it. A block it couldn't dig - no tool for it, out of
reach - it leaves for longer each time (`Setbacks`). FORTIFY isn't done while the dig box holds
anything: its progress reads "N blocks over the camp's ground to dig" before the wall's count, so a
tree too tall to fell from the ground shows as the task stalled.

A wall of dirt isn't finished: an enderman picks a dirt block out of it and opens a hole. So each
of the wall's blocks of dirt or grass is replaced with cobblestone (`Mason.repoint`): a mason
carrying some, with no open wall cell it can build, stands inside the wall by the block, digs it
out by hand for the server's break time, and puts stone in its place, each step confirmed by the
server's answer: the block's update, or its acknowledgement with the cell unchanged - refused, and the job failed then. FORTIFY isn't done while any dirt is left in the wall - but for a block buried, covered over with the camp's ground filled in against it,
which opens no way in if taken and which nobody can reach; its progress says how many blocks. A mason on it with no cobblestone, the wall
otherwise closed, draws some from the stockpile when it was last seen holding stone, or quarries
some where its squad saw stone nearest the camp - as one short of blocks for a wall going up digs
dirt. One soldier is the wall's while a closed wall has dirt in it - the one carrying most stone,
then the nearest - and is off the camp's ground work meanwhile: that work outranks the mason and
the quarry for a soldier's hands, and fills with the stone the wall wants. The rest keep the
ground. A gather's stands are ones the soldier can get to on foot, on the blocks it carries or
cutting steps - from down a pit it was filling, too.

A fill (`Clearing.toFill`, `bot.supply.Filler`) puts cobblestone or dirt in its strip's cells,
the lowest it can reach first, nearest first, so a pit under the wall line becomes footing again;
a block put in high can seal a pocket of air under it, underground and harmless. Never a cell over
its own head - above its feet in its own column or one beside it: it fills round itself at its own
level and stands on what it laid; in the squad simulation a soldier filling a pit from inside
walled itself into a shaft. A cell it can't
reach, or whose stand it doesn't get to within 20 seconds, is skipped for the next. A flooded pit
is filled too, its water the floor: capped from the rim, since nobody stands in water to fill it
from below - live, the camp's mine shaft flooded with soldiers afloat in it. And no dig breaks
ground with water or lava beside or above it (`Clearing.letsInWater`, for every dig): opened, the
water flows into the hole, which is how that shaft was flooded. A dig goes toward what's known
(`Clearing.safeFrom`, operator 2026-11-13): to the side always; the block a soldier stands on only
with solid ground a block under it, so the drop is one block - its own pillar comes down that way;
the block over its head only with nothing over that to fall, sand or gravel. The world's chunk data
is what's known: every block of a loaded chunk, water and lava included, is seen before a cut. The
one block a soldier writes into that model itself is a step it has just placed, as cobblestone, so
it lands on it before the server's update says what went in (`ChunkCache.standIn`) - over an open
cell only, and taken back after two seconds unconfirmed: a placement the server refused is never
confirmed, and live one held in the model for hours as the top of a keep builder's strip, every
strip beside it waiting on a block nobody could dig. The reverse case - a block the server has and
the model doesn't (backlog/world-model-stale.md) - is read from the body: a soldier stuck short of
the same cell three times (`Mover.SNAG_TRIES`; stalled at it, or put back by the
server) has hit something, and the model takes that cell as stone until the server says otherwise -
a dig timed for stone outwaits anything softer - and the soldier breaks it at once, since what
stopped its body three times is in its way; live, marked and left to the planner, it stood on with
"no route". Not when a squadmate stands in the cell - live, two soldiers held each other in a
one-wide passage of the camp's mine for a quarter of an hour - and taken back if the server never
breaks it, or the phantom would wall the soldier in for good - whichever breaker tried it, the doorway's or the step
cutter's (`SoldierRunner.takeBackSnag`) - and the cell isn't marked again for two minutes (`SNAG_TAKEN_BACK_MILLIS`). Live, one soldier down the camp's mine was stuck short of one cell 161 times in a
quarter of an hour. Progress reads "N cells under the
camp's ground to fill". Live, a pit 13 deep under the east wall line left 42 wall cells nothing to
stand on.

Its blocks are the squad's own: no supply is issued for the fill. A soldier with fewer than 4
blocks is sent off base instead, `Order.Gather(SOIL, box, 32)` - a borrow pit 6 wide and 3 deep,
3 out past the wall line on its own side of the camp - and keeps at it until it carries 32, so it
doesn't walk back for every fourth block. A mason back outside the wall line from a dirt run builds
from the outside first, and claims its stand with its cell, so two masons never contest one stand.

A soldier with nothing else to do keeps the camp the same way, whatever the squad's task - but for
leaves more than 5 blocks over the camp's ground, which decay once their trunk is cut (live, six
soldiers stood under a canopy 11 blocks up with no log under it) - by day,
out of contact and within 24 blocks of the camp, and within 6 of its ground's height, not down
the mine under it - or by night inside the wall line of a camp lit
to within 8 dark cells, since nothing spawns on lit ground, if it's armed and at half health or
more and its squad isn't sent to its patrol base: phantoms come down out of the sky on anyone
under it, and live one killed an unarmed soldier at 4 health digging the camp - with no other work handed to it, it is
handed the same drill's commands round the camp (`SoldierRunner.campUpkeep`), so an idle squad flattens the
camp rather than stand in it. Its dig is shared a hand to a strip (`SiteGeometry.shareGround`): with fewer strips
left than hands, each goes to the hand nearest it - the hand already on it first - and the spares are reallocated to
other work, kept off the dig till it's done (operator, 2026-11-20; live, field494, the camp's last block was all
three of Bravo's share, and they stood crowded by it). A dig gone a minute without a new least - its holders unable
to reach what's left - has every hand back on it, as many to a strip as it takes (`SquadState.spareDigTill`). Live, three soldiers stood a day in a lit camp with their task all
but done. A gather that found nothing within reach isn't work for 5 minutes - a squad sent for
torch makings with no tree in reach keeps the camp meanwhile, while one carrying torches or their
makings lights the camp first - and a soldier on a ground-work
command reports `Working`, between one cut and the next too, so a CANTCO it is waiting on isn't
raised anew every cycle.

## 16. Mining down

| Practice | Content | Source |
|---|---|---|
| **Engineer reconnaissance** | Engineers check a route for obstacles and hazards before a unit uses it, and report what stops them rather than guessing past it. | ATP 3-34.81 |
| **Class IV and the supply chain** | Construction materials come from where they are, and the supply chain carries them to where they're needed. | FM 4-0 |

*How we use it:* stone near the surface runs out round a camp, and iron and diamonds lie deep.
An objective's task can be `MINE`: the squad cuts a staircase down to its y, the only task whose
y is a depth rather than the ground's height. The stairs go in the chunk holding the objective's
x and z, or the nearest of the eight round it, where every step can be cut clear of water and lava
and over a floor, as the loaded chunks show them (`Staircase.siteWell`). Beside a pond, the shaft moves off it rather
than stopping at its first step. A head is on the ground: the highest standing cell near the
camp's ground level that isn't on a tree, so an oak grown over the head doesn't lift it onto the
canopy. When none can be sited, the log says why at the objective itself - the first step's
water, lava or open cave.

Nothing is built in a staircase's steps: every squad's stairs and the camp's are kept open
(`WorldView.noBuild`), and no route puts a pillar or a step in them - live, soldiers crossing a
shaft's open top put their steps into its stairs, and those left there blocked the way up, the
miners on them stranded below.
The camp's staircase is kept on disk, as the wall and the farm are (its head and last step,
`app.WallStore` kind `stairs`), and after a restart it's cut on down where it was sited rather
than sited again - as it is for any mine ordered within 24 blocks of the camp, the platoon leader's
point being a guess: live, it moved the order to the camp's centre, and a new staircase started
inside the wall was kept in place of the one cut to the bottom. Sited afresh each time, the ground over a part-cut shaft reads differently -
a block dropped on the head, a soldier standing down the shaft - and each new staircase is
started across the old ones, until no clear one is left near the head.

The staircase (`bot.supply.Staircase`) is cut to a standard (operator, 2026-11-15): a 4x4 well
centred in its chunk - chunk-local x and z 6..9, as `floorMod(x, 16)` reads them, so world 6..9 in
chunk 0 and -10..-7 in chunk -1 - round a 2x2 pillar at 7..8, its walkway the twelve cells round
the pillar, one block down a step, twelve a turn. Its north-east corner, chunk-local (9, 6), comes
round at every y = 12k, and the landing is there: the deepest y = 12k no deeper than asked, so a
mine ordered to y=16 lands at y=12. Each step clears three cells: the feet, the head, and the head
room a body needs to step down onto it. Its floor is left standing. Mines cut before the standard
keep the 3x3 spiral they were cut to - eight cells round a one-block pillar - kept on disk under a
key of their own (`well ` before a well's). The cutter keeps its well whole: an open cell in the
pillar, the wall or the floor beside a step it cuts, under rock - something solid over it within
24 blocks, so a cave's mouth and not the open hillside the top steps cut into - is filled as it passes, and ore in the wall is
mined, its vein followed, and its cell put back in cobblestone once nothing more is in sight - a
hole the server won't take is left after 30 seconds. A soldier walks down it and jumps back up it, with no ladder, and a slip is a fall of
one block. It's cut no deeper than y=-58, clear of bedrock.

One soldier, the first in squad order carrying a pickaxe, cuts it (`bot.supply.Miner`). It stands
on the step above the first not yet cut, breaks that step's cells, walks down onto it, and cuts
the next. By day the rest hold the top, clear of the shaft. By night they follow it down, within 3
blocks: the top is open ground in the dark, and on the stairs no monster spawns within 24 blocks
of a player. With the mine cut to the bottom, a cutter down at the landing for the night works it
again for ore: any it can see from a cut's stand - passed by, or not harvestable with the pickaxe
it had then - is mined before the mine counts as done (`Miner.prospect`); live, no miner mined ore
in twelve runs, the tunnels cut and nobody going back down them. From the top, a mine cut to the
bottom is done, and the squad holds the top: worked from there, the squad's task stayed open and
its soldiers were sent to the bottom by a route that failed. With nothing left to cut or mine, they wait the night out at
the landing. Until one of them has a pickaxe, every one makes one.

Nothing is crafted on the stairs. At the bottom, beside the main tunnel's first cell, the cutter
cuts a **landing**: a recess each side (`Staircase.landing`), the mine base's table and furnace
(§11), never dug out again once they stand - in a recess only: a table or furnace standing in a
step or a tunnel is in the way and is cut like any block (`Staircase.Cut.toCut`; live, the camp's
stairs were laid through its workshop's table, and the miner stood at step 1 of 184), a chest too,
its contents spilt for the picking up (live, field585, a chest left standing in Bravo's stair head shut the mine to
half the platoon; no chest row puts one in a mine's head now, `Staircase.headCells`). The head itself - the stand
the first step is cut from, a well's walk in - shut by a block in it or over it is opened first, by a miner at the top, from the
nearest ground beside it within two (`Miner.headCut`; live, field589, the ground two out stood under the stockpile's
chests). A step on, beside the main tunnel's second cell, it cuts
the **store** (`Staircase.store`): the mine's stash, a chest in its recess. A soldier down the mine
carrying 8 or more raw iron, raw copper and diamonds fits the chest if it isn't standing - as a
workshop's is (§ 12), from a chest carried down or with 4 logs or more, so a pickaxe's handles are
left - and puts them all in, and goes back to the cutting, rather than up the stairs
with every pack; coal stays in its pack for torches. What the stash holds is the mine's, logged as
`[Mine] the stash at ... holds ...`, not the camp's stockpile - filled by night only. By day a
soldier still down the stairs with room in its pack draws the stash's raw copper, then its iron, a
stack at a time, and carries it up: the metal pool puts what it doesn't need into the depot, where an
armourer draws it (operator, 2026-11-15: raw material up the stairs so everyone can use it; live, 42
raw copper lay in the stash while nine soldiers of sixteen had no armour). The stairs and tunnels are lit as they're cut, so the
mine spawns nothing: a torch on a step once a turn, halfway round, one at the landing's stand, one
every 6 blocks along the main tunnel and one 4 blocks into every other pair of branches - within 7
blocks of every tunnel cell (`Staircase.lights`), put down by the squad holding the top - those carrying torches, or the
makings and a furnace's 8 cobblestone, so lighting sends nobody off with nothing to make them
from. A cutter wanting a tool goes to its workshop - the mine base once the landing is cut, the
squad's at the top until then - and the stairs wait while it makes the tool there. The tool is the
ladder's next rung, or a stone pickaxe once it carries the cobblestone, since iron ore drops
nothing to a wooden one. A soldier
whose pickaxe wears out is no longer the cutter, and the next with a pickaxe takes over; the worn-out
one makes a stone pickaxe from the cobblestone it carries, or a wooden one from logs if it has
fewer than three. The stairs and tunnels are claimed (`Staircase.walkway`):
no table or furnace is put down in them, and no other soldier digs them. The cutter's hands are
free between blocks, so a routine ranked above mining - making its kit - gets its turn.

The foothold's stone-and-iron standard (§ 17) reads the camp's kept staircase from the world -
the steps from the top that stand open (`Staircase.stepsCut`) - as well as a cutter at work, so a
mine cut before a restart counts after it.

The camp's mine is the night shift's work (docs/echelons/platoon-leader/operator-rules.md). Once the
stairs reach the iron, their tunnels are the mining. Worked out while ore is wanted - the force short of iron, or a soldier short of
armour - its MINE task isn't done but worked on: run on a stretch, a level deeper (live, field674, it read DONE each
minute as it was extended, and the platoon leader gave it again); done, and the camp's mine moved on to its next site,
only with no ore wanted. The stairs' state is the world's, so a run stopped by a fight or a restart picks up
where they end. A dig waits out the block's own break time: its hardness, and the pickaxe in hand
against the least tier that gets its drop. Both come from the server jar (`bot.world.Hardness`;
DEVELOPMENT.md § 7). Ore it can see on the way - beside its body or the step it cuts, outside the
shaft's 3x3 so no step or pillar is holed - it mines first, when its pickaxe gets the drop and
nothing liquid lies behind it; one the server won't break in 30 seconds is left. The cutter reports
`Mining` with its step. A step over an open cave is floored as a tunnel is (below), and the stairs
go on; live, the stairs met a cave at step 11 and stopped, the CANTCO went unanswered, and the mine
under it was out of everyone's reach. It stops with CANTCO where going on would let in water or
lava, or over a cave it can't floor - nothing carried to floor it with, or wider than 24 blocks.

At the bottom the cutter goes on into the tunnels the ore is mined from: a main tunnel 24 blocks
straight out from the last step, away from the shaft, then strips off it both ways wherever the
world's coordinate along it is a multiple of 3 (`Staircase.BRANCH_EVERY`; the rules of a mine's grid),
each 8 long, so every block between two strips is seen from one of them. All are three high
(`Staircase.TUNNEL_HEIGHT`), at the level's depth, with their floors left standing. A squad's first
two with a pickaxe cut its level, one to each side of the spine (`SoldierRunner.CUTTERS_A_LEVEL`):
the first the stairs, the spine and its side's strips, the second the other side's. Ore is taken as it's seen: touching a
cut, or anywhere in reach (4.5 blocks, two across) with a face open - the rest of a vein behind its
first block, a cave's wall - nearest first, so a vein of coal or copper is mined out, not just
where it meets the tunnel. Ore under a tunnel's floor is
left so as not to hole it. A tunnel over an open cave is floored: cobblestone put in the gap under
its next cell, against the solid block beside it - or, in a wide cave with none, against a block put
beside the gap first, built out from the stone it touches - and the tunnel goes on - 24 blocks a tunnel at the
most (`Miner.BRIDGE_TRIES`), with cobblestone - cobbled deepslate counts, as vanilla's recipes count it - or else dirt; with 4 or fewer carried the tunnel waits
while the others are cut, and their stone floors it - the last 4 kept back to climb or bridge out with
(`Miner.FLOOR_RESERVE`: live, one floored a cave with all four it carried and stood stranded between
its holes all night). Live, every branch met a cave and was given
up, and the squads spent their nights with nothing left to cut. A tunnel that would let in water or lava, or whose cave is
wider than that, is given up alone, and the rest are cut; so are branches off a stretch of main
tunnel that was given up. The camp's mine standard (§ 17) is met once the stairs reach the bottom.
A dig takes the pickaxe for the job, not the best nor the first found (operator, 2026-11-22; `Digger.Target.pickaxeFor`,
`Breacher`): the lowest tier carried that gets the block's drop - the better ones kept for what only they take - but stone
before wood, rock being the work. Ore the best pickaxe carried gets nothing from is left in the rock and noted, never
dug for no drop: seen from a tunnel it's passed by, and in a tunnel's own way the tunnel is given up there (the stairs
go on: they're the only way down). The note - the block and the tier it wants - is kept on disk with the mines
(`app.OreNotes`, `[Ore]`), for a soldier with that pickaxe to come back for.
Its yield is checked (docs/conventions.md, check the outcome): at dawn, the ore blocks the mine's
cutters took through the night against 16 (`SoldierRunner.NIGHT_ORE`) - "[Outcome] the night's
mining: 3 ore block(s) taken, 16 expected - SHORT" - and a short night says each mine's level, length and whether its
cutters were all done. A mine never stops for want of a use (operator, 2026-11-22: iron is the most
valuable thing there is - stockpile all that can be had): worked out, its main tunnel is run on a stretch, and
past its last stretch it's cut a level deeper off the same stairs, 16 blocks down, a fresh main
tunnel there (`Staircase.deeper`; operator, 2026-11-16: go deeper, or pick other sites) - "[Outcome]
the mine at ... is worked out at y=16 - its next level cut at y=0" - down to just above bedrock; past
that it's said dried up, once - by a squad's second pair too, when its own tunnel is run to 192 and no level is left under theirs, and blocked when water or lava beside a step of its stairs stops any cutter on it (live, a fresh well stopped at its 58th step, every level under it) - a step cut and flooded since counting as not cut, so the stairs close at the water, not at a stand under it (`Staircase.flooded`), or when three soldiers are killed within 16 blocks of its stairs in three hours, the deaths kept across restarts - a danger area, bypassed rather than crossed, every squad's levels off it let go with it (`command.DangerAreas`, `app.DangerAreaBook`; live, field446-449, nine of seventeen deaths in an hour fell by one mine's stairs and the caves they crossed) - and a tunnel of it that runs into one at its own level - three deaths within 16 across and 8 up or down - the stairs safe or not - on every level cut from its head - given up alone (`app.MineDanger`, `DangerAreas.LEVEL_HEIGHT`; live, field598, four of Charlie killed in a cave of skeletons 112 blocks down a gallery of the keep's mine); water or lava a cut meets is blocked first with the junk the cutter carries - from the cut's stand, walked to if it's seen from down the tunnel (live, one closed a tunnel at water 70 off and blocked nothing) - and that path closed for good - a tunnel given up, the stairs no deeper (operator, 2026-11-17) - and
a site where no well can go down at or round it, every chunk seen, is done with too (live, a hill over an open cave); a squad the flatten doesn't want, with nothing short, cuts the next site's stairs by day ahead of time (`ChainOfCommand.nextMineSite`; operator, 2026-11-17: dig deeper, but also cut the next mine); its well is kept on disk as dead, never sited again even from the chunk beside a fresh site (live, a mine moved 32 west was sited back in the blocked well next door, and moved on again uncut), and the keep's mine moves on (a squad's Mine task reads DONE only when every one of its cutters on its level is done; and by day any of the squad still down its last mine, within 64 of its head, climbs its stairs to the head before the day's work - live, a squad at a fresh mine's landing at dawn was sent to wedge places in the rock): the night shift and a squad released for iron are sent to a fresh site, the nearest the
keep untried on a 32-block grid round its first mine, up to 192 out every way, its head 8 clear of
the flatten site and its bench (`ChainOfCommand.onMineDriedUp`, "[PL] the keep's mine at ... is dried
up - the night shift's mine moves to ..."; the site and those tried kept on disk, so a restart keeps
it where it went - live, stepping only west put it 160 blocks off past a lake, a blocked well and a hill). The camp's mine
has sites of its own and moves on as the keep's does (`app.CampMineSites`): its first head 4 east and 4 north of the
camp's centre (`ChainOfCommand.MINE_HEAD_DX`, `MINE_HEAD_DZ`), then - each spent, its Mine task DONE with no ore wanted
to run it on for, or dried up - the nearest the camp's centre of the chunk centres on its ground (32 past its wall line,
`CampGround.INFLUENCE`) untried, each chunk wholly past the wall line, its head 8 clear of the flatten site and its
bench, and none a chunk the chunk register holds a template in - wheat, trees, flattened or floored ground, a supply
point - nor is any mine's well sited in one ("[PL] the camp's mine at ... is spent - the night shift's mine moves to
..."). Its old well is kept dead and let go; the night shift's objective, the shafts kept out of the camp's ground
work and floor, and which mines count as the camp's - within 24 of its centre or of the site - follow the site, and
the site and those tried are kept on disk. Without it (field663), every squad was sent down the cut-out camp's mine
each minute all night, DONE within a second each time. A mine off the camp is headed on the ground there, read from the
sky down at the nearest column within 8 of its site that reads - a lake's or lava's column reads
none, never the cave under its bed (live, a site's lake read through to a cave at y=24) - and its
workshop, before the stairs are cut, on that ground, not at the order's depth; with none read, nothing is sited
until one is, never at a soldier's height (live, a squad down the old mine sited the new one's head
in its tunnels at y=-23). A staircase kept on disk - the camp's or another - with its head 16 or
more under the ground over the head itself is let go, every squad's level off it with it, and
sited again: a shaft is open over its head, a buried head has the rock over it. A mine worked out - every tunnel cut, the ore in sight of them taken - while nobody carries an iron
pickaxe and the force hasn't the three iron for one is run on: its main tunnel 24 blocks further,
branches along it, up to 192 (operator, 2026-11-17: a mine is run wider before it's left - each move cost a night of stairs and a walk back; and it moves on its tunnels' length, never on its nights' yield), a stretch at most every half minute a mine (`Staircase.extended`, `[Squad] MINE: worked out, the force short of
iron - its main tunnel run on to 48 blocks`), and kept on disk by the tunnel's end. Live, the mine
read DONE all night with one raw iron in the force.

**The rules of a mine (operator, 2026-11-16; standing - the mine is built to them, and a change
that breaks one is a step back):**
1. **Work in parallel.** Each worker has a share no one else touches, held till it's done; nobody
   waits on another or stands in another's way; a little coordination - who has which share -
   and no more (docs/echelons/tenets.md, work in parallel). A miner whose strips come off the spine
   cuts each as soon as the spine has passed its root, clear of where the spine's cutter works
   (`Miner.clearOfTheMain`, 4 across) - not once the whole spine is through: live (field454-457), seven
   waited all night on one cutter's spine. A cut whose stand has had no route for ten seconds has its
   tunnel given up, as one blocked by water is (`Miner.unreachable`) - only from within 4 of it, where the
   "no route" is the stand's and not the walk's, and never the stairs': live
   (field458-459), six cutters stood a night two blocks from stands walled off from them. The tunnels
   given up are the level's, one set for its crew, kept for that level only: a main tunnel given up, the
   strips whose roots it never reached are no work to wait for, and the level reads done as far as it goes
   (live, field460-461, Dana gave hers up and Fran waited all night on it). A cutter on its mine's
   stairs whose stand is far along them walks there a leg of 12 steps at a time (`StairsWalk.byTheStairs`):
   live, Eli at the head stood a night "no route" to his level 118 blocks down a thousand-step stair. One off its
   stairs and far over its stand - on the surface, the mine under it - goes to the stairs' head first (live,
   field511, Eli up from a restart walked in circles over a branch 42 under him, the stairs 135 blocks off).
   A tunnel waiting for blocks to floor a cave, its cutter idle a minute with none, is given up too
   (`Miner.BLOCKLESS_TICKS`): live (field462-465), Alice's main tunnel waited three nights.
2. **A grid that sees every block, with the least digging.** A level is at a height a multiple of
   4 (y % 4 == 0): a spine out from the shaft's landing, and strips off it both ways at every third
   block of the world's grid along it - x % 3 == 0 for a spine along x, z % 3 == 0 for one along z.
   Every tunnel is three high (y to y + 2), so the two columns between strips are each seen from a
   strip, and the layer between two levels (y + 3) is one's ceiling and the other's floor: every
   block seen once, none dug twice (2026-11-16).
3. **Two soldiers to a level, each to a side.** A level is worked by two: one cuts the strips on
   the spine's one side, the other the other's - never two in one strip. A squad of four takes two
   levels (2026-11-16).
4. **The whole vein, then backfilled.** Ore seen in a wall is followed block to block while it's in
   reach, and the holes it leaves are filled back with the cobblestone or dirt it carries for that -
   the grid's strips themselves left open - so the walls stay whole and nothing spawns in them.
5. **The ore comes first in the pack.** Cobblestone and dirt are carried only to what the backfill
   takes, about a stack; past that they're left, never carried at the cost of a slot for ore,
   ingots or tools.
6. **Torches enough.** Every miner goes down with torches enough for its strips, and lights them as
   they're cut. A cutter short of them makes more from the coal it mines, never charcoal from
   its logs: that wants a furnace, and live (squad simulation), it held the cutter at the mine's head bound
   for the workshop while the step it had started went uncut.
7. **The yield checked.** Each level's ore is checked against what it should give, and one dried
   up is said so (docs/conventions.md, check the outcome).
Built today: a squad to a level - each squad on a mine off the camp works its own level of the
shaft at y % 4 == 0, the base's if nobody else does, else the first free one under every other
squad's, kept on disk by squad; a well's level runs out through the wall its walkway's on at that
height, so levels one over another run east, south and west in turn; a level's crew is its own
squad's cutters, and a level worked out goes to the next free one under the rest. The grid:
strips on the world's x % 3 or z % 3 off each level's spine, three high, its two cutters one to
each side. Ore in reach taken, holes in the well filled, the tunnels lit, the yield checked at
dawn. A mine's cutter keeps only its backfill's bulk with its pack full - a stack of cobblestone
and half of dirt (`Pack.MINER_COBBLESTONE_KEPT`) - the rest thrown before anything else, so a slot
for ore is never taken by it. A cutter under 8 torches makes up to 32 from the coal it mines
(`SoldierRunner.MINER_TORCHES`). A vein's holes, on the stairs or off a tunnel, are filled
back once it's taken, never one of the mine's own cells nor one the force keeps open - every squad's
stairs (`WorldView.noBuild`): live, a step under one squad's level was found solid, and two
soldiers stood above it with no way down to theirs. A squad with three or more carrying a pickaxe takes a second level, the
next free one under every other's, for its second pair (`SoldierRunner.secondLevel`), kept on disk
as the squad's second and moved to the next free one under it when it's worked out - by its own
crew's word, once they've had it 30 seconds: a crew newly given it reports what it last did on
another (live, a second level read worked out the moment it was given, and was given again every
cycle).

Squads on one mine each work their own level (the rules of a mine, above): live, squads sharing
one level's stretches took one another's stale DONE for their own, and it was run on with nothing
cut.

A mine is shared among the cutters on it - every squad's, in order by name (`Staircase.share`):
the first cuts the stairs and the main tunnel, and the branch roots along the main tunnel are cut
into contiguous stretches, one a cutter, both sides, so each works a part of the mine of its own.
The rest wait on the stairs, each a step of its own - three behind its cutter and up, then the
last steps above the landing, and with too few steps cut for the line, the rest beside the head,
four abreast - but never one with no pickaxe, which stays at the head, beside the shaft, making
itself one if it can (operator, 2026-11-17: we can't go into the mines without a pickaxe - be
prepared to mine; live, three with none and two of the farm squad stood the night on the stairs,
the cutters queued behind them, and the night's ore was 0 of 16) - until the main tunnel is cut through - started from
a root its cutter still stood on, two stood on one cell - and the mine is worked out only when
every cutter's share is. Live, four squads' cutters each worked the whole mine and stood on one
another. A cutter above a step of its stairs not yet cut is given no tunnel, kept or new - nothing under the cut is in
its reach: it waits behind the cut while the stairs are cut on, and once they've stopped, on their top steps, a step
each by its place in its level's crew (`StairsWalk.way`). The stop goes up as the stairs cutter's CANTCO; the crew waiting says it once in the
log and raises none of its own, and its wait gives up no tunnel to a "no route". One already under the cut keeps its
branch.

## 17. The lodgment

| Practice | Content | Source |
|---|---|---|
| **Airhead** | After the drop, the assault force seizes objectives and consolidates an initial airhead, develops it out to an airhead line it can hold, then builds up combat power within it. | FM 90-26 (superseded by FM 3-99) |
| **Lodgment** | An area in hostile territory that, seized and held, makes the continuous landing of troops and materiel possible and gives maneuver space for subsequent operations. | JP 3-18 |
| **After-action review** | A review at the end of an action of what was meant to happen, what did, why, and what to do differently. | TC 25-20 |
| **Unit status** | A unit reports its readiness as a C-rating, C-1 (fully ready) to C-4 (not), from the share of its personnel and equipment on hand and fit: at least 90, 80 and 70 per cent for C-1 to C-3. | AR 220-1 |
| **Excavation protective systems** | Each worker in an excavation is protected from cave-ins by sloping (its sides cut back by soil type: vertical in stable rock, 3/4:1 in Type A, 1:1 in Type B, 1 1/2:1 in Type C, under 20 feet deep), benching (its sides cut in steps), shoring or shielding - unless it's entirely in stable rock, or under 5 feet deep with no sign of cave-in to a competent person. | 29 CFR 1926.652(a)(1) and Appendix B, Table B-1 (OSHA) |
| **Means of egress** | A trench 4 feet deep or more has a stairway, ladder, ramp or other safe way out within 25 feet of lateral travel of every worker in it. | 29 CFR 1926.651(c)(2) (OSHA) |
| **Spoil and loads at the edge** | What's dug out, and equipment, is kept back from the edge - at least 2 feet - so it can't fall or roll in. | 29 CFR 1926.651(j)(2) (OSHA) |

*How we use it:* the force's lodgment runs in the phases of a forcible entry (JP 3-18; `command.Phase`),
the platoon leader's to track and set the direction by (operator, 2026-11-18) - squad leaders and soldiers
carry out its orders, they don't decide by it. `command.PhaseTracker` moves the phase on the camp's measured
readiness (`app.PhaseBook`: the camp's standards below, Class I and Class IV in days of supply), kept across
restarts:

| Phase | By night | By day | Up when, held a day | Down when, after a day in it |
|---|---|---|---|---|
| SEIZURE (the airhead) | shelter in place in the camp | secure the camp, arm every soldier; no KEEP, no MINE | the camp lit, every soldier armed | - |
| CONSOLIDATION | shelter in place in the camp | food and wood first, at most one squad on KEEP; no MINE | Class I and Class IV at 3 days of supply or more | the camp no longer secured |
| BUILDUP | the night shift mines | the shortfalls covered, the rest on the mission | 7 days of supply, every soldier armoured | under 1 day of supply |
| BREAKOUT | the night shift mines | the mission leads | - | under 3 days of supply, or armour lost |

A breach - three killed in the camp in three hours (`command.DangerAreas`) - throws it back to the SEIZURE at
once. Days of supply count a day's burn as measured, and never less than 2 rations and 1 log a soldier: a burn
not yet measured isn't none. The gap between the way up and the way down, and the day's dwell, keep it from
flapping; the next phase's standard holds its day if it's met 90% of it (`PhaseTracker.HELD_SHARE`), so a moment
unmet - a sword swapped out to build, a soldier killed and respawned - doesn't start the day over. The phase, when it was entered and since when the next one's standard has held are kept on disk
(`app.PhaseBook`), so a restart doesn't start the day's dwell over. The platoon leader is told the phase, what it
means and what stands between it and the next.

The camp is built up the way an airborne force builds a lodgment after the drop, measured in these standards:
1. Shelter: a patrol base each night (§14).
2. The airhead - safety first, the operator's: the camp's ground lit (§15, SECURE), and every
   soldier armed with a stone sword or better (§11, STONE). A soldier cut off - stood 10 minutes at one spot with no route
   reported there - is named in the standard and not counted on, as a unit reports its strength present, and one seen with its stone
   sword within the minute counts as armed - a builder's hotbar swaps its sword out for blocks a moment at a time (AR 220-1;
   `app.CutOff`; live, field533-537, one miner stuck a day in his mine with a wooden sword held the whole force in the
   seizure). Not walled (operator, 2026-11-20): the
   huts keep the night out and the lights keep spawns out; a wall kept off none of what killed
   soldiers (phantoms, friendly fire, drowning) and littered the camp with its masons' pits. Food that
   grows (§12, FARM) is buildup, unless survival is at stake - more than half the soldiers hungry
   with nothing to eat, or one starving at death's door (food 0, health 6 or less, no rations) -
   when it stands here beside the lights, and the platoon leader does what it takes to eat
   (PlatoonLeaderScenarioIT's `starving-airhead`). Food isn't met while more than half are hungry,
   however much is planted - wheat feeds nobody for days - and the standard names where the
   camp's farm ground is, so the squad is sent there. With no logs
   carried to make torches from and no tree in sight, the lit standard's task is TREE_FARM: the
   wood is grown first.
3. The buildup, in this order: food while the force eats; wood that grows back (§12, TREE_FARM) - every cell
   of the camp's and the keep's groves planted, 16 at the least and 96 at the most (operator, 2026-11-20: grow
   more trees; 48 was met by field593) - or every cell they hold planted, fewer than 16 (live, field652, a tree chunk's 10
   planted, a squad stood at the camp with nothing to plant), right after it (operator, 2026-11-14: a camp goes through a lot of wood); stone and iron from a mine (§16, MINE); and
   last the camp's floor paved (FORTIFY): once the wall is closed and of
   stone, its repointer replaces the soil of the floor inside it with cobblestone, block by block,
   at the camp's measured height - until the base is flattened to one height above sea level
   (backlog/camp-to-sea-level.md).
4. Armour: every soldier armoured (§11).

**The camp's style** (operator, 2026-11-20): one simple design, at ground level, cheap and quick to walk -
weird raised structures and pits all over made the camp hard to get about. Its ground flat at one height (the
flatten, down to sea level), and on it what the force uses, each from its own template and nowhere else: the
chests, the workshop's table and furnace, the farms, the huts, the torches. No rings, lips or pillars. A block is
put down with intent - by a template, or to cross a gap no walk goes round within 40 blocks a block
(`Pathfinder.DETOUR_PER_BLOCK`) - and one put down to get about is taken back by the next soldier without work
(police call, `app.PoliceCall`). A wall is the platoon leader's to order (FORTIFY), not a standard of the camp's.

Every site is measured the same way, in the lodgment's levels - SHELTER, AIRHEAD, BUILDUP,
ESTABLISHED, SEMI-PERMANENT (`command.Site`; backlog/sites.md) - each kind filling in what
a level means there. A site is at the highest level whose standards, and every lower level's, are
met, up to the highest level it's measured for; a level with no standards of its kind is met as it
stands. The camp's are its phases above, phase 4 being ESTABLISHED. The keep's: AIRHEAD, the depot
stocked - its chest standing and 16 logs between its builders and the stockpile; BUILDUP, the ground
flattened and the slab laid. The mine base's: SHELTER, the stairs cut down; AIRHEAD, its landing's
table and furnace. The log says each site's level when it changes (`[Sites] the keep: AIRHEAD;
BUILDUP open: the ground flattened - 1846 blocks to dig`), and the dawn's after-action review lists
them.

The force's supply is counted the Army's way, in days (`command.Supply`; FM 4-0, FM 10-27): each
class's stock - Class I the rations every soldier carries and the stockpile holds, Class IV the
logs - over its day's burn. Upkeep is measured, not guessed: what's used up, not the stock's falls (a
load put in a chest the count misses isn't burnt). The errand ledger (`app.ErrandLedger`) counts what a
working routine's spell ends with fewer of - crafted, built, planted; a deposit, hand-over or draw only
moves it - and rations eaten with hands free; that count, `ErrandLedger.consumed`, is what the burn reads,
and it counts them all. The telemetry has them in parts: each spell's `hands` row says what that spell used up, by
item - food eaten in a RATIONS spell is that row's `used` - and `telemetry.sh errands` sums them by routine; every
meal eaten is an `act` of kind `eat` (`soldier-acts`), hands free or not. A day's upkeep is what was used up in the last three in-game days over the time they
span, at least one; it's kept across restarts (`burn.json` in the state directory). Its levels follow: the safety level two days of upkeep; the reorder point that and what
burns while more is made (a day, first figures, for wheat and for wood); the stockage objective that
and a day of the work committed - for Class IV, the logs the keep's estimate draws a day (below). At the
objective a class is ADVANCE, below the safety level PAUSE, HOLD between; the log says each change
(`[Supply] Class I (rations): 340, 4.2 days at 81 a day; safety 162, reorder 243, objective 243 -
ADVANCE`), and the dawn's after-action review lists them. The platoon sergeant acts on it (§ 4).

The keep's mission estimate (`command.MissionEstimate`; ADP 5-0, FM 4-0's logistics estimate) is
worked out at each foothold check: its work - the blocks left to dig and the ground's open cells to
fill, all 1,089 of its top until the ground is flat - at the rate measured from that work's own falls; its bill of
materials - a stone tool for every 132 blocks dug and a log's handles for every four tools, the
slab's cobblestone kept in chests till it's laid, two logs a chest, and its days' rations at the
force's measured burn a soldier, and with ore set aside (§ 11) and no iron pickaxe in the force,
an iron pickaxe; and its shortfall, the logs the bill draws beyond those above Class IV's reorder
point, and the iron the pickaxe takes beyond what's carried and stockpiled. Feasible with none; otherwise "PREPARE first". The log says when it turns
one way or the other (`[Estimate] the keep: 1846 blocks to dig, 4096 cells to fill - 2.3 days; bill
...; PREPARE first: 6 logs`), the dawn's after-action review lists it, and the logs it draws a day
are Class IV's committed burn.

Every ten seconds the runner measures each phase's standards at the camp - from its ground, the
typical height of the ground round it found once, so a heap of old huts at its centre is neither
where the wall is laid nor where the light is measured - from the world rather
than from reports: dark cells left, wall blocks left, farm cells growing wheat and soldiers hungry
with nothing to eat, saplings and trees planted, steps cut down the mine, swords and armour
carried (`command.Foothold`). The platoon leader reads them in `<foothold>`, which ends by naming the
earliest phase not met and its open standards, one squad on each, by day. The log says each time a
standard moves (`[Foothold]`). Like the squad leader's terrain lookup, this is the arithmetic done for the
model, so its judgement goes into who does what, not into working out where the camp stands.

Safety goes with the ground, not the squad. Each squad's readiness (`command.Readiness`) is the
lodgment's phase where it stands: at the camp - its middle soldier within 24 blocks - the phases the
camp has met (SHELTER, AIRHEAD, BUILDUP, ESTABLISHED); away from it, SHELTER if it is sealed in a
patrol base and otherwise EXPOSED, the first night of an air drop, whatever the camp has. Beside it
is a C-rating, the worst of the shares of the squad armed, armoured, fed (at food 18, where health
comes back) and above half health. Both are worked out from where the soldiers stand and what they
carry, and the log says each time either changes and the change holds three SITREPs running
(`[Readiness]`) - soldiers ranging in and out of the camp would flip it back and forth. The platoon leader isn't shown them:
with the foothold in view it already keeps an exposed squad near shelter (PlatoonLeaderScenarioIT's
`exposed-far-out`).

Each dawn the log carries an after-action review (TC 25-20) of the day and night before (`[AAR]`,
`app.AfterActionReview`): the camp's standards, met and open, each scored over the day - met if it
held at 90% or more of the day's foothold checks (`AfterActionReview.STEADY`), with the share it held
and, if open now, how far along; the deaths, by the server's cause, with who; who raised an idle
alarm by day (§ 3); and where the food went (`[Food]`, `app.FoodLedger`; operator, 2026-11-19: see why the
soldiers need to eat so much) - each soldier's loaves eaten, taken with their saturation, against the hunger the
server's rules burn for what it did: 6 exhaustion a health point healed, 0.05 a jump (0.2 sprinting), 0.1 a metre
sprinted, 0.1 a blow struck or taken, 4 to a point of hunger; walking burns nothing. What's left unexplained is a
cause not counted. Each soldier's line ends with the cells it jumped from most, each with its order and report as it
took off ("(-53,74,46) Clear/Working x51") - one jumped from over and over is a soldier jumping in place, not crossing
ground, and the order says at what - then the health it lost by what it was doing as it was hurt ("hurt most
MoveTo/InContact 12, a fall MoveTo/Moving 4"): a fight's blows told from a fall's landing, as healing is what costs. Scored at the dawn's one look, the lit ground and the wall, going in and out of
met 36 times a run, decided the day by when the look fell.

The same dawn scores the day on the garrison's scoreboard (`app.Scoreboard`, `scoreboard.jsonl` in
the state directory, one JSON line a day kept across restarts): the earliest phase not met over the day, the
standards met of all, the open ones earliest phase first, the deaths, the shares of soldier-time
standing about (`Idle`, `InPosition`) and unable (`CANTCO`), the soldiers hungry at dawn, and how
hard the camp is to get about (`bot.nav.RouteEffort`): the walk on foot from its centre to the
workshop, the farm and the mine head, against a straight walk over level ground - its share of
the straight line, and the blocks climbed and dropped on the way, measured each foothold check
and logged as they change (`[Routes]`); and the work churned - taskings ended unfinished within 30
seconds of being given (`TaskRegister.CHURN_MILLIS`), work taken back before it could get anywhere.
The log's `[Scoreboard]` line sets the day beside the day
before and names the earliest open standard - the next thing to work on.

The main base is built beside the foothold, which stays the base until it's done
(backlog/cells.md): first its keep (`command.Keep`), the task `KEEP` - x and z from -16 to 16,
taken down to y=63 (operator, 2026-11-15), its floor walked at feet 64. Flattening is a primitive
of its own, not the keep's (operator, 2026-11-15): the task digs whatever ground is set to flatten
(`command.Flatten`, a rectangle and a level) - with a camp, the camp's own: one small flat base (operator,
2026-11-21: in the airhead a single small base, flat, food and wood made reliably before it expands; at sea level in
later phases; no multi-level ground), a square 16 out from the camp at sea level, a ring of 8 further each time it's
flat, to the area of influence 40 out (`ChainOfCommand.onFoothold`; live, field638, the flatten worked a square 110
blocks off, the old keep's, and the camp's hill to y=74 stood) - or any the operator names with `!flatten` - with its depot off the site's west edge, or its north
(`Flatten.Side`: the farm-and-grove ground's west edge is the camp's farm), sited again when the
site moves away from the one standing. A chest standing on the ground to flatten - the old depot's, the
site moved onto it - is salvaged before it's dug: the site is looked over for chests every 30 s from the
world, one of the keep's hands draws by day the depot kind each holds most of, its pack's loads going to
the depot as any builder's, and till a chest is seen empty it stands on a 3x3 pillar of the ground under
it, in reach (`SoldierRunner.condemned`, `salvageFor`); its salvager is a keep hand on the ground, never one
the recovery drill has nor one more than 2 under the floor, nor for ten minutes one whose pack had no room for a draw; a chest under a solid block - no chest opens under one -
has the block broken first, by any soldier at it with a load or a draw; one its salvager can't get to is passed over
ten minutes for the next nearest - the flatten digs to it in time; a chest seen empty is kept so on disk across a
restart (`SoldierRunner.SALVAGED`). So is every chest of an old camp - one the garrison was configured with
before (`SiteGeometry.oldCamps`, kept on disk) - within 12 across of it, in every phase and by any squad's
soldier, not only the flatten's hands: the camp moved, its stores follow it into the camp's chest
(backlog/camp-to-sea-level.md). And a camp's stockpile its soldiers can't get at is sited anew, not handed to
others to reach (operator, 2026-11-20): two soldiers out of ways of their own to reach the camp's chest within ten
minutes, or one for three - none of the force getting at it meanwhile: a chest someone opened isn't out of
reach (field509) - and its workshop is sited again where they stand, the old chest given up and emptied
into it as an old camp's is (`app.StockpileWatch`, kept on disk; `[Stockpile]` in the log); a new site is judged
only after fifteen minutes. Dug, a chest spills what it holds. A site whose
top is soil (`Flatten.soil`, ground for groves and the farm) has its top layer in the dig too: its soil kept,
its rock dug, and once the dig's done the gaps filled with dirt alone (`Order.Fill.Material.SOIL`), a builder
short of dirt sent for a load of it from the ground east of the site past its bench, which the keep's site
there has to have dug anyway (`Tasking.soil`). Once the site is flat - nothing left to dig, and its ground
reading level - the camp's ground a ring further, while it's short of its area of influence; then the nearest box of the squads' farm and grove areas whose
ground reads more than a block off the site's level, at that level, soil (`Flatten.next`,
`ChainOfCommand.onFlattened`; operator, 2026-11-18: trend to sea level, even in the airhead - flat is
efficient to walk and to grow): the lodgment works its way to one level, a site at a time, in every phase
that flattens. Its crew is sized to its level:
at each new level the foreman says the builders its blocks want, one to 24 blocks
(`SoldierRunner.BLOCKS_A_BUILDER`) of the widest of it and the three levels under it
(`SoldierRunner.CREW_LOOK_AHEAD`), never fewer than one squad's (`SoldierRunner.MIN_KEEP_BUILDERS`; operator,
2026-11-17: one squad on it by day, two or three collecting resources if necessary - live, a level's last blocks
at the bench's edge were crewed by nobody for hours and the next level waited), and while the force is short of
anything never more than one squad, however wide the level (live, a level wanting 40 builders kept every squad
on it with food and wood both short) - live, a hilltop's last blocks let all but two go, and the next
level, 1,038 blocks, was dealt to those two - and only as many squads as that takes are sent to the ground, in
the order of battle, the farm squad never; the rest are released to what the force is short of
(operator, 2026-11-16; `PlatoonSergeant.shortfalls`): the camp's farm while a squad is Class I RED
or the surface chests hold under the bread reserve, the nearest trees seen while the keep's
builders ask for logs or the chests hold under the logs' reserve, the keep's mine while they hold
under 24 raw iron - every surface chest's last look summed, not one chest's. With more than one in
alarm the released squads are dealt across them in turn, food first, so an odd one out or a lone
squad farms (operator, 2026-11-17: more people means more throughput, not less latency - the wheat
and the trees grow at their own pace, and more hands in parallel bring in more at a time) ("[PL -> Bravo] released from
the flatten ...: to the force's IRON shortfall"). The squads on the ground the platoon leader sends to farm for their own
Class I RED are dealt the same way while wood is short too - the second of them to the trees seen, or with none to the
keep, whose wood party cuts ("[PL -> Bravo] by day, food and wood both short ...": live, every squad farmed and nobody
cut at 0 logs); stalled on that work - trees already cut,
"nothing left to gather" - it's given the platoon leader's objective instead. Short of nothing, to the platoon leader's own
objective for them, or the camp's work where that's the ground too. They're called back as the
levels widen (`ChainOfCommand.onFlattenCrew`, "[PL] the ground's level wants N builder(s)"). The heights are the
plan's, not the ground's: everything from y=64 up into the sky over it is dug out, and the
ground left as it is - not built up for now (operator, 2026-11-15; `Keep.FILL`). Built up, the
ground's top at y=63, and any hollow open under it within 8 blocks, is filled in cobblestone only
(`Order.Fill`'s `stoneOnly`, a filler of its own), never dirt, which endermen take. A strip each
(`Tasking.keep`), each squad on it its own share of the site - west to east in the roster's order
- and each of its soldiers a fixed strip of that, its own range of x and z (operator, 2026-11-13):
the sky over it cleared to the top of the world, top down, as ground is dug only from an open top.
**We follow the excavation standard** (operator, 2026-11-15): OSHA's 29 CFR 1926 Subpart P
(1926.650-652), the rules US construction digs to - protected sides, a way out within reach of
every worker, spoil kept back from the edge - read for a world of one-block steps and builders
who fight. Where a rule of a clearing below meets the standard, it says which part.

**The rules of a clearing (operator; standing - don't trade them away for a fix elsewhere):**
1. **The highest block first.** A region is cleared from its highest block down, a level at a
   time, every builder on the same level, nobody lower till the level's gone (2026-11-13/14).
2. **Fair slices each level.** Each level is shared out fresh among the builders on hand in
   rectangles that don't overlap, near-equal in work - a scheduler's slices, not regions kept from
   level to level, which go uneven: last level's full region is empty this one (2026-11-14/15).
3. **Scaffolding to reach.** A builder builds up to a high block - steps, a pillar - to take it.
   Scaffolding is part of the job; it's ground in the dig, and comes down top first with the
   levels (2026-11-13, 2026-11-15). It goes up in the dig area, where it's easy to clean up, of the
   cheapest block carried - dirt before cobblestone (`Footing.placeStep`; 2026-11-12, 2026-11-22). Its squadmates' formation slots
   stay at the site's height while the point man is up one (`command.Formations`: within 16 of the
   objective, its height, not his - the slots rose with him, and each built route steps into the air).
4. **Never leave a high block.** The level doesn't move on past a block over it - not for one
   that's out of reach, not for one nobody can get to yet: a block left high is where zombies hide
   under. A block hard to reach is the problem to solve, not to skip (2026-11-15). One the force
   hasn't the tool for, or doesn't know, is left and said up for help, as any job's want of a tool or a
   supply is (2026-11-22): ore whose drop wants a better pickaxe than the squad's best is set aside,
   the task's progress naming it - "the emerald ore at ... wants an iron pickaxe for its drop, the
   squad's best stone - left for one who has it" (`Clearer.oreWanting`), so a stall reported up says
   why and someone with the pickaxe can be sent; a soldier's own clearer says the same of ore its own
   tools can't take. A block of no known break time - a state past the client's tables - is no
   diggable block, so no clear's cell: it's alerted once by name, an `unknown block` alert whose cause is its name or
   state (`Clearing.unknownIn`, `SiteClears`; `telemetry.sh unknown-blocks`), for the
   tables to be put right from the store, said up the same way, and a farm mission's flatten isn't
   measured done while one stands. The cases are the eval `FlattenTopsSimulationTest`: a spike out of
   reach, a log under an overhang, ore past the squad's pickaxes, an unknown block, fence gates, a water source and a
   block put down on ground already cut. Water in the dig is no block to dig, and the clear breaks nothing beside it
   lest it flood the dig (`Clearing.letsInWater`): it's scanned with the site (`Clearing.waterIn`, logged `[Keep] water
   in the dig`), holds the level it stands at, and is filled with dirt by one hand - the builder whose rectangle holds
   it (`Tasking.water`), the rest digging on - then dug as ground; a farm mission's flatten isn't measured done while
   any stands. A fence gate, shut or open, is dug as a gate (`Digger.Target.GATE`): open, it reads
   passable, and needs nothing under it - live (2026-11-22), the old farm's gates hung in the air over the flatten
   at chunk (1, 3); a section with one in it is no open section to skip (`ChunkCache.openSection`). The site is
   looked at again every second (`SiteClears`), so a block put down since sets the level again.
5. **One haul road.** A site has one way in and out that everyone takes - from its depot down to
   its working floor, steps no more than a block, carved into the hillside or the ground round
   the dig rather than built, so the pathfinder prefers it to any stairs of its own; cut again as
   the floor goes down, and taken out last (2026-11-15). As an excavation's ramp is (29 CFR
   1926.651(c)(2): a stairway, ladder or ramp within 25 feet of every worker in a trench 4 feet
   deep or more). Built for the keep (`bot.engineer.AccessRoute`): planned every half minute from
   the depot's stand to a standing cell on the keep's floor - the cheapest walk of one-block steps,
   a block dug costing three steps and one put down twenty, never through water, lava or the
   depot's table, furnace and chests, out of the keep's dig till its last cell; while any of it is
   uncut, the keep's hand nearest its start cuts it - the same hand till it's cut, or the crew would change and the level be shared out again each time another came nearer - and has no rectangle meanwhile (`[Keep] the
   haul road: 9 steps from the depot at ... to ..., 16 block(s) to cut`).
6. **Benched edges.** The ground just round the dig may be lowered as it goes - benched, as an
   excavation's sides are cut back in steps or sloped (29 CFR 1926.652) - so its edge is never a
   cliff over the work (2026-11-15). Built (`Flatten.bench`): a ring twelve wide round the site, its
   row d out dug down to d over the floor - Table B-1's 1:1 slope for Type B soil, a walkable
   staircase - its ground the level's like the site's, highest first, and in the squads' shares;
   past the ring the ground stands. A fence or wall is dug like any block: the cell over it reads
   solid to a body, not to the dig's open top (`WorldView.solidHere`, in the scan and in the cut's choice
   alike; live, a fence on the hilltop and the ground under it stood while the site round it was flattened, and in
   the squad simulation a fence post set the level and was handed from builder to builder, never cut). Twelve (operator, 2026-11-17: slope the hills round the edge so
   soldiers can climb up), the depots sixteen off the west edge past it and the borrow pits past it
   too, so neither stands on nor holes the slope. Live, at three, soldiers put steps up the wall the
   big site was cut against, each one a level of its own, and builders on the hill had no walk down.

**A farm mission's chunk** (operator, 2026-11-21; `command.FarmMission`, docs/echelons/platoon-leader/decisions.md) is
brought to the base's layers one step at a time, each started when the one before is measured done. A tree farm's
(2026-11-22) has four: flattened a block under its level, a cobblestone slab there, its level paved in cobblestone, then the tree
chunk's template (§ 12), which puts dirt under each tree - cobblestone at the level wherever it can be (operator,
2026-11-23). A wheat farm's:
- **Flattened a block below the farm's level** as any site is, its ground the chunk, but its edge the slope of
  `command.FlattenPlan` in place of the bench: each column of the chunk and of a ring twelve out cut to the level,
  the ring's row d out to d over it - the bench's 1:1 - on each side sloped (`command.Slopes`), a side beside a
  chunk the force has made a template of left unsloped, nothing past its edge touched and a step of more than a block to
  it said, and no column of a template's ground - its box, its fence line on the chunk's own edge included - dug.
  Done when nothing stands over the level in the chunk or its slopes (`FlattenPlan.cut`); a hollow under the level
  is the floor's to cover inside, and the ground's own outside.
  While it's flattened and floored the chunk is no farm, whatever was farmed there before: the camp's farm gives up
  any chunk farm and plot it holds in it (`CampFarm.giveUp`), and its farmland - elsewhere a farm's, never a clear's -
  is dug as soil (`WorldView.farmlandGivenUp`); its own template is taken in again once the floor's done. Live
  (field668-682), a superseded mission's y=67 template stood in the camp's farm, was sown, and the operator's
  sea-level flatten cut round its wheat.
- **Floored in cobblestone** at that level, every cell, natural stone included, but a template's (`Objective.Task.Floor`,
  `Mason.pave`): each paver its strip of the layer (`FarmMissions.share`), the nearest cell first, stood for from the cell beside it a block
  up; a cell solid and not cobblestone dug out with the tool carried for it - the best pickaxe for rock, the fastest
  shovel for soil, in hand before the dig and timed for it - and its cobblestone put back in the one job, so
  no hole stands open below sea level; an open one built; a paver out of cobblestone draws a load from the stockpile
  while it holds some. Done when every cell is cobblestone.
- **A soldier in the recovery drill is dealt no work** (`SquadState.hands`; § 7): its way out is its work till it's
  out, and a strip dealt to it is cells nobody works and a step that never finishes. A floor's strips
  (`FarmMissions.share`) and a template's ground and sky are dealt among the rest of its squad (`SquadState.crew`), whose
  strips cover the whole ground; out of the drill it is dealt in again. One left out of a floor is no paver: it draws
  no cobblestone for it and keeps none back. With the drill holding every soldier of the squad a floor and a template's
  ground are dealt to all of it, so the ground is never nobody's; the keep's and a flatten's hands, the same soldiers
  left out, are then none, and it has no orders. Which strip is a hand's, by its place in that crew, is `Tasking.strip`.
- **The template** at the farm's level on the floor: its dirt laid on the cobblestone, its water holes' floor the
  cobblestone under them, its crop a block over (§ 12, the camp's farm). While any of its ground is missing, laying it is
  the whole squad's (operator, 2026-11-22; `app.TemplateGround`): each soldier the recovery drill hasn't a strip of the missing cells in dirt
  (`Tasking.soil`), the holes left open, the task "lay the farm's ground" on the squad's register; one short of dirt draws
  a load from the nearest chest holding some, and with none in any chest is sent for a load from the ground east of the
  chunk over its level. Laid, the chunk is its one tender's again. Live (field692), a floored chunk wanted 247 cells of
  dirt, its tender laid the 11 it carried and stood.

Level by level, in lock step, planned by the keep's foreman (`command.LevelPlan`, operator
2026-11-14): one soldier the squad leader appoints - the first builder of the first squad on the
keep, again whenever that one is off it. The site's level is the highest ground left anywhere on
it - read live from the world over the site's scan, a column cut since followed down a few blocks
to what's left of it (`SoldierRunner.LIVE_TOP_DROP`), past any of the force's own steps, not dropped, so a tower being cut doesn't
drop the level and raise it again at each block - and nobody digs lower till it's gone, so the site comes down as one flat floor: nobody climbs
over a neighbour's ground. A builder's own step or pillar (`SoldierRunner.scaffolding`, kept on disk
across restarts - lost, every step left standing read as ground, and the dirt tower's leftovers set
the level back up to y=91 after every restart), and a
tree's logs and leaves, are no ground and don't set the level - counted as the highest, it held every builder at its level for
one block while eight stood by - but every level shares out any step standing at or over it with
its ground - a step isn't dropped from the record the moment it reads open, for 20 seconds, since
one the server hasn't confirmed reads open a moment and would land as ground - so it's dug with the
level under it, and once the ground is gone what's left of them
is the level: none is left high. A column whose chunk nobody has loaded counts at its last known
top (`WorldView.isLoaded`), not as gone: live, the big site's east edge was a chunk loaded and let
go as builders moved, and the level went 86, 87, 86 a minute. At the start of each level the foreman
shares what's left of it out among the builders on hand, every squad's: a rectangle of x and z
each, none overlapping, near-equal in the time they take to dig - each block's break time with the
crew's stone tools, on the ground, and a few ticks a block for the stand and pickup
(`bot.world.BreakTime`: a block's hardness, tool and the tier its drop wants, then the tool's
speed, its Efficiency, Haste and Fatigue, a fifth underwater and a fifth off the ground, in
vanilla's order; operator, 2026-11-17) - not in blocks, a strip of stone being several of dirt -
each to the builder nearest it. With less work than
four blocks a builder, fewer are sent - a spire one block across is the nearest builder's - and the
rest wait where they stand. Then it holds the plan (operator, 2026-11-15): each builder is given
one or more touching rectangles and keeps them till they're cleared - its completion, logged as
"[Keep] Bob done with ...", read off the world as it is, not the site's scan of up to a second
before: live, on hilltop levels a builder stood that second after every rectangle - or till they're due: a minute to get there, six seconds a block, and five a block of climb from where
the builder stood up to the level (live, a hilltop's last cells 13 over the builders timed out on the
climb and were handed on, the next builder climbing from the bottom again)
(`SoldierRunner.dueMillis`); due and not done, they're given to the nearest builder who's done
("[Keep] Bob's ... timed out - given to Carol"), as a builder's are when it goes off the crew. A
builder with nothing to cut - given nothing yet on the level (come onto it once it was dealt, a
squad called back to a wide one, or not there when it was), or done with its own (operator,
2026-11-16: do a better job assigning) - takes half of the most that's left of one builder's,
once that's 16 blocks or more (`SoldierRunner.SPLIT_AT`): "[Keep] Carol is done with its own:
Bob's split, ..." Held work is split no other way. Ground left that nobody on
the crew holds - its holders all gone off it, at nightfall say - has the level dealt again, fresh,
once there are builders to deal it to: live, at dawn a level's 269 blocks were nobody's for half
an hour. Nothing is dealt again while
it's held: live, the level was shared out again every half minute and each time a builder
finished, and builders walked lane to lane and never finished one. Supplies come between levels:
a builder low on rations with food in the stockpile, or with no pickaxe, sits the new level out
to get them and is dealt in at the next. On hand means on the keep, fed,
not fighting and not off keeping the farm: live, a level's last three blocks went to a builder who
then walked 80 blocks to the farm, and seven stood by for her. Nothing is kept from level to level, or overnight. The foreman says each plan on
the net, point to point (`/msg`): only a line new to its builder, the latest overtaking one still
queued, and one every two and a half seconds at most - vanilla counts 20 for each line and takes
one off a tick, kicking past 200, so a line a second sustained is its decay exactly and the
foreman was kicked for spamming every minute and a half. The radio - FRAGOs, CANTCOs and the
platoon leader's traffic, keyed out over the radio operator's connection - goes through the same
pacing on that connection, a squad's next FRAGO overtaking one still queued and a repeat not sent;
keyed out unpaced beside the net, four squads' FRAGOs had the radio operator kicked. The log reads "[Keep] level y=77: 41 block(s) left, 6 of 8 builder(s) on it"
and "[Keep] Alice -> Bob: KEEP DIG 77 3 -4 9 2". Ground within 12 blocks of a builder's fight, and
for half a minute after it, is nobody's: not dealt out, but counted for the level, so the level
never drops under the highest ground (the clearing rules: never a high block skipped) - with
only the fight's ground at the top, the rest wait on it. Live, counting it out dropped the level
from 100 to 97 and back three times in two minutes, the crew dealt lower ground each time. A builder with ground work isn't sent to
support a squadmate's fight (§8), and digs on with a hostile in sight that isn't on it. Tried
first: a fixed strip each, a step under its neighbours' edges - builders walled each other in with
the steps they built to climb the terraces; then fixed strips in lock step - with the high ground
in two strips of eight, six builders stood by. Left free for other work while they waited, builders walked
60 blocks to the camp's upkeep and were there when their floor moved. The log reads "the
keep: N blocks to dig, its top y=T, the keep's y=K". A builder stands only in its own strip's columns, a neighbour working the
next. Within its strip it digs one level at a time, the highest first - no lower block is on offer
while the top level has one left - and sweeps the level in rows from its north edge, each row the
other way from the last (`Clearing.next`, `Clearing.sweep`: a boustrophedon, so each block is
beside the last, not the nearest next; operator, 2026-11-13: no random walks). With nothing on the
ground in reach, it cuts the top layer from the air
(`Clearing.fromTheAir`): a stand beside the highest block - in its strip or the ring a cell out
from it, since the rectangles keep the blocks apart, not the builders (live, a tower's last block
was a rectangle one cell wide with every stand beside it outside, and went from builder to builder
as each timed out); the force's own steps are never the block - its eyes level with it, that its route
builds a dirt pillar up to (`Pathfinder` offers pillar steps in open air under a goal overhead).
The pillar is the force's own steps: no top layer of its own while ground is left (`Clearing.next`) -
a step over the level is cut only from on it, its builder's way down, and the rest once the ground
is gone (live, a builder's step a block over a hilltop was taken for the level, cut from beside it,
and another put up, two stands in turn for two minutes). A
builder carrying fewer than 4 blocks to climb on - with a rectangle or waiting for one - draws a load of the dig's cobblestone from the nearest chest holding it while the surface chests hold 32 or more between them (live, every pit round the keep was dug out in turn, and builders stood a minute at a time finding no dirt), else fetches a load of 32 dirt from a borrow pit off
its squad's side of the keep first - on the ground's surface there, found from above, and its dirt
looked for within 16 of the pit's point nearest the fetcher, the pit running the side's whole length
(`SoldierRunner.nearestIn`) - and when
its fetchers find nothing left, the squad's next pit is off another side, round the keep in turn
(never west, the depot's side, where a pit takes the ground from under the workshop): live, one with a single block stood all day 15 under its
strip's top, the hilltop it dug being stone. And one stranded up a pillar of its own - called off
it, say, to feed itself - digs it down from on top (`Recovery`, `Stairway.pillarUnder`), its
episode held until it's at the pillar's foot. So does one stranded on a tree's canopy over a drop of no more than 6 -
3 health at the most: its leaves dug, it falls through (`Stairway.canopyUnder`; live, field551, three of Bravo
stood on an oak eight over the camp's ground, and were laid a stair up). So does one stranded on a ledge on the surface and sent lower -
too hurt for its drop, with no blocks for a stair: at the nearest edge of its ground, the ground below seen down
the open side, the column is dug down to that ground's level and it walks off (`Stairway.edgeShaft`; live,
field497-498, four soldiers stood ten minutes on a ledge 5 over the farm). Not one sent along its own level: a gap
in its way is bridged with stone it quarries (app.PoliceCall), not dug down into. The block under a soldier's feet is cut
first, from where it stands (`Clearing.nextInTunnel`). The register follows the keep's dig and fill by
their own names (`dig the keep`, `fill the keep`), each builder measured by its squad's share, not
its own strip: the dirt steps it climbs on are in its strip too. Food first: a builder hungry with
nothing to eat (`Subsistence.mustFeed`) gets no keep work, and feeds itself first; one short of
rations but fed works on and eats what it carries - live, two builders held off for carrying 8 and
9 rations at food 20 dug the camp's ground while their strips stood. Its builders'
workshop and chest are the keep's own, one for every squad on it, off the slab's west edge
(`Keep.DEPOT`), where nothing digs under them; a builder carries what it digs until its pack is
nearly full before taking it there. Until that chest stands, a builder's stockpile is the camp's -
the force's stores are common (`SoldierRunner.stockpileOf`) - and one short of the logs to fit it
draws them there: live, with only an unfitted chest of their own, the builders drew nothing all
day, not the logs for the chest nor for a pickaxe. A soldier of the squad off the keep's work - feeding itself at
the camp's farm - bakes and stocks at the camp's workshop, not the keep's. Its cobblestone is the mine's: miners carry their loads to the stockpile, and a
soldier on the keep short of it draws a load from there while the chest was last seen holding
some; with none there it's free for other work, and the log says the keep waits on cobblestone.

It ends with the commands' scorecard (`app.CommandScorecard`). Each soldier is sampled once a
second, and each kind of command is scored by how its soldiers spent their time: each task the
platoon leader gave (FORTIFY, MINE ...), and each kind of order a soldier carried (`MoveTo`, `Place`).
The score is soldier-minutes, the share of them under each report, the most frequent CANTCO
reasons, and the deaths - with their rate a soldier-hour. Places and numbers are taken out of a reason, so the same
failure counts as one. A command that doesn't work shows as a large share of CANTCO, or of `InPosition` while
there's work left. The same score by area too - the camp's ground (32 blocks out past its wall line), below ground
(8 under sea level), beyond (`CampGround.area`): what each costs in deaths a soldier-hour beside the time spent there,
the price of holding it (operator, 2026-11-21: win the war, not every battle; backlog/sites.md, losses priced in).

## 18. Task organisation

| Practice | Content | Source |
|---|---|---|
| **Task organisation** | The commander organises the unit for its mission - who goes where, under whom, to do what - as the first thing an order says. | FM 6-0 (OPORD paragraph 1, Annex A) |
| **Detachment** | A part of a unit separated from its main body for a task of its own. | FM 1-02.1 |
| **Assembly area** | Where a force gathers to prepare for further action. | FM 1-02.1 |

*How we use it:* each soldier has a standing plan (`command.Plan`), set by its squad leader and
kept until changed: one **role** at a site, and the **directives** it does first, in order. Plans
are kept on disk (`app.PlanBook`, `plans.json` in the state directory), so a restart finds every
soldier where its squad leader put it; a soldier with none is a rifleman.

- **Roles** (`command.Role`): a `RIFLEMAN` goes with the squad - the formation and the platoon leader's
  task. Each other role is a task at its site, whatever the platoon leader's: `MINER` (§ 16, the site's y
  its depth - one on or over the ground, down to the iron at y=16), `FARMER` (§ 4), `MASON` (§ 15's ground work and wall), `FORESTER`, `WOODCUTTER` and
  `QUARRYMAN` (§ 12), `SENTRY` (§ 15's patrol). Everyone in a squad with one role works one site: a
  new site for one moves them all.
- **Directives** (`command.Directive`), each done by what the soldier or the world shows, never by
  time, so one given again once it's done is done at once:
  - `GoTo(at)`: go there. A rifleman holds - a post, an assembly area - until replaced or
    cancelled. One with a role goes on to its role's work once there, at any height over or under
    the point: a miner sent to its mine at its depth gets there on the ground above.
  - `Fetch(resource, amount, near)`: wood, stone or soil gathered round a point, done once the
    soldier carries the amount.
  - `Level(x, z box, y)`: everything from y to 12 above dug off, every open cell from 4 below to
    y - 1 filled, done once the world shows both. One carrying no blocks digs dirt within 16 first.

Each soldier's plan names its **unit** (`Plan.unit`): a rifleman with nothing directed is in its
squad's main body; one in another role in its squad's detachment for that role ("Alpha/miner"); one
with a directive in a detachment of one until it's done ("Alpha/Bob"). Every unit is led as a squad
is (`app.SoldierRunner`): the same drills (docs/echelons/squad-leader/drills.md), the same
routines, to its own objective - the main body's the platoon leader's, a detachment's its role's task at its
site or its directive's point - under the squad leader's risk, rearm and intent, in file at a tight
interval. Contact, link-up, recovery and cross-levelling run within a unit; camp upkeep for every
unit but a soldier on a directive. An escorting squad is all escort, whatever its plans.

What a soldier does for itself sits under every plan, unordered: it eats, fights back and goes
back to its work after, finds its own route, gets out of water and pits
(docs/echelons/soldier/routines.md). The plan is the work.

Each directive is a **work order** the squad follows (`command.WorkOrders`): what's left of it
is measured from the world each cycle - blocks still to go, items still to carry, cells still to
dig or fill. One whose measure hasn't fallen in 2 minutes, or that has run past its allowance (a
minute, and 2 s a block, 20 s an item, 4 s a cell it started with), is timed out: taken off the
soldier's plan, logged `TIMED OUT` with why, and shown to the squad leader for 5 minutes, during
which the same order to the same soldier is refused (`REFUSED`). Contact pauses both clocks; a
rifleman holding the point it was sent to is never timed out. The squad leader's view shows each
soldier's work order under way - for how long, how much left - or the one lately timed out.

The squad leader sets plans in its reply: `roleChanges` to change a soldier's role and site, `detached` to
replace what it does first (GO_TO, FETCH, LEVEL, CANCEL) - both usually empty, since what's set
stays set. Each order's changes are made once. It sees each soldier's plan at the end of his line.

## Sources

- FM 90-26, *Airborne Operations* (superseded by FM 3-99) - [airhead development, GlobalSecurity](https://www.globalsecurity.org/military/library/policy/army/fm/90-26/Ch8.htm)
- JP 3-18, *Joint Forcible Entry Operations* - [lodgment, FAS](https://irp.fas.org/doddir/dod/jp3_18.pdf)
- ATP 3-21.8 (2024), Ch. 3 §2 - [fire team formations](https://infantrydrills.com/manuals/fm-atp-3-21-8-infantry-rifle-platoon-squad-2024/movement-and-maneuver/tactical-movement-approach-march/movement-formations/fire-team-movement-formations/), [squad formations](https://infantrydrills.com/manuals/fm-atp-3-21-8-infantry-rifle-platoon-squad-2024/movement-and-maneuver/tactical-movement-approach-march/movement-formations/squad-movement-formations/)
- FM 3-21.9 Ch. 3 (formation intervals reduced to keep visual contact) - [GlobalSecurity](https://www.globalsecurity.org/military/library/policy/army/fm/3-21-9/chap3.htm)
- ADP 6-0 (2012, archived) - [UNT web archive](https://webarchive.library.unt.edu/web/20130213211329/http:/armypubs.army.mil/doctrine/DR_pubs/dr_a/pdf/adp6_0_new.pdf)
- FM 6-99.2 report and message formats (2007, archived) - [UNT web archive](https://webarchive.library.unt.edu/web/20130213212857/http:/armypubs.army.mil/doctrine/DR_pubs/dr_a/pdf/fm6_99x2.pdf)
- FM 34-35 App. C, SALUTE spot report - [irp.fas.org](https://irp.fas.org/doddir/army/fm34-35/Appc.htm)
- Prowords: [Procedure word (Wikipedia)](https://en.wikipedia.org/wiki/Procedure_word), [USMC MCT-COMM-1003/4 Radio Communications](https://www.trngcmd.marines.mil/Portals/207/Docs/FMTBE/Student%20Materials/MCECST/MCT-COMM-1003_4%20Radio%20Communications.doc), [SERA.14045 (UNABLE)](https://regulatorylibrary.caa.co.uk/923-2012/Content/Regs/03440_SERA14045_Transmitting_technique.htm)
- LACE: [Kentucky National Guard photo caption](https://ky.ng.mil/News/Photos/igphoto/2003751897/), [RallyPoint discussion](https://rallypoint.com/answers/what-s-the-difference-between-each-of-these-reports-salute-lace-salt-spot-report-sit-rep) (secondary sources)
- Link-up procedure: FM 3-21.9 ch. 7 - [GlobalSecurity](https://www.globalsecurity.org/military/library/policy/army/fm/3-21-9/chap7.htm)
- ATP 5-19, *Risk Management* - [Army Publishing Directorate](https://armypubs.army.mil/)
- FM 4-0, *Sustainment Operations* (classes of supply) - [Army Publishing Directorate](https://armypubs.army.mil/)
- ATP 3-21.8, patrol base and priorities of work - [study notes based on the manual](https://tac-9yd.pages.dev/patrol-base-ops) (secondary); FM 3-21.8 (2007) - [marines.mil](https://www.marines.mil/Portals/1/Publications/FM%203-21.8%20%20The%20Infantry%20Rifle%20Platoon%20and%20Squad_6.pdf)
- ATP 3-37.34, *Survivability Operations* (restricted distribution) - [Army engineer bulletin on overhead cover](https://home.army.mil/wood/contact/publications/engr_mag/Rethinking-Survivability) (secondary)
- FM 4-93.51 ch. 9 (cross-leveling ammunition within the company) - [GlobalSecurity](https://www.globalsecurity.org/military/library/policy/army/fm/4-93-51/ch9.htm)
- ATP 3-39.35, *Protective Services* - [Army Publishing Directorate](https://armypubs.army.mil/)
- ATP 1-02.1 multi-service brevity codes (CANTCO) - [ALSSA](https://www.alssa.mil/MTTPs/Brevity/)
- 29 CFR 1926 Subpart P, *Excavations* (OSHA; 1926.650 scope, 1926.651 general requirements including means of egress, 1926.652 protective systems and Appendix B sloping and benching) - [eCFR](https://www.ecfr.gov/current/title-29/subtitle-B/chapter-XVII/part-1926/subpart-P); [1926.651](https://www.osha.gov/laws-regs/regulations/standardnumber/1926/1926.651), [1926.652](https://www.osha.gov/laws-regs/regulations/standardnumber/1926/1926.652), [Appendix B](https://www.osha.gov/laws-regs/regulations/standardnumber/1926/1926SubpartPAppB) (osha.gov)
