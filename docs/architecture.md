# Architecture

How the system is shaped, and why: the timescale split between echelons, how each echelon's
behaviour is modelled, the module boundaries, and the protocol pipeline.

## Latency architecture — why the hierarchy is stratified by timescale, not just rank

Minecraft ticks at 20/s (50ms/tick). LLM inference takes low-single-digit seconds. Those two
facts drive the entire control-loop design:

- **Soldiers run deterministic, non-LLM code every tick.** Movement, pathing, combat reflexes —
  plain Java, no model call, full stop. This loop cannot afford LLM latency.
- **A leader is paced by what decides for it** (`app.Pace`, built once for each leader from
  `minecraft.squad-leader.decides-with` and `minecraft.platoon-leader.decides-with`: a leader that
  is `command.DecidesByRules` gets the rules' pace, any other a model's). The waits belong to the
  model, not to the rank:

  | | Standing rules (the default) | A model |
  |---|---|---|
  | Squad leader's routine look | every SITREP - the squad loop's second | every 20 seconds |
  | Squad leader, on a soldier's new CANTCO or contact | that SITREP | not within 8 seconds of its last decision |
  | Platoon leader, on a request (a task done or stalled, Class I RED, a squad's CANTCO) | that SITREP | not within a minute of its last decision |
  | Where the decision runs | the squad leader's where it's asked, on the squad loop's thread: its order stands before that SITREP's orders go out. The platoon leader's on its own thread, started at once: its objectives are there for the next SITREP | on the echelon's own thread, queued, timed and alarmed on (`app.ModelCalls`); a routine one is shed while 3 are in flight |
  | The squad leader's terrain survey (a flood of the ground its point man can reach) | on the survey's own clock (`app.Surveyed`), on the squad leader's thread: every 20 seconds, or sooner once the point man is 16 blocks from where the last was taken or the objective is another. A decision reads the last one taken | one each decision, taken as it decides, on its thread |
  | The platoon leader's resource surveys (what each squad sees to gather) | one each decision, on its thread | the same |

  A rule answers in microseconds, so nothing is gained by making it wait and a report waits for
  nothing: a soldier's CANTCO, a squad's task done, are answered in the SITREP that carries them.
  A model's answer takes seconds and is paid for, so it's asked on a slow clock - the higher the
  echelon, the less often - and the soldiers keep executing the last order between its answers.
- **A decision waits on nothing, but what it reads that costs a search has a clock of its own.**
  The pathfinder's flood is the costliest thing a decision asks for, and the squad loop gives
  every soldier its orders each second: no search runs on its thread, and none runs once a
  decision. So a rule's decision between two surveys reads ground up to 20 seconds old, taken up
  to 16 blocks from where the point man now stands. The move is measured from where the survey
  says it was taken to the soldier nearest the objective across the ground; the squad loop picks
  the point man it surveys from the same way and within a height of the objective besides, so
  the two can differ by a soldier's place in the formation - or, a squad spread over heights, by
  more: so another is due for a move only once that soldier is 16 blocks from where the survey
  was taken and from where he stood when it was asked for. A survey is never read for another
  objective than the one it was taken for: under a new objective, and for a squad's very first
  decision, the decision is left to the next SITREP, when that survey is in - one order, from
  that objective's ground. A survey that fails is tried again on the same 20 seconds, not each
  SITREP; meanwhile the last one taken for the objective is read, and with none there's no
  decision and the squad keeps its last order, as a model's has none when its survey fails -
  ground not surveyed isn't ground that can't be reached. What changes faster than the ground -
  the soldiers' reports, their positions, the objective - is read fresh from the SITREP.
- **A rule asked every second gives an order only when it differs.** A rule's order equal to
  the standing one is neither sent, logged nor handed to the squad loop again (`Pace.stands`;
  the loop works an order's plan changes once for each order it's handed), as the platoon
  leader's objective equal to the standing one "holds". A model's every decision is said, as it
  always was. Two orders alternating second by second are a rule's bug, to be fixed in the rule:
  no wait is put back to hide one. A contact that comes and goes each second is one contact,
  reported once and ordered on at its start and its end (`command.SquadContact`); a task state
  or a squad leader's CANTCO that flickers each second still wakes the platoon leader each time
  (`DecisionPaceTest` pins each count).
- **A decision that fails, fails alone.** A rule's is the chain of command's `app.Faults`':
  its stack once, counted after, an alarm a minute while it lasts, in the dawn review. A model's
  is logged each time, "no decision - ...", as it's asked seconds apart.

This is deliberate: intelligence is stratified by decision timescale as much as by rank. Don't
collapse this — e.g. don't have a soldier call an LLM per-tick "just for this one decision"; that
reintroduces the exact latency mismatch the architecture exists to avoid.

## Behavior modeling: functional core, imperative shell

Each level of the hierarchy is built as a **pure decision core** wrapped by a thin **imperative
shell** that supplies real dependencies and executes real effects. `Soldier.receiveOrder`/`status`
and `DeterministicSoldier.tick` (see `command`/`bot`) accept and return plain, framework-free value
types (`Order`, `Position`, `SoldierStatus`) and a narrow read-only dependency (`WorldView`) passed
in as an argument, never held as ambient/global state. This is deliberate, not incidental:

- **Testability without a live server or an LLM.** A Soldier's per-tick decision — "keep trending
  toward the current Order's target, unless `WorldView` says the next step is solid" — is exercised
  by plain JUnit `*Test`s (not `*IT`) that construct a fake `WorldView` (a one-line lambda: "always
  clear," "always solid") and assert on `status()` across ticks. No Netty, no live dev server, no
  network at all — a deliberate contrast with `StatusPingLiveIT`/`JoinObservationLiveIT`, which
  stay necessary for exercising the actual wire protocol, but shouldn't be the only way to verify
  decision logic.
- **`SquadLeader`/`PlatoonLeader` follow the identical shape one level up** (`SpringAiSquadLeader`/
  `SpringAiGeneral` in `command-ai`), with one real difference from `Soldier`: an LLM call is
  inherently non-deterministic, so that decision core can't be fully pure. Each `decide(...)`
  splits into three pieces so only the middle one is impure: `buildContext(...) -> PromptContext`
  (pure: the situation, as the user prompt template's parameters) → `callModel(PromptContext)` (impure — the one
  call into Spring AI's `ChatClient`, returning a structured-output reply record) →
  `toSquadOrder`/`toObjectives(reply)` (pure validation into domain types; anything invalid
  throws). Only `callModel` needs faking in a test — with a hand-written `ChatModel` that fails if
  invoked, or one that answers canned JSON to exercise the whole structured-output path. This split
  isn't just for tests — it's the same boundary that keeps provider-specific shapes out of the
  decision logic (see [stack.md](stack.md)). The squad leader decides *what* (objective, formation, interval, intent - a `SquadOrder`);
  turning that into per-soldier slots is geometry, done deterministically by `command.Formations`,
  so the model spends judgement only where judgement is needed. Neither echelon calls the model
  when there's nothing to decide yet (no objective, no squads). `app`'s `ChainOfCommand` decides
  *when* each echelon thinks (see its javadoc). How prompts are written: [prompting.md](prompting.md).
- **A routine is an expect script: act, then wait for the confirming event - never for time.**
  Anything that acts and then needs the server's answer (crafting, placing, opening a window,
  smelting) is a `bot.script.Script` of steps. Each step names the event that confirms it, read
  from the soldier's own world/inventory model, and a deadline derived from server timing. The
  rules:
  - **Resumable by construction.** A step whose result is already there is skipped, so a routine
    is restarted rather than resumed. Its state lives in the world and the inventory, not in a
    program counter.
  - **Guards interrupt; faults fail.** A guard that stops holding (a hostile near, the work no
    longer wanted) *interrupts*: windows close, there's no backoff, and the next run picks up where
    this one stopped. A missed deadline, or an answer that rules the step out, *fails* loudly with
    the step and what was expected, then backs off. An answer already in is recorded before guards
    are checked. Exceptions to a guard belong in the guard itself: the unarmed soldier at an open
    table finishes its sword (`bot.craft.Crafter`).
  - **The world confirms; a precondition waits; an expected time flags.** Each `Expect` reads the
    world, the inventory or a window, never a tick count alone. A wait the protocol imposes - a
    dig's break time, which no answer ends - is a step's precondition (`Step.whenReady`), not its
    confirmation: the step acts once it holds, guards checked meanwhile. The two waits are apart:
    the wait for ready is bounded by the step's timeout, and a step never acts once that has
    passed; the answer is bounded by the expectation's deadline (its own, or the step's timeout),
    counted from the act. An `Expect` with an expected time names its act and records its answer -
    confirmed, refused or unanswered, and the ticks from the act - into its routine's
    `bot.script.Timings.Kept`, which the soldier's tick takes (`app.SoldierState.acted`); one
    confirmed past 1.25 x is an `[Overrun]`
    ([conventions.md](conventions.md#an-expected-time-flags-it-never-finishes)). A script with
    no timings is refused at its making when a step's expectation states an expected time, or,
    for a step that says its expectation only as it acts, fails then.
  - **Plan, then act.** Work out the whole job first, then batch it so each station is visited once
    (`bot.craft.CraftPlan`): 20 torches are one furnace load and one round of crafting, and a sword
    and a pickaxe come from one opening of the table. Use what is already standing within reach;
    a station that isn't is missing from the plan, never made and put down: it's the workshop's
    ([military-doctrine.md § 11](military-doctrine.md#11-pre-combat-checks)).
  - **Tested against a fake server** that answers as the real one does (`FakeCraftingServer`,
    `FakeChestServer`), a tick late, including one that never answers; a block act's answer, late, never or refused,
    through `bot.FakeAcks`.
  - **Sending back to back is fine when the server applies in order.** Several clicks, or a swap,
    select and place, can go out in one tick without waiting between them; one answer confirms
    them all (`SupplyRun`, `Footing`).
  - **A block act is answered by the server's acknowledgement of its sequence.** Each block act
    (`PlaySession.useBlock`, `useBlockFace`, `useItem`, `startDigging`, `finishDigging`) returns the sequence it went
    under, and `PlaySession.acknowledged()` is the highest the server has acknowledged on that connection. The ack
    follows on the wire the block's update its act caused - within that one connection: the shared world model is every
    connection's, the last writer winning, and a squadmate's connection a tick behind can write an older state after this
    one's update and ack. So an act watches its cell as it is sent (`PlaySession.watch`), its connection keeps the states
    its own server sends for the cell (`protocol.WatchedCells`, on the I/O thread before the ack that follows), and its
    answer reads the cell as `seen` there, else as the shared model holds it (`WorldView.seeing`). Acknowledged and the
    cell not holding what was wanted is refused at once, and the cell holding it is confirmed, ack or not
    (`bot.script.BlockAnswer`; a click's answer is `SlotAnswer`, a kill's pickup `PickupAnswer`, each kind's expected and
    deadline ticks `Answer`). A dig's finish and a placement in `Digger`, `Breacher`, `Mason` and `Builder` are confirmed
    so (`BlockAnswer.expect`, timed as "dig" and "place"); a dig's start, which changes no block, by its acknowledgement
    alone (`BlockAnswer.begun`, "dig start") - so a start is never refused: a refused start shows as its finish's
    refusal. Its break time is the finish's `Step.whenReady`. A placement that didn't land is tried again after a wait,
    doubling each try and spread by the soldier's name (`Builder.retryWait`). The wait comes before the block is taken in
    hand, and a cell that comes to hold what it was to get meanwhile is not tried (each step's `skipIf`); a block taken
    from the hand before the act is taken again and is not counted as a try. Every routine that builds one of them is given its `Timings.Kept`
    (`app.SoldierState.timings`; a step cut on the way, which no routine holds the hands for, `SoldierState.ROUTE`'s).
    The `Hunter` reads its kill's pickup by `PickupAnswer` - it waits where the kill fell, on its drops, till their count
    rises or nothing is left to pick up, never a fixed pause. The rest of the acts are backlog/confirmed-acts.md's.
  - **A container click is decided on its own answer.** Every click in the inventory's window goes with stateId -1
    (`ContainerClick.NEVER_CURRENT`), which the server's never is, so the server answers each with one full Contents,
    in order - unless it drops the click unanswered: a container id that isn't the one it holds open, or a slot it
    rejects. So the session refuses those before they are counted or sent: a slot the inventory hasn't throws, and so
    does a click in it while a window the session knows of is open (`PlaySession.inventoryClickable()`, set by the
    server's open and cleared by either side's close, and by a respawn, which starts the player on its own inventory);
    a routine that would click checks first (`Footing` doesn't place a block that needs a swap, the pack and a scout
    wait, stand-to waits). A window the server opens that no routine
    claims is closed (`app.ContainerDispatch`). The session counts the clicks sent (`PlaySession.clicksSent()`), the
    inventory the Contents that answer them (`Inventory.replaced()`; one no click is owed - at login, a respawn's -
    answers none) and keeps the inventory as each of the last 512 left it (`Inventory.answer(n)`) - more than any
    routine sends in a tick. An act is decided on its own answer's snapshot once the count reaches the clicks sent with its last click - never on the inventory as it
    is by then, which a later click or a Set Slot may have changed (`SlotAnswer`); before that nothing decides it, and
    one with no answer by its deadline, or whose snapshot is gone, is unanswered and re-aligns the count past it
    (`Inventory.realign`), so the next act's answer is its own. A routine with no script - the pack's swap, merge and
    throw (`bot.supply.Pack`), a scout's swap of its food into the hotbar (`app.ScoutMissions`) - keeps one act in
    flight in a `bot.script.SlotWait`: nothing else is clicked on the stale inventory till it is answered, each answer
    is timed against `Answer.SLOT` into the routine's timings, and a refused or unanswered act is said loud and holds
    the routine's clicks off - 40 ticks, doubling each failure in a row, five minutes at most - so the same act is never
    sent again at once. A stack thrown marks the ground it was thrown from as it is sent, and counts once confirmed.

- **One routine has the hands at a time, by one priority order** (`bot.Hands`). Routines tick in
  that order, each told whether it's free: free while no other is under way. Nothing preempts;
  a routine that should give way mid-run says so in its own guard. The routine holding the hands
  also says where the soldier stands, whatever its squad's order - a dig's included; another's
  stand counts only when none is held.
- **A soldier's activity is one value, and each span of it an event.** `bot.SoldierActivity` is a sealed
  type - fighting, recovering, on a task, unassigned - so two at once can't be written down. It's the task, not its
  step: the report and the routine with the hands change many times within one task, and are kept beside it. Each
  soldier's tick reads its activity off its report and the task the squad's register has it on.
  `bot.ActivityTrack` counts the changes and the returns - back within ten seconds to the activity just left; each
  span - closed at a change, at a death, and at least every minute (`ActivityTrack.spans`) - is an `activity` row in the force's
  telemetry (below), live in the store and in a squad simulation in its own sink. So is each span of `still`, stood
  still past a 10 s pause and whose (`app.StoodStill`: under orders, at work or in contact while out of rest; without
  work, holding where sent by day while its squad has a task), closed at a change and at least every minute, from the
  spell's true start, under the tasking it began under (`app.SoldierState.still`); a spell ends - `next = 'ended'` -
  when the soldier moves, rests, or its watch lets it go. The activity names what was decided; it doesn't
  decide yet (backlog/soldier-state-machine.md). A soldier's state between ticks is `app.SoldierState`, built with its
  connection, so a reconnect starts it empty.
- **Borrowed from the actor model's discipline, not its runtime.** An actor's single-threaded
  mailbox processing is *one* way to guarantee a unit of state is never touched by two threads at
  once; a per-tick loop that's the sole writer of its own Soldier's state is another. We get the
  guarantee `Soldier` needs (no shared mutable state, no locking) from the tick loop already being
  the sole caller, without pulling in an actor runtime (Akka/Pekko) that would sit awkwardly
  alongside Spring Boot's own threading model and isn't needed to solve a problem this narrow.
  The one cross-thread seam is container updates arriving on Netty's I/O thread for a routine the
  tick is driving; routines `synchronize` on it. If that seam ever races, a per-soldier mailbox
  (Netty enqueues, the tick drains) is the fix. Running ticks on Netty's event loop is not: that
  puts pathfinding on an I/O thread shared by several connections, and Netty outside `protocol`.

**Where world state fits:** a soldier's `tick` depends on `WorldView` (a narrow, read-only query —
is this block solid, which hostiles are near), not on the shared structures behind it. Its real
implementation, `bot.world.WorldModel`, combines a `ChunkCache` and an `EntityTracker`, both fed by
every Soldier's own connection. The chunk cache — loaded as chunks arrive and unloaded as they leave — is a *shared*
structure (the block data is the same ground truth for every soldier; there's no reason to decode
or store it per-connection), but chunk *visibility* is per-connection, so eviction has to be
reference-counted (loaded by which connections). A chunk another connection holds keeps its blocks when sent again -
its block updates keep it current, and a chunk sent earlier can arrive after another stream's update - and a soldier
that respawns lets go of every chunk it held, since the server never unloads what it saw before. A chunk sent again is
also the model's check on itself: where it differs from the one kept, the log says how many blocks and the first few
(`[World]`, `ChunkCache.Divergence`). The camp's chunks are held the whole time and never sent again, so every 10 minutes the
runner logs the camp's wall, the farm's soil and the two cells over it, and the stockpile chest as the model holds them
(`[Sweep]`, `SoldierRunner.SWEEP_EVERY_MILLIS`), for a console sweep against the server. `ConcurrentHashMap.compute()`
gives atomic, per-chunk-key read-modify-write for that bookkeeping directly — no dedicated writer
thread or event queue needed; reads (`isSolid`, called every tick, from every soldier) stay
lock-free `get()`s, which matters because the tick loop is the one place in this system latency is
never supposed to creep in.

## Telemetry

The events are values of `command.telemetry`. `bot` decides when a span of a soldier's activity closes
(`bot.ActivityTrack.spans`); the shell builds the event from it (`app.SoldierState` builds the `Activity`, the
`Incident`, the `Status`, the `Act` and the `Prediction`, `app.OrderEvents` each `OrderEvent` and `Decision`) and hands it
to the force's journal (`app.ForceJournal`, one a chain of command), which stamps it - the time, the world's ticks,
the echelon, unit and squad - and gives it to one sink, injected as `forceEvents` (`app.Telemetry`): ClickHouse in the
garrison (`app.ClickHouseSink`, by `minecraft.telemetry.store`), memory in a test, each its own. A squad simulation's
sink also writes each event to its scenario's log as `[Event]` and its row as JSON (`app.LoggedEvents`). Nothing in the
force reads the store to decide. A fact that is an event is not a log line.

- **The sink never holds up a tick.** It offers each event to a bounded queue, a full one - or a closed sink - dropping
  and counting it; one flusher on its own thread sends a table's rows a POST as `JSONEachRow`. A flush that asks the
  store nothing neither fails nor recovers; the store is back when a send lands (`app.StoreHealth`). Its faults are
  `app.Faults`' - the stack once, an alarm a minute until a send lands, in the dawn review - and the events lost are
  said once a minute while any are, and when sends go again. A table the store refuses is that table's request
  failing: its rows lost, counted, and the other tables' sent; a store that doesn't answer loses what wasn't sent,
  counted, and the next flush goes - nothing is spooled, nothing probed. An event whose row can't be written is
  dropped and counted as unwritable: a fault of its kind - the event's type and where the writing threw, never its content - and not the
  store's; its stack once a run, an alarm at most once a minute - when another comes a minute or more after the stack
  or the last alarm - and never said to recover, since a batch without one is no evidence its producer is mended. The
  rest of its batch goes; a batch of only such events is what an empty batch is. Closing flushes what's queued within
  a cap, then cuts off the send under way; each event is sent, dropped, unwritable or lost, counted once by whoever
  took it from the queue.
- **The app applies the store's schema**, at its first send of a run: the numbered files under
  `app/src/main/resources/db/telemetry/` (`app.SchemaFiles`; the rules for them in that folder's README), one statement
  each, never edited once landed, each recorded in `force.schema_version`; then each table's TTL brought to
  `retention-days` with an ALTER that rewrites no part. A table is partitioned by the hour and dropped a partition at a
  time once its newest row is past the retention.
- **Each row says its run**: deploy.sh's name for it, or `by-hand-` and the instant a run started by hand began.
- **An order has an id where it's issued**, a run's sequence from the journal (`ForceJournal.nextId`): `OP-n` the
  operator's, `T-n` the platoon leader's task to a squad, `F-n` a squad leader's FRAGO, `S-n` a soldier's tasking in
  its squad's register. An `issued` row names the order above it - a task the operator's order while that order's trace
  is open, a FRAGO or a tasking its squad's task (an escort's squad is under the operator's order till the escort
  ends); a span of a soldier's activity carries the tasking it began under - a still span the one its spell began or last
  changed whose under. A detachment's tasking is its squad's row
  - `squad` the squad, `from_unit` the detachment - under the squad's task. An id is kept with the work it names, in
  memory, and ends with the run.
- **An order's life is `order_event`**, a row a transition (`command.telemetry.OrderEvent`, built in
  `app.OrderEvents`): issued, then done, stalled, resumed, CANTCO, relieved, interrupted, taken off or superseded. A squad's task
  moves as its SITREPs measure it (`OrderEvent.standing`), each toward the objective it had as it was made, so a task
  given since moves on its own; one done is not superseded. A soldier's tasking moves as its unit's register finds it
  (`command.TaskRegister`'s changes), is taken off with a detachment stood down, and is interrupted when a fight or a
  recovery takes the soldier off it. It is relieved when its squad bars the soldier from it for now
  (`TaskRegister.relieve`), and taken off at the next cycle where the task's gate holds the soldier off it - or done
  then, with no taken-off row, if the squad's measure of the task reads 0. On a task whose gate doesn't, the soldier
  stays on it and the relieved row is written again each time the bar runs out. An order
  given over the radio is still said there; what the order does after is a row, not a line of the log.
- **A routine's spell with the hands is `hands`, an `activity` row at its end** (`app.ErrandLedger`, stamped by
  `app.SoldierState` under the tasking held when the spell began): the blocks walked, the items moved and used up -
  a transfer's (a deposit, a hand-over, a draw, a scavenge) used up nothing - where from, the farthest it went, and
  whether it paid: 40 blocks or more walked for 3 items or fewer didn't (`ErrandLedger.unpaid`). Four that didn't, none
  between moving more than 3 items, are a loop, `[Outcome] loop ... SHORT` in the log. A spell open across a
  reconnect - the ledger outlives the connection, the soldier's state doesn't - or still open at shutdown has no row.
- **What befalls a unit is `incident`** (`command.telemetry.Incident`): a death with the server's cause, its killer
  and the flight recorder's last seconds - the span of activity open then closed at it, `ended_by = 'death'`; a contact
  begun, changed or over, or a hurt with nothing in contact, with its hostiles, the soldier's kit and the rule that
  chose the response (`bot.ContactLog`, taken by the soldier's tick), and each try off a lip with its means
  (`bot.OffTheLip`); damage; an alert - stood still, without work, crowded, an unknown block, a site unreviewed, no way
  off a lip after three tries; a disconnect with its reason; a fault - its first with the stack in the
  log as well, its alarms and recovery rows only. The sink's own faults stay in the log: the store they're about may be
  down. Whatever saw it makes a note of it, nothing of whose or when; the shell stamps it - a soldier's by its state
  (`app.SoldierState`), the rest by the journal.
- **A soldier's SITREP is `status`** (`command.telemetry.Status`), a row every 5 s - where it stands and whether the
  world model has blocks there, its report and order, health, food, deaths, weapon and kit counts (`Kit.counts`), what
  it carries, its activity - under the tasking it reports to. The squad's SITREP line stays in the log, without its
  soldiers.
- **What a soldier does is `act`** (`command.telemetry.Act`): a block dug or placed, at any height, with the tool in
  hand and the routine holding its hands; a blow struck, with the kind struck, or an arrow loosed; an item eaten,
  crafted or taken from a chest. Digs, placings and blows go through the one session every action goes through
  (`app.PlacementAudit`), which names a dug block as the world model had it when the dig was sent - a dig on an empty
  cell or a fluid breaks nothing and is no act; the rest are noted by the routine that did it (`bot.Acts`, taken by the
  soldier's tick). Each is stamped by the soldier's state (`app.SoldierState`), at its own cell or where the soldier
  stood. An act is what was sent, not what the server confirmed: one it refused is a row too. A `step` row is a
  script's act with an expected time (`bot.script.Timed`): the act in `item`, the step in `detail`, and its answer,
  expected and actual ticks in `answer`, `expected_ticks` and `ticks`, and `overrun` 1 for an answer confirmed past
  1.25 x (`Act.Note.overrun`: the store holds no copy of the factor); `telemetry.sh acts` counts them by act over the
  last day, overruns as a share of the confirmed.
- **A decision is `decision`** (`command.telemetry.Decision`): a row each time the platoon leader decides - its
  trigger the causes that woke it, discarded when the mission changed while it decided (an operator's order, or an
  escort ended), under the operator's order it was asked under - and when a squad leader gives an order or its CANTCO
  comes or goes (`SquadCommand.decisionRow`), never for an order that stands. A decision that throws writes no row:
  the standing orders are kept and `[PL] no decision` said. `shown` is what it was shown; `chose`, the why: the platoon leader's draft for each squad against what was
  given, a squad leader's fields of its order that differ from the one that stood, and its report; `issued` the ids
  of the orders it gave. `rule` is empty until the deciders name the rule that fired.
- Orders received a minute are `orders_received`, a SummingMergeTree a materialized view fills from `order_event`'s
  issued rows; it counts from when it was made.
- **What an act was planned to take against what it took is `prediction`** (`command.telemetry.Prediction`), with the
  squad simulation's rate for its kind (`app.Ledger.BASELINES`): a route walked to its goal, its steps planned and the
  ticks it took; a farmer's harvest and sowing, crop-ticks a crop and cell-ticks a cell. `app.Ledger` makes each note -
  a kind with no baseline throws - and the soldier's state stamps it. `[Fidelity]` is said when a ten-minute rate is
  more than 1.5 times off, either way.
- **Read by queries**, `tools/ops/telemetry/<name>.sql`, run by `tools/ops/telemetry.sh` (DEVELOPMENT.md, "The
  telemetry queries").

## Maven module layout

Multi-module reactor rooted at `minecraft-parent` (root `pom.xml`, `packaging=pom`). Current
modules:

- **`protocol`** — the from-scratch Netty-based wire protocol client (framing, packet codecs,
  compression, encryption, the Handshake/Status/Login/Configuration/Play state machine). Netty
  types are confined to this module — nothing outside it imports `io.netty` directly (enforced,
  see below).
- **`command`** — the chain-of-command *interfaces*, deliberately framework-free (no Spring, no
  Netty). This is the "interface package" both `command-ai` (an implementation of
  `PlatoonLeader`/`SquadLeader`) and `bot` (a consumer of those interfaces, and the implementation of
  `Soldier`) depend on, so that neither has to know about the other.
- **`command-ai`** — Spring AI-backed implementations of `PlatoonLeader`/`SquadLeader` from `command`
  (`SpringAiPlatoonLeader`/`SpringAiSquadLeader`), and the platoon leader's
  conversation with the operator (`PlatoonLeaderChat`). Depends on `command`, not the other way around.
- **`bot`** — the deterministic per-tick soldier runtime. Depends on `protocol` (to actually
  connect and act) and `command` (interfaces only) — never on `command-ai`. A soldier must not
  know or care whether its orders came from an LLM or a hand-typed test order.
- **`sim`** — the world model the tests of `bot` and `app` stand on, taken by both at test scope; today the server's
  facts (`Facts`: items, digs, hostiles, the furnace, constants), tables under `facts/<protocol>/`, each row naming its
  source. It depends on no module of the force (`bot`, `app`, `command`) - enforced, so a fact can't be the bot's own
  estimate handed back. What it is to become is backlog/one-simulator.md.
- **`landing`** — the local merge queue that lands changes on main. It depends on no other module
  and none depends on it (only `app`'s tests, to import it for ArchUnit), since it runs from an
  installed jar to gatekeep this code. No Spring, no Netty; code outside the package
  `landing.shell`, kept for its shell, does no I/O and reads no ambient clock or environment.
- **`launcher`** — what a scheduled run executes: the garrison watch's findings, the one cap on sessions and the token
  cap on each (docs/watches/garrison.md, "A run from the schedule"). It depends on no other module and none depends on
  it (only `app`'s tests, as for `landing`); `tools/ops/launch.sh` builds its jar from the tree it runs. Code outside
  the package `launcher.shell` does no I/O and reads no ambient clock or environment; the shell alone reads Claude
  Code's transcripts, for a session's spend.
- **`objectives`** — the dispatcher of backlog/objective-lifecycle.md: which session a backlog item's next stage needs
  (`Dispatcher.decide`), from the items as `ItemReader` reads them, the landing queue's state as `landing state --json`
  writes it (`QueueCodec`) and the starts already made. It depends on no other module and none depends on it (only
  `app`'s tests, as for `landing`), so the queue starts no session; the launcher is to run its jar and read its JSON.
  Jackson reads the queue and an item's front matter, CommonMark its Markdown. Code outside the package
  `objectives.shell` does no I/O and reads no ambient clock or environment; the shell (`Objective`) runs in shadow
  from `tools/ops/launch.sh`, reading git and `landing state --json` as processes (DEVELOPMENT.md, "The dispatcher, in
  shadow").
- **`app`** — the Spring Boot composition root: `main()`, DI wiring of concrete beans from every
  other module, and the ArchUnit tests that enforce the boundaries above.

**This is a first cut, not a commitment** — the platoon leader form of this test is stated once, in
[conventions.md](conventions.md#how-this-project-stays-legible-as-it-grows) (tenet 3); here's what it looks like applied to module
granularity specifically. Per-module granularity was chosen deliberately small: package-level
interface/impl separation (`command` vs `command.ai`) gives most of the decoupling benefit already,
so a package only graduates into its own module when something real forces it (reuse, independent
versioning, or a build-time reason to forbid a dependency edge that a package boundary can't
express). Don't pre-split modules speculatively.

**Enforcement: ArchUnit, not JPMS.** `app`'s `ArchitectureTest` encodes the boundary rules above
(Netty confined to `protocol`; `command` never depends on `command.ai`; `bot` never depends on
`command.ai`; `command` never depends on Spring or Netty; `sim` depends on none of `bot`, `app` or `command`; `landing`, `launcher` and `objectives` each stand alone and
their cores do no I/O) and runs as part of the normal test
suite. Real `module-info.java`/JPMS module-path enforcement was considered and rejected: Spring
Boot applications almost universally run on the classpath rather than the module path, because
Spring's proxying/reflection-heavy DI has real friction under JPMS's strong encapsulation.
ArchUnit gives compiler-adjacent enforcement (a broken rule fails the build) without that
friction.

## Protocol pipeline architecture

`protocol`'s Netty pipeline is deliberately eleven stages, each with exactly one responsibility,
not the two merged handlers ("frame+compress" / "decode+dispatch") the module started with:

```
bytes → FrameDecoder → IdleStateHandler → ConnectionWatchdogHandler → FrameStatsHandler → CompressionDecoder → MarshallingDecoder → PacketLoggingHandler → SessionStateManager → control handler → bot
bytes ← FrameEncoder ← IdleStateHandler ← FrameStatsHandler ← CompressionEncoder ← MarshallingEncoder ← PacketLoggingHandler ← SessionStateManager ← control handler ← bot
```

(Netty runs outbound handlers in the reverse of their pipeline-registration order, which is why
registering all eleven in the order shown above produces the correct order in *both* directions —
see `MinecraftClient.addPipeline`'s javadoc. `ConnectionWatchdogHandler` has no outbound line: it's
inbound-only, so Netty skips it entirely when walking the pipeline for a write.)

Splits into two planes plus the application above them — **data plane** (Framing, the idle
watchdog, Compression, Marshalling: zero *game* decisions, applies identically to every packet or
timing event regardless of content — the watchdog's "close on no traffic" is the same
terminate-not-degrade guard as the resource-exhaustion checks elsewhere in this plane, just keyed
on time instead of size), **control plane** (session management + protocol reply: protocol-level
decisions, never game decisions), **application** (`bot`, entirely outside the pipeline). One
concrete violation to watch for: `ClientInformationPacket.defaults()` is currently hardcoded inside
`JoinClientHandler` — application content living in control-plane code, tolerated for now because
nothing yet needs to vary it (backlog/client-information-override.md).

See [protocol-pipeline.md](protocol-pipeline.md) for the full plane/tier table (including
`FrameStatsHandler`/`PacketLoggingHandler`, the two cross-cutting logging handlers this framing made
room for, and the idle watchdog pair), the tenets each control-plane handler is held to, a worked
walkthrough of an actual join, and the reasoning behind every structural choice — marshaller-per-
state, swappable delegates over pipeline surgery, unrecognized-packet handling, resource-exhaustion
guards. Keep that doc in sync whenever a stage's responsibility changes — this section states the
rule, that doc is where the detail and the "why" for each stage lives.

## Squad simulation: the app's own code, with no server and no model

`app`'s squad simulation runs a whole squad through a task with the real runner, chain of
command, drills and routines, in seconds - its scenarios a class a family (`SquadSimulationTest`, and
beside it the mine's, the keep's and its builders', the wall's, the camp's light, food, recovery, the
farm's and the wood's duties, routing, the rejoin after a server stops), each under the 1000-line limit:
- **Time and threads** come from `Clockwork`: the wall clock and real threads in the app, and in
  the test `SimClock`, which runs every scheduler on one simulated clock, in time order, on the
  test's thread. A run is the same every time, and a task that throws fails it.
- **The server** is `SimServer`: one world, and a `PlaySession` per soldier answering as the
  vanilla server does - blocks broken and placed, drops picked up, slots swapped, the time of day,
  ground tilled and sown, wheat that ripens a stage every 10 seconds (far faster than the server's
  random ticks) - and refusing what's out of reach, and a block placed where its box would meet a player's, the placer's
  own included (a torch or a sapling, with no box, goes in). A dig is timed by the tool in hand, as the server times it, and
  one finished too fast is refused (`SimItems.dugTooFast`); a bucket's pour traces its ray as the server does, stopping
  at the first block that's neither air nor water - a crop or grass included (`SimBuckets`). Its animals stand where
  they spawn till a player within 10 blocks holds their kind's food, then walk after it, a block up or down, never
  into water or off a drop (`SimAnimals`); `AnimalScoutEvalTest` walks `bot.supply.Herder` against them, and
  `ScoutMissionSimulationTest` a squad on the operator's mission. A soldier is sent the chunks in view of where it
  joins and those that come into view as it walks, each once, none unloaded behind it (`SimChunks`). What it
  doesn't model throws, naming the action. It acknowledges each block act after the block's update, as vanilla does, a
  refused or no-op act too. It handles a soldier's acts in the order sent, as the server does, and a scenario can have
  it answer blocks, slots or windows late by some server ticks or never (`SimAnswers`, set through `SimSquad`): such an
  act holds the soldier's stream - it and everything sent after it, a select or a move included, handled in order when
  it falls due, or never. By default every act is handled at once. A
  server that stops and starts is a connector wrapped round its joins, refusing them while down
  (`RejoinSimulationTest`).
- **The platoon leader and squad leader are scripted**: a `PlatoonLeader` that hands out a fixed objective, and
  a `ChatModel` that answers a fixed `SquadOrder`.
- **One builder wires the squad**: `SimSquad` takes the ground's server and clock, the roster, the kit, the scripted
  leaders and the runner's options, and builds the chain of command and the runner as the app does; a scenario is
  its world, its squad and its outcome. A sim wires its own only where `SimSquad` has no option for it.

A live failure becomes a scenario there first: the world that caused it, and the outcome the
squad should reach (cobblestone and raw iron carried, say), not the steps it should take. Each
scenario's app log goes to `app/target/sim/<scenario>.log`; scenarios run in parallel
(docs/conventions.md, "Tests run in parallel").

A stuck soldier is a case in the registry of stuck soldiers (`StuckEvalsTest`; operator, 2026-11-20): one file
under `app/src/test/resources/stuck/` per live failure (the cases the garrison drafts, `garrison-state/worlds/`, are
triaged first by `StuckTriageIT`: the newest replayed with the soldier alone, and a table of which reach their goal -
docs/watches/garrison.md) - the recorded ground (`garrison-state/worlds/`, copied to
`worlds/`), where the soldier stood, what it carried, where it was going, and what correct is there (stands within
so far of its goal within so many minutes). Each is replayed and printed `[Eval] stuck/<case>: PASS|FAIL`. A case
not fixed yet is marked `knownFailure`: reported, not failed - and failed once it passes still marked, so the mark
comes off with the fix and the case holds it from then on. Every known case in `app`'s tests goes through
`KnownFailure`, the stuck cases, the duty orders' and the recorded contacts' alike. Live, a soldier stuck a minute - or killed, a contact gone wrong (field598: Jack's death
over a pit didn't replay in a world built by hand) - has its case drafted beside its kept ground (`app.StuckCase`, `garrison-state/worlds/<soldier>-<time>.case.json`): where it stood,
its kit rebuilt from the counts it reports, the goal of its walk, marked known - what correct is there is the
filer's to confirm or rewrite.
