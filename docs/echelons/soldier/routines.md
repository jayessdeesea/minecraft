# Soldier: its routines, and the task that starts each

A routine is an expect script (`bot.script.Script`): it acts, then waits for the server's
answer, never for time (docs/architecture.md, behaviour modelling). One routine has the soldier's hands at a
time, by the priority below (`bot.Hands`). A routine under way keeps them until it's done, fails or
its guard stops it. Nothing preempts. A mason whose hands are taken a moment - a hostile near, a
meal - holds its job's place for up to 10 seconds and goes on from it, rather than starting the
cell again (`bot.supply.Mason`). Fighting isn't a routine: contact takes over the soldier's
movement whatever routine holds its hands.

The runner (`app.SoldierRunner`) starts each routine from the squad's `Objective.Task` and the
squad's state, recomputed every squad cycle.

| Priority | Routine | What it does | Started by |
|---|---|---|---|
| 1 | `SUPPLY_RUN` (`SupplyRun`) | Takes weapon and armour from the supply chest and puts them on. | Objective at the supply point. |
| 2 | `DOORWAY` (`Breacher`) | Breaks two wall blocks out of a hut. | The squad leaving its patrol base. |
| 3 | `TORCHMAKER` (`Torchmaker`) | Makes torches: logs to charcoal, sticks, torches. | A base to light and no torch in the squad. |
| 4 | `RATIONS` (`Rations`) | Eats. | Hungry, with food carried. |
| 5 | `SEALER` (`Builder`) | Puts blocks in the water round it, sources first, to stop the flow and climb out. | Stuck in water. |
| 6 | `HUNTER` (`Hunter`) | Kills an animal for meat. | Hungry by day with nothing to eat ([§ 4](../../military-doctrine.md#4-reports-upward)). |
| 7 | `HERDER` (`Herder`, `app.ScoutMissions`) | Leads animals in on their food: walks its sector's legs, goes up to the kind's animals with the food in hand, walks them to where they're wanted at the pace they keep. The hands are its own while the food is to be in hand. | Its squad on the operator's scout mission (`SCOUT`), the kind's food carried - drawn from a chest first by its `DEPOSITOR` when it has none. |
| 8 | `ARMOURER` (`Armourer`, `Crafter`) | Makes the next rung of the equipment ladder; its walk to a table, furnace or the workshop holds the hands too, given up after 60 s with it no nearer. | Out of contact: the weapon or pickaxe it has none of on its own, armour and a shield on the platoon leader's armour check ([decisions](../platoon-leader/decisions.md#armour-the-pre-combat-check)), the ladder with the squad leader's `rearm` ([§ 11](../../military-doctrine.md#11-pre-combat-checks)). |
| 9 | `BUILDER` (`Builder`) | Walls and roofs a patrol base round the squad. | `PATROL_BASE`, all the squad inside the outline ([§ 14](../../military-doctrine.md#14-patrol-base)). |
| 10 | `FIXTURES` (`Fixtures`, `Builder`) | Puts up a template's fixtures - fence posts, gates, torches, a table, furnaces, chests - each in the cell its layout names, a kind at a time; what it's short of its armourer makes. | Its squad's objective a supply point's template (`STORES`). |
| 11 | `PLACING` (`Builder`) | Fills a structure the engineer laid out, cell by cell, standing where each needs. | `Order.Place` ([orders](orders.md)). |
| 12 | `DEPOSITOR` (`Depositor`) | Takes a full load to the stockpile chest. | A full load of logs or cobblestone. |
| 13 | `HANDOVER` (`Handover`) | Throws logs, food or a spare weapon to a squadmate. | Cross-levelling ([§ 13](../../military-doctrine.md#13-cross-leveling)). |
| 14 | `MINER` (`Miner`) | Cuts the spiral staircase a step at a time, mining ore beside it. A cutter above a step of its stairs not yet cut is sent to no tunnel: it waits on the stairs behind the cut, or once the stairs have stopped on their top steps, a step each by its place in its level's crew (`StairsWalk.way`). | `MINE`: the squad's first soldier with a pickaxe ([§ 16](../../military-doctrine.md#16-mining-down)). |
| 15 | `CLEARER` (`Clearer`, `Digger`) | Digs every block of its box: trees from the foot up, ground from the top down. | `Order.Dig` ([orders](orders.md), [§ 15](../../military-doctrine.md#15-securing-the-camp)). |
| 16 | `FILLER` (`Filler`, `Builder`) | Fills the open cells of its box, lowest first. | `Order.Fill`. Out of blocks, an `Order.Gather` of SOIL instead. |
| 17 | `MASON` (`Mason`) | Builds the wall round a camp. | `FORTIFY` ([§ 15](../../military-doctrine.md#15-securing-the-camp)). Out of blocks, it digs dirt first (`GATHERER`). |
| 18 | `LAMPLIGHTER` (`Lamplighter`) | Puts torches on the dark ground. | `SECURE`. |
| 19 | `FARMER` (`Farmer`) | Tills, plants and harvests the farm. | `FARM`; on `FORAGE`, its plot of the ripe wheat round the camp (`Forage`). |
| 20 | `FORESTER` (`Forester`) | Plants saplings. | `TREE_FARM`. |
| 21 | `GATHERER` (`Gatherer`, `Digger`) | Chops logs, quarries stone, digs dirt. | `WOOD`/`STONE` (Gather), an `Order.Gather`, or a routine short of material ([§ 12](../../military-doctrine.md#12-gathering-materials)). |
| 22 | `SCAVENGER` (`Scavenger`) | Picks up dropped items nearby. | Nothing threatening. |

Each routine has unit tests against a fake server that answers as the real one does
(`FakeCraftingServer`, `FakeChestServer`, and the per-routine tests in `bot.supply`).
