---
status: in-progress
priority: P1
depends-on: []
stream: claude/awesome-allen-e00daa
---

# One simulator: one world model under both tiers' tests

## Why
The operator (2026-12-01): fold the two server models into one. `bot`'s fakes (`SyntheticWorld`, `Terrain`,
`Scenario`, `Battle`, `FakeChestServer`, `FakeCraftingServer`) and `app`'s `SimServer` each write the server's rules
their own way, and disagree where they overlap:

| Rule | `bot`'s fakes | `SimServer` |
|---|---|---|
| A zombie's step | 0.2 a tick (`Battle`) | 0.08 a tick, hit with no height check |
| A chest's window | fixed id 7, state id bumped, resent on a stale one | id counted up, state id ignored, always 0 |
| Shift-click out of a chest | hotbar end first | merged into slots 9-44 |
| A stack's cap | 64, the remainder in one uncapped slot | the item's own (1 for a tool) |
| A soil dig | 25 ticks, fixed | the bot's own `Hardness.ticks`, under 70% refused |
| A player's hit | `WeaponStats` | hand 1, wooden sword 4, stone sword 5, written in |
| A furnace | 300/200 ticks | 300/200 ticks, written again |

A test that passes against one says nothing about the other, and neither is checked against the real server.

## Done when
1. One world model - blocks, entities and their behaviour, windows, inventories, the clock - in a module both `bot`'s
   and `app`'s tests reach (a test-jar or a `sim` module), its facts read from backlog/simulator-fidelity.md's tables,
   not written in.
2. `SimServer` is that model's `PlaySession` adapter; a soldier-tier test drives the same model through the same
   adapter or through `WorldView`, on `SimClock`.
3. `Battle`, `FakeChestServer`, `FakeCraftingServer` and `SyntheticWorld`'s ground rules are gone, their tests moved.
4. A loaded initial condition - ground, entities, the soldiers' kit and orders, the register's rows - is one value a
   test builds and the model starts from (`SimWorlds` and `SimSquad` taking it), so a scenario is its initial
   condition and its outcome.

## In the field
none: test code only; nothing the garrison runs changes.

## Proven
1. not proven: the tables are read by `FactsTest` alone; no simulation reads them until commit 4.

## Notes
- The seam stays `PlaySession`, records in and out, no encoding and no Netty: it is where the shell's state machines
  meet the world, and backlog/confirmed-acts.md is tested there. What can be decided without it is a pure test, not a
  simulation.
- Order: the facts tables first (simulator-fidelity item 7), then windows and inventories (two models of one rule,
  the cheapest to merge), then hostiles (`Battle`'s personas into the model, `SimServer`'s zombie retired), then
  ground.
- Test code only, but it touches what every simulation stands on: `designer` first (CLAUDE.md, "Delegating").
- `SimServer.java` is at the 1000-line cap: the model is new classes beside it, not lines added to it.

## Design (designer, 2026-12-01)
**Module.** A `sim` Maven module, main code, depending on jackson's CSV reader and, from `SimSession` on, `protocol`
(the `PlaySession` records); `bot` and `app` take it at test scope. Not bot's test-jar: a model beside the bot could call `Hardness.ticks`,
the circularity simulator-fidelity item 7 names; a module of its own can't reach `bot`, `app` or `command`, and
`ArchitectureTest` says so (`theModelReadsNothingOfTheForce`; `sim` in `MODULES` for the file caps).

**Types, all in `sim`.**
- `Facts`: an immutable value, `Facts.read("777")` from `sim/src/main/resources/.../sim/facts/777/*.csv`, passed into
  the `World`, never reached statically. Every row has a `source`: `REPORT` (the server's generated reports),
  `DECOMPILED`, `MEASURED`, `LIVE_ESTIMATE`, `BOT_ESTIMATE` (circular, to be replaced) or `ESTIMATE` (written in by
  hand); a row of several numbers takes its weakest's. Tables:
  `items.csv` (id, name, maxStack, maxDamage, attackDamage, attackSpeed), `dig.csv` (block, tool, ticks),
  `hostiles.csv` (kind, speed, health, follow, reach, damage, cooldown, standoff), `furnace.csv` (what, ticks),
  `constants.csv` (name, value). Crop growth at 200 ticks is a speed-up, not a fact: it is the initial condition's.
- `World`: mutable, one a test, owned by whoever built it. The tick count; `Ground` plus the blocks changed since;
  containers by cell (chest, furnace, table); mobs by entity id; `PlayerState` by name (position, health, 46 slots,
  cursor, worn, open window, container counter, state id, digs begun); crops; an event log; a `Random` seeded from the
  initial condition. No clock: `World.tick()` is one server tick.
- `SimSession implements PlaySession`, one a player: records in change the `World`; answers go to an outbox flushed
  next tick, each kind of act's delay settable, "never" included (backlog/confirmed-acts.md).
- `Initial`: ground, dayTicks, seed, blocks, containers and contents, mob spawns, players' starts (name, position,
  slots), answer latencies. `app` adds `SimStart(Initial, orders, the register's rows)`; `SimWorlds` returns an
  `Initial`, `SimSquad` takes a `SimStart`.
- `SimTime`: `SimClock`'s engine moved down unchanged; `app`'s `SimClock extends SimTime implements Clockwork`. Each
  harness keeps its order (the server first in `app`, the soldier first in `Battle`'s matrices).
- `bot.scenario.ModelView`: `WorldView` over the model, the one place block states become solid or hazard, by the
  bot's own classification.
- `SimServer` slims to `app`'s adapter: the connector, scheduling `world::tick` on `SimClock`, the readers scenarios
  use. Its line count never rises at any commit.

**Pure decisions, each a table of evals.**
1. `Stacks.move(slots, range, reverse, stack, facts) -> (slots', left)`: merge onto like stacks, then empty slots.
2. `Windows`: `nextId(c) = c % 100 + 1`, `bump(s) = (s + 1) & 32767`, a stale click applied, then the window resent.
3. `Digs.finish(ticksPerBreak, ticksHeld)` -> broken or delayed, at progress x (held + 1) >= 0.7.
4. `Hits.damage(item, ticksSinceSwing)` = base x (0.2 + 0.8 x charge^2).
5. `Mobs.step(mob, players, ground, facts) -> (mob', hit?)`: chase or hold off, a one-block step with headroom, a hit
   on overlapping boxes, reach inflated horizontally only.
6. `Furnaces.tick`, `Crops.tick`.

**The disagreement table, resolved.**

| Rule | The model takes | Source | Answers that change |
|---|---|---|---|
| A zombie's step | 0.2 a tick; a hit on overlapping boxes (`Battle`'s) | `LIVE_ESTIMATE`, till a range run | the `FarmDuties`, `Keep` and `Squad` simulations: zombies 2.5x faster |
| A chest's window | an id a player, wrapping at 100; state id bumped each change; a stale click applied, the window resent | `DECOMPILED` | a test asserting window 7; resends in the squad sim |
| Shift-click | `ChestMenu.quickMoveStack`: out of a chest from the hotbar end back, into one forwards, merging first both ways | `DECOMPILED` | listed by commit 4 |
| A stack's cap | the item's `max_stack_size` (an empty bucket 16, not `SimServer`'s 1) | `REPORT` | `CrafterTest`, `FitterTest` if they make more than one tool |
| A soil dig | `dig.csv`: vanilla's formula over each block's hardness (dirt by hand 15, not 25); the bot held to it, never under 0.7x, never over 1.25x | `DECOMPILED`, till measured | `SoldierScenarioTest`'s budgets |
| A player's hit | the report's attack modifiers, with charge scaling; `WeaponStats` held to `items.csv` | `REPORT` | the squad sim's fights |
| A furnace | 200 to cook, 300 a plank's burn, one row | `DECOMPILED` | none |

To check against the 26.3 jar before commit 10: by the designer's reading of `ServerPlayerGameMode`, a dig finished
under 0.7 is not refused but delayed - the block breaks once progress reaches 1.0. If so, confirmed-acts.md's "too
early" row is a late break, not a block that comes back.

**Commits.** Each with the reviewer, the suite and the simulations; 4, 8 and 10 change answers and list each flip.
1. This commit: the `sim` module and `Facts`, the five tables under `facts/777/` (items from the server's reports; digs by
   vanilla's formula, not the bot's `Hardness`, so the circularity never enters; hostiles as `Battle`'s, `ESTIMATE`),
   `FactsTest`; `bot` and `app` take it at test scope; `ArchitectureTest.theModelReadsNothingOfTheForce`. Nothing
   reads the tables yet.
2. `SimTime` extracted from `SimClock` (no change of behaviour).
3. `Stacks` and `PlayerState`'s slots: `SimServer`'s `store`, `give`, `maxStack` delegate, keeping today's order and
   caps (no change of behaviour).
4. Flip: the report's caps and vanilla's shift-click.
5. `Windows` in `SimServer`: state ids and resends.
6. `FakeChestServer` retired: `DepositorTest`, `SupplyRunTest` drive `SimSession` on a `World` with a chest at a cell.
7. `FakeCraftingServer` retired: a `recipes.csv` seeded from `Recipe` (`BOT_ESTIMATE`), then from the jar's recipes.
8. Hostiles: `Mobs` and `ModelView`; the matrices run on the model; `SimServer`'s zombie retired.
9. `Hits`.
10. `Digs`, after the delayed-destroy check: `SimItems.dugTooFast` and `SOIL_DIG_TICKS` retired; `DigFactsTest` in
    `bot` holds `Hardness.ticks` to `dig.csv` both ways, a `BOT_ESTIMATE` row counted unverified.
11. Ground: `SyntheticWorld`'s rules become an `Initial`; `Scenario` returns one.
12. `SimStart`: `SimWorlds` and `SimSquad` take it; the sites that build `SimServer` move in batches.

**The operator's decisions**, each with the designer's recommendation:
1. `PlaySession`'s model implementation lives in `sim`, so `bot`'s tests reach it (chests included), and `SimServer`
   is `app`'s connector and clock around it; the alternative leaves `bot` only `WorldView`, which can't test a chest.
   Recommended: in `sim`.
2. Measured facts the bot also reads at run time (`weapon-stats-777.txt`, the registries): (a) left in `bot`, the model
   taking the report's values, a test holding the two to each other; or (b) a resources-only module both read.
   Recommended: (a); (b) only when a second table needs it.
3. The zombie's speed until a range run: `Battle`'s 0.2, the designer's decompiled ~0.115, or `SimServer`'s 0.08.
   Recommended: 0.2, the cautious one and the fewest tests changed.
4. The model made vanilla where both models are wrong (shift-click, state id, delayed destroy), answers flipped in
   commits 4 and 10. Recommended: yes, each flip listed in its commit.
5. Settled in commit 1: `dig.csv` is seeded from vanilla's formula (`DECOMPILED`), not the bot's estimates, so no row
   is the bot's own answer; a range run turns rows `MEASURED`.
