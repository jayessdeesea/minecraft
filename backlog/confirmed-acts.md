---
status: in-progress
priority: P1
doctrine: "docs/architecture.md (functional core, imperative shell)"
stream: claude/wizardly-leavitt-a8ab26
---

# Every act confirmed by the world, its expected time a flag and never the finish

## Why
The operator (2026-12-01): an act is a state machine - open the chest, wait for it to be open, then use it - for every
act, and a test checks the outcome, not the clock. An expected time says something is wrong and is dug into later; it
never says an act is done. `bot.script.Script` (act, `Expect`, a deadline that fails the step) is that shape, and most
routines are written in it. These are not:

| Act | Where | Done today by | Confirm by |
|---|---|---|---|
| A route's block placed (pillar, bridge, step) | `ChunkCache.standIn`, `RouteSteps.tick`, `Mover`, `Footing.place`/`placeClearing` | the send: the cache shows the block before the server does, a timer (`STAND_IN_MILLIS`) rolls it back | the block update |
| Harvest, sow, torch broken in passing | `InPassing`, `Builder` ~228, `RouteSteps.tick` | the send; `harvested`/`sown` count sends | the block update; counters count confirmed changes |
| Equip at stand-to | `SoldierRunner` ~6779, `Armourer` ~448 | re-derived every 40 ticks | the equipment update |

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

## Design (designer, 2026-12-01, at ab7fd49b)

### The wire order
Checked in the pinned 26.3 server's bytecode. A placement (`handleUseItemOn`) records the sequence, attempts, and sends
Block Updates for the clicked cell and the placed cell at once; the Acknowledge Block Change (0x04, VarInt sequence)
goes out only in the connection's tick. A dig's change is broadcast from the level tick, which runs before the
connection tick; a refused dig sends its update directly. So for both, the block's update is on the wire before the ack
covering its sequence, and both arrive on the client's one I/O thread in order: **acknowledged, and the cell does not
hold what was wanted, is refused at once** - it fails no act that landed. That order is one connection's: every
connection writes the one shared world model, the last writer winning, so a squadmate's connection a tick behind can
write an older state for the cell after this one's update and ack. The answer reads the cell as its own connection was
sent it (`PlaySession.watch`/`seen`, kept by `protocol.WatchedCells`), and the shared model only when it was sent none.
An ack with no update at all (out of range, build limit) is a real refusal. Every click in the inventory's window we
send carries stateId -1, which the server's never is, so the server answers it with a full Set Container Content; a
click for a container it doesn't hold open, or with a slot it rejects, gets no answer.

### State: each pending act hangs off the work that sent it
| Value / state | Home | Owner |
|---|---|---|
| `Overrun(act, expectedTicks, ticks)`, `FACTOR = 1.25`, `of(...)`, `line(owner)` | `command.Overrun`, pure | constant |
| Highest sequence acked: `PlaySession.acknowledged()`; block acts return their `int` sequence | `NettyPlaySession` (volatile, written by I/O; the tick reads the ack before the cache) | the connection; a reconnect starts at 0 |
| `BlockAct(act, cell, seq, sentTick, wanted)`, `SlotAct(act, answerAt, sentTick)` | `bot.script` | the work that sent it |
| Window-0 clicks sent: `PlaySession.clicksSent()`, gated by `inventoryClickable()`; their Contents answers counted, the last 512 kept: `Inventory.replaced()`, `answer(n)`, `realign(n)` | `NettyPlaySession`; `Inventory` | the connection; its inventory |
| `Timed(routine, step, act, expectedTicks, ticks, Outcome{CONFIRMED,REFUSED,UNANSWERED})`, `Timings.Kept` | `bot.script`, the shape of `Acts.Kept` | one per routine per soldier |
| `Answer { BLOCK(3,40), SLOT(3,40), WINDOW(3,40), PICKUP(25,100) }`: expected and deadline ticks | `bot.script.Answer` | constant |

Pending acts: `Mover.inFlight` (route block), `InPassing.pending: Map<BlockPos, BlockAct>` per Farmer (replaces
`sownAt`), `Builder.clearing`, `Pack.clicks` (a `SlotWait`, replaces `settle`), the scout's `swap` (a `SlotWait`, replaces
`swapWait`), `SoldierState.StandTo` (off the runner's fields), `Armourer.equipping`, `Hunter.pickup` (built, G4). Nothing survives a reconnect: an act's sequence is never acked on a
new session, so it fails loud at its deadline. The hunter's pickup is the exception: it goes, untimed, with its
connection's `Hunter`, as an interrupted act does.

### Decisions (pure) and their rows
`Overrun.of(act, expected, ticks)`: present iff `expected > 0 && ticks > FACTOR * expected` (strict, as
`VerifyEstimate.over`). Rows: 4/4 none; 4/5 none; 4/6 overrun; 3/4 overrun; 0/500 none; 40/50 none; 40/51 overrun;
-1 throws.

`BlockAnswer.of(act, ackedUpTo, stateNow)`:

| acked >= seq | wanted(stateNow) | answer |
|---|---|---|
| no | yes | Confirmed (the update came first) |
| no | no | Waiting |
| yes | yes | Confirmed |
| yes | no | Refused("processed, and the cell holds <state>") |

Two in flight: each decided by its own sequence. `wanted`: route step solid; sow wheat above; harvest not ripe wheat;
dig target gone; torch clear not a torch.

`SlotAnswer.of(answerAt, counted, snapshot, holds)`, `answerAt` the clicks sent once the act's last click went and
`snapshot` the inventory as its own answer left it: `counted < answerAt` - Waiting; its snapshot holding - Confirmed, not
holding - Refused("the server's inventory came back without it"), whatever the inventory is by the time it's read;
its snapshot gone - Unanswered, as at the deadline, and the count re-aligned to `answerAt`. Window-0 clicks go with
stateId -1, so each is answered by a Contents unless the server drops it (container id, `stillValid`, an invalid slot):
the session refuses an invalid slot and a click while a window it knows of is open; an open nobody claims is closed.
Residuals, pinned by rows: a Contents no click is owed arriving while a click awaits its answer is taken for it; a
dropped click's Contents arriving late, after the re-align, with the next act in flight, refuses that act. Accepted,
not built for: a click the server drops in the round trip before an open it sent reaches the client - the gate still
open when it went - leaves the count one behind till one act goes falsely unanswered and re-aligns it: one false
unanswered act, and its hold-off, a drop; and a window opened between the check and a merge's second or third click
makes that click throw with the first already counted - the same drift, the same bound. The last 512 answers are kept,
more than any routine's clicks in a tick (a crafter's 2x2 grid, under 270; a handover, 64); a respawn clears the gate,
as the new player starts on its own inventory; a crafter claims only the window it is opening.

`PickupAnswer.of(before, now, quarryRemoved, dropsNear)`: count up - Confirmed; quarry not removed - Waiting; removed
with drops near - Waiting (walk to them); removed, none near - Confirmed("none dropped, or another took it").

Every kind: Waiting at its deadline is UNANSWERED and fails the step loud, as `Script` does today.

### The shell
- `Script`: `Expect` gains `expectedTicks` and `act` (old constructors 0, ""); `Step` gains `ready`, a precondition -
  a dig's break time - the step does not act until it holds, counted against the deadline, guards checked meanwhile.
  A met, failed or refused Expect with `expectedTicks > 0` is a `Timed` in the routine's `Timings.Kept`.
- `app`: the runner takes timings beside acts; `SoldierState.timed` writes `[Overrun]` (`LOG.warn`) when
  `Overrun.of` has one, and an `Act.Note(Kind.STEP, ...)` for every timed act with columns `expected_ticks`, `ticks`,
  `answer` (migration `V012__act_answer.sql`), read by `tools/ops/telemetry/acts.sql`: overruns by act over count.
- Route (`app.RouteSteps`, out of `SoldierRunner`): the place returns its sequence, which also covers the clearing
  dig before it; `Mover.inFlight` is answered by `BlockAnswer` each tick. Confirmed adds the cell to `scaffolding`;
  refused or unanswered counts in `refusedStep` (`STEP_TRIES`, `STEP_REFUSED_MILLIS`) and forces a replan, an
  unanswered one also a warning. While in flight nothing is resent; `standIn`, `STAND_IN_MILLIS`, `Mover.buildWait`,
  `STEP_FRESH_MILLIS` go. The torch broken in passing is the same act.
- Equip: `Hold` (select a hotbar slot) has no answer and is no step; `Wear`, `BringToHand`, `Replace`, `ToOffHand` are
  `SlotAct`s.
- `SimServer` (through `SimAnswers`): per kind {BLOCK, SLOT, WINDOW} `AtOnce | Late(n server ticks) | Never`, set per
  scenario on `SimSquad`; it keeps a sequence and acks after applying, a refused or no-op act acked too, as vanilla.
  Default `AtOnce`.

### Commits
The room is made (`SimDigs`, `app.RouteSteps`, `bot.supply.InPassing`); `RouteSteps` is per soldier, while
`scaffolding`, `stepPlacedAt` and `STEP_FRESH_MILLIS` stay the runner's, shared across soldiers, for G1 to place.
Shared pieces 1 (`command.Overrun`) and 2 (timings) are built: an overrun is a confirmed answer past 1.25x its
expected time, decided once in `Act.Note.overrun()`; a step waits for its `ready` within its timeout, then for its
answer within the Expect's deadline counted from the act. A routine's `Timings.Kept` comes from
`SoldierState.timings(routine)`, which the tick drains; a `Script` made without one is refused at its making if a step
states an expected time (or fails as it acts, for a step that says its expectation only then). Threaded: the runner's
`Handover`, the `Hunter` (G4), and every routine that builds a `Digger`, `Breacher`, `Mason` or `Builder` (G7) - the
runner's `stepCutter` under `SoldierState.ROUTE`, no routine holding the hands for it, and `Pack` and the scout's swap
(G3, `SlotWait`, under `RATIONS` and `HERDER`). Still to thread, in its gap's commit: the `Armourer`'s equip acts (no
script yet).
Shared pieces 3-5 are built: the ack decoded, `acknowledged()`, `int` sequences; `SimServer` acks after the update, in
one in-order stream of acts per player that a scenario can hold `Late(n)` or `Never` by kind (`SimAnswers`); the pure
`BlockAnswer`/`SlotAnswer`/`PickupAnswer`/`Answer`. A `useBlock`'s kind (window or block) is judged as it is sent, so
a late sim sets one kind at a time. `Inventory.replaced()` counts the inventory's own full Contents that answer its clicks (window 0,
`Slots.setContents`); a window's Contents (`ChestWindow`, `Crafter`, through `setWindowSlot`) is not counted, left
for the gap that needs it. Then a commit a gap, its sims
first - late (passes slower, overruns said) and never (fails at the deadline, a known failure until the fix flips it).
G7 built: dig and placement by ack in `Digger`, `Breacher`, `Mason`, `Builder` - a break time is the finish's `ready`,
a dig's start confirmed by its ack alone (timed "dig start"), the finish and a placement by `BlockAnswer` ("dig",
"place"), each read from the cell as its own connection saw it, a refused one failing the next tick
(`ConfirmedActsSimulationTest`: BLOCK late by 4, answered with overruns; never, failed at the deadline). Under
`SimAnswers` a dig's start never answered holds every act behind it, so the simulation shows the start unanswered at
its deadline and the finish never sent: an unanswered finish is `DiggerTest`'s alone. A dig's start is confirmed by
its ack alone and can't record a refusal: a refused start shows as its finish's. A placement's try that didn't land
waits before the next, doubling and spread by name; the wait comes before the block is taken in hand, and a cell that
comes to hold what it was to get meanwhile is not tried. A new cell starts with no tries and no wait, whatever the last
one's was. The stream's choices: a block lost from the hand before the act is not a try (designer's 1a), and repeated
losses are not bounded, `Footing`'s rearm firing once (2a). The base lighter's `Footing` torch runs outside Hands
every 20 ticks: a block it takes from a builder's hand is retaken and not counted, and its window-0 click while a
window is open is G3's session gate to refuse. A body come into the cell after it was found clear is read again as the
placement comes up (the step's `ready`): nothing is sent while one is there and no try is counted, and one there past
`Builder.BODY_TICKS` ends the script, the cell waited on as before; `SimServer` refuses a placement into a player's box,
as vanilla does (`BuilderTest`, `SimServerAcksTest`, and `FoodSimulationTest.aFarmInAHollowIsFarmedWithoutTramplingIt`
holding it). Open follow-up: narrowing the retry dig against a stale shared
model.
G5 built: Handover's facing step removed - the facing goes out with the walk's confirming tick and the first throw the
tick after, and `ArchitectureTest.noStepIsConfirmedByNothing` keeps any `Expect` of `() -> true` out of the main
sources (done when 3, for that pattern); no late or never sim, a facing has no answer.
G4 built: `Hunter.pickup` (the count of what game drops at this hunt's last strike, the quarry, where it fell, the
kill's tick) is answered each tick by `PickupAnswer`, the world read before the count - a drop walked onto between the
reads is then seen near and its count risen, never taken for none dropped - its drops those within
`Digger.DROP_RADIUS` of where it fell, which the hunter stands on; each answer is a `Timed` "pickup" in the HUNTER
routine's timings, and one unanswered at 100 ticks is a fail line and the hunter goes on. A quarry lost from sight, or
gone with no strike this hunt, is no kill and has no pickup. `HuntSimulationTest` holds it: drops late (an item entity,
picked up `Late(n)` server ticks after - `SimAnimals.Drops`), never, and none. Open follow-ups: a hunt that stops being
`wanted` on the kill's tick (short of food but not hungry with the quarry the only game in sight, or rations reaching
10 from meat picked up during the death animation) runs `stop()` before the kill is seen, so no pickup is made (from
before G4); a dead animal, still tracked for its ~20-tick death animation, can be struck again after its meat is in
hand, which re-takes the strike count, and an item's removal handled before its slot update reads none near with the
old count - each then confirms with the note "none dropped" on a real kill (the note and its ticks wrong, the answer
right).
G3 is built: `Pack` and the scout's swap keep their one click in flight in a `bot.script.SlotWait` (the pack's under
`RATIONS`, the scout's under `HERDER`), not on `Script` - a routine with no script; G6's `SlotAct`s can take the same.
A merge's three clicks are one act, decided at the third's answer: confirmed unless both stacks are part-stacks still.
A swap is judged by item, a throw by the slot no longer holding its item. A refused or unanswered act holds the
routine's clicks off 40 ticks, doubling in a row to five minutes; the same act may be sent again after that wait. A
keep builder's throw marks its ground (`thrownAt`) where it was sent from, as it is sent; a refused throw isn't taken
for picked back up.
Open from G3's gate: a step it blocks is failed under another name - Mason's as "no cobblestone carried" (its cell
passed over), a route step counted toward the cell's refusals and its torch still dug; `Footing.hold` and Builder's own
swap aren't gated, so with a window open they throw and the step or the build fails. Each should wait for the window
instead.
Still to build: G2 in-passing harvest/sow/torch counted on confirmation; G1 the route (the risky one); G6 stand-to and
the Armourer.

### Operator decisions (operator, 2026-12-01)
1. A pillar block not yet confirmed when the soldier must land on it is predicted in the soldier's own collision only,
   as the vanilla client predicts against its sequence: the chunk cache still holds only what the server sent. The
   prediction is cleared when the server refuses the block (acknowledged and not there) or never answers by the
   deadline, never by a timer otherwise; a refusal then goes as decision 6. No hovering: mid-air waits risk the
   server's flight check.
2. The factor's one home: two constants, `command.Overrun.FACTOR` and landing's, the rule written once in
   docs/conventions.md, `ArchitectureTest` holding them equal (`landing` may not depend on `command`).
3. Expected ticks: BLOCK, SLOT, WINDOW 3; PICKUP 25; deadlines unchanged (40; 100 for a pickup); the field's 5%
   signal tunes them.
4. An `act` row for every timed act (the ratio's denominator), not only for overruns.
5. `SimServer` keeps answering at once by default in this item; one tick late by default would move every sim and is
   its own item.
6. A route placement refused or unanswered counts as a refusal in `refusedStep` and forces a replan (not a CANTCO).
7. Out of scope: `Digger`'s `MAYBE_DROP_TICKS` pickup wait, Handover's `PICKUP_DELAY_TICKS` (a game rule),
   `PlacementAudit.SENT_MILLIS` (naming, not confirmation).

### Operator decisions for G3 (designer, 2026-12-02) - pending (stream built on the recommendations)
1. A throw's ground is marked when it is sent, whatever the answer.
2. A click in the inventory's window while another window is open throws in the session; `Footing` checks first and
   places nothing (an empty answer).
3. The gate is only a window the session knows is open.
4. An act that goes unanswered re-aligns the count to its `answerAt`.
