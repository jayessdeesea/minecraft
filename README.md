# minecraft

## What it is

A chain of command, fighting and working in a Minecraft world, that an operator directs by talking to a model:

- **The operator** talks to a model - the chat - which turns their words into missions and answers from the
  force's registers. It is the only model at run time.
- **The platoon leader** decides by standing rules - drills, no model. It carries out a strategy - build a base,
  chunk by chunk, from a plan, the farms and stores first - and the operator's missions above that, and gives
  each squad an objective with its intent.
- **Squad leaders**, one per squad, decide by standing rules too. Each turns the platoon
  leader's objective into orders for its soldiers: where to go, in what formation, at what interval.
- **Soldiers** are Minecraft player bots: deterministic Java that calls no model. Each runs every
  game tick (50 ms). It moves, fights, gathers, builds and crafts on its own initiative, within its
  last order.

Four squads of four are in the field. Out of the box the chat runs on the local model
(Ollama), so the project runs without an API key. To put it on a frontier model, set
one key, `minecraft.platoon-leader.chat-model: anthropic`; `minecraft.platoon-leader.decides-with: model` and
`minecraft.squad-leader.decides-with: model` put the platoon leader and the squad leaders back on a model, for comparison
([DEVELOPMENT.md](DEVELOPMENT.md#1-start-the-dev-server-and-local-model)).

## Why it exists

To build a fleet of bots that works: a force that feeds, arms and shelters itself, and carries out
an operator's missions - a keep built, an outpost founded, a region surveyed - in a world that runs
in real time, is partly observable, and is hostile at night, so plans meet friction.

It began as a way to collect data on tiering AI agents, a strong model handing down to weaker ones.
What that taught shapes the fleet: the bad decisions came from a model doing arithmetic or working
out state it should have been shown, and the deterministic parts - the drills, the equipment
ladder, the foreman's share-out of a dig - do their jobs better than a model asked to. So judgement
goes to one model at the top, with the cost of a call low and everything it needs computed for it;
the rest is code organised as an infantry platoon is, so the doctrine for each job comes from the
manual for that job.

Questions it can answer:
- How much of a force's work can run on standing procedures, and what has to reach a commander?
- What does a commander have to be shown, computed, to choose well among missions?
- Where does a force overextend, and what gate, pause and fallback keep it within its supply?

> A good martial artist does not become tense, but ready. Not thinking, yet not dreaming. Ready for
> whatever may come. When the opponent expands, I contract; and when he contracts, I expand. And when
> there is an opportunity, 'I' do not hit, 'it' hits all by itself. - Bruce Lee, *Enter the Dragon*

The force is meant to grow like that: ready, not tense. Its area of control expands where what the ground
yields outruns what holding it costs, and contracts where the price rises. It doesn't try to win every fight;
it wants to win the war. Expanding and contracting are a reflex of state the force measures - stocks, losses,
yield - not a decision forced under pressure. And the reflex is the soldiers' standing procedures, acting in
every tick without asking a model. The commander's judgement is kept for what no procedure covers.

Every order, acknowledgement and report goes out on a radio net, which the log carries (`[PL -> Alpha] OPORD`,
`[Bravo -> PL] CANTCO`), and each order's life - issued, done, stalled, CANTCO - is a row of the force's telemetry. The squad leader and the platoon leader each have a repeatable evaluation
of their decisions, and whole-chain scenarios run the full hierarchy against the dev server.

## How it's built

**Military command structure and communication:**
- **Mission command:** orders carry intent, and subordinates use their own initiative within it.
- **Order formats:** OPORDs and FRAGOs.
- **Acknowledgements:** WILCO, CANTCO and SAY AGAIN, each operator order traced down to the soldiers at it.
- **Reports:** SITREPs and SALUTE reports.
- **Movement:** formations and intervals.

That doctrine was built for humans under stress, and part of the experiment is how well it fits
LLM agents. The doctrine, its manuals, and how each piece maps onto code:
[docs/military-doctrine.md](docs/military-doctrine.md).

**Intelligence is split by timescale as well as by rank.** A model call takes seconds and a game
tick is 50 ms:
- Soldiers never call a model.
- Squad leaders think every few seconds.
- The platoon leader thinks less often than that.

Why: [docs/architecture.md § Latency architecture](docs/architecture.md#latency-architecture--why-the-hierarchy-is-stratified-by-timescale-not-just-rank).

**The stack:**
- Java 25 and Maven.
- Spring AI for the model calls, with the provider picked in config.
- Netty for the network.
- No Minecraft libraries. The wire protocol, compression, chunk decoding and the connection state
  machine are all written here, pinned to one Minecraft version.

Module layout and the rules that keep it legible: [docs/architecture.md](docs/architecture.md) and [docs/conventions.md](docs/conventions.md).

## Start here

[DEVELOPMENT.md](DEVELOPMENT.md) covers how to:
- run the dev server and the local model;
- build;
- put the squads in the field;
- watch them from a real client.

## Docs

- [AGENTS.md](AGENTS.md): the rules every change needs, and where each reference lives.
- [docs/military-doctrine.md](docs/military-doctrine.md): the doctrine the chain of command
  emulates, and its mapping onto code.
- [docs/protocol-pipeline.md](docs/protocol-pipeline.md): how the `protocol` module's Netty pipeline
  works, including a walkthrough of a join.
- [docs/protocol-spec.md](docs/protocol-spec.md): the Minecraft wire protocol as implemented here.
- [docs/world-data-spec.md](docs/world-data-spec.md): the chunk, block and light formats the client
  decodes.
- [docs/development-lifecycle.md](docs/development-lifecycle.md): how a change is made, from an idea
  to the running garrison, many at once.
- [docs/entry-docs.md](docs/entry-docs.md): how to keep this file and DEVELOPMENT.md current.
- [backlog/](backlog/README.md): planned and open work.

## Building

```
mvn verify
```

This produces a runnable Spring Boot jar at `app/target/app.jar`.
