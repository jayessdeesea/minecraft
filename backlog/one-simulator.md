---
status: proposed
priority: P1
depends-on: []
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

## Notes
- The seam stays `PlaySession`, records in and out, no encoding and no Netty: it is where the shell's state machines
  meet the world, and backlog/confirmed-acts.md is tested there. What can be decided without it is a pure test, not a
  simulation.
- Order: the facts tables first (simulator-fidelity item 7), then windows and inventories (two models of one rule,
  the cheapest to merge), then hostiles (`Battle`'s personas into the model, `SimServer`'s zombie retired), then
  ground.
- Test code only, but it touches what every simulation stands on: `designer` first (CLAUDE.md, "Delegating").
- `SimServer.java` is at the 1000-line cap: the model is new classes beside it, not lines added to it.
