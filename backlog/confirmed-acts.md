---
status: ready
priority: P1
doctrine: docs/architecture.md (functional core, imperative shell)
---

# Every act confirmed by the world, its expected time a flag and never the finish

## Why
The operator (2026-12-01): an act is a state machine - open the chest, wait for it to be open, then use it - for every
act, and a test checks the outcome, not the clock. An expected time says something is wrong and is dug into later; it
never says an act is done. `bot.script.Script` (act, `Expect`, a deadline that fails the step) is that shape, and most
routines are written in it. These are not:

| Act | Where | Done today by | Confirm by |
|---|---|---|---|
| A route's block placed (pillar, bridge, step) | `ChunkCache.standIn`, `Mover`, `Footing.place`/`placeClearing` | the send: the cache shows the block before the server does, a timer (`STAND_IN_MILLIS`) rolls it back | the block update |
| Harvest, sow, torch broken in passing | `Farmer` ~492-524, `Builder` ~228, `SoldierRunner` ~6995 | the send; `harvested`/`sown` count sends | the block update; counters count confirmed changes |
| Hotbar swap, merge, throw | `Pack.SETTLE_TICKS`, `ScoutMissions.swapWait` | 20 or 40 ticks, nothing read | the slot update |
| Pickup after a kill | `Hunter` ~129 | a fixed 40-tick pause | the inventory count, or the drop gone |
| Facing a receiver | `Handover` ~209 | `Expect(() -> true)` | none needed: an act with no answer is not a step |
| Equip at stand-to | `SoldierRunner` ~6779, `Armourer` ~448 | re-derived every 40 ticks | the equipment update |
| A dig's break, a placement's refusal | `Digger`, `Breacher`, `Mason`, `Builder` | the block update or a deadline | the server's Acknowledge Block Change with the act's sequence: "processed, and the block isn't there" fails at once |

**A dig is the one wait the protocol imposes.** The server never says a block is ready to break: the client holds the
dig for the break time, sends the finish, and the block update confirms it. So the break time is the step's
precondition, not its confirmation; a finish the server refuses (the block comes back) is a measured "too early",
and a block update later than expected is an overrun - both rows for backlog/simulator-fidelity.md's tables.

## Done when
1. No counter in `bot` or `app` counts a send: each counts the change the world confirmed.
2. `ChunkCache` holds only what the server sent; a route step waits for its block's update, and `standIn` is gone.
3. No step completes on a timer alone: every `Expect` reads the world, the inventory or a window.
4. A step confirmed later than its expected time by a stated factor is an `[Overrun]` line and an `act` row with its
   expected and actual ticks - the same tag as the landing queue's, one rule, not a second.
5. A squad simulation in which `SimServer` answers late (a placement, a slot, a window) passes, slower, with the
   overruns said; and one in which it never answers fails the step at its deadline, not silently.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| Overruns by act | `[Overrun]` lines, `telemetry.sh` acts | each kind of act under 5% of its count | a day | any kind over 20% with no cause found |

## Notes
- Folds in what was backlog/block-change-ack.md (the acknowledgement, row 7). Check the packet order on the wire
  before relying on it: if the acknowledgement can arrive before the Block Update carrying the new block, "processed,
  and the block isn't there" would fail placements that landed.
- An act with no server answer by design (facing, a swing's cooldown, a bow's draw) is not a step to confirm; the
  cooldown and draw are game rules, timed, and the hit is confirmed by the target's health or hurt animation.
- Each row is its own commit, the routine's sim first.
