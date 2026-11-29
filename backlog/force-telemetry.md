---
status: in-progress
priority: P2
doctrine: FM 6-0 (the unit journal and the after-action review)
---

# Telemetry: the force's events in a store of their own, the log cut to what's left

## Why
Optimising the hierarchy needs the record, not the log (operator, 2026-11-13): what each echelon was told, what it
decided and why, and what it did, as data queried after the fact - how long each order took, where time went, what
each CANTCO cost. Today that is prose in the garrison log (`[State]`, `[Contact]`, `[Casualty]`, `[Dig]`, `[Place]`,
`[Alert]`, and the ten-minute rollups `[Idle]`, `[Errand]`, `[Ledger]`), about 6 GB a week, read by grep one soldier
at a time and not at all across a day.

The operator (2026-11-27) wants it as streaming telemetry into a store of its own, with views over it: which soldiers
died in the past hour and what each was doing for the five minutes before; which have been idle in the last eight
hours and what orders they had before; who received more than x orders in y over the last z hours. Moving toward
Kubernetes, still on Docker Compose for now.

This is a different usage from the platoon leader's registers (`app.Registers`), and out of their scope: append-only,
high-rate, read by analysis and the watches, never by the force to decide. The garrison watch's assertions over the
store (`tools/ops/telemetry/assert/`) - which exist, their thresholds and rules - are backlog/watches.md's; this
item's are the tables, the schema, the sink, `telemetry.sh` and the operator's views and queries. The registers stay
as they are.

## Decided (operator, 2026-11-27)
- **A store of its own: ClickHouse,** one node, in compose beside `minecraft` and `ollama`; the same image under
  Kubernetes later. Columnar SQL, time windows and `ASOF JOIN` for "the last order before", materialized views,
  JSON ingest. Not Prometheus (numeric series; no events, no joins - it may come later for process health:
  tick time, GC, connections), not Loki or Splunk (they parse prose at query time, so a log line reworded breaks a
  view).
- **Events, not log lines, and not through log4j.** Emitted typed, written through Jackson, sent to the store. A
  fact sent as an event leaves the log in the same commit - never both - so the log shrinks to what nothing reads
  as data: startup, errors, the protocol, what's unexpected.
- **Kept at most seven days, dropped by the hour.** Each table is `PARTITION BY toStartOfHour(ts)` with
  `TTL ts + INTERVAL <retention>` and `ttl_only_drop_parts = 1`: an hour's partition goes whole once its newest
  row is past the retention, with no rewrite. 168 partitions a table at seven days. Retention is one setting.
- **A span is closed at each change, at least every minute, and at death** - so the five minutes before a death,
  and an idle spell still going, are rows; a spell is its rows grouped by unit and start.
- **A squad simulation's events are also JSON lines in its scenario's log** (`target/sim/<scenario>.log`), so a
  failed simulation can be traced from disk; the garrison's log carries none.
- **A sixth table, `status`:** each soldier's SITREP status every 5 s - position, health, food, deaths, kit counts,
  the order it reports under - and the SITREP's per-soldier lines out of the log; the radio's SITREP stays.
- **No spool:** a batch the store doesn't take is lost and counted. Retention starts at seven days.

## What's built and what's left
The store, its sink and `activity` are built, and `[State]` is out of the log (docs/architecture.md, Telemetry).
Designs for what's left are kept under `C:/mc-state/garrison/telemetry-handoff/` until each lands.

The tables split by the shape of the fact, the echelon a column, so "the orders before a soldier went idle" is one
join, not a union:

| Table | Shape | Holds | Step |
|---|---|---|---|
| `order_event` | a row a transition | an order's life - issued, CANTCO and why, stalled, resumed, interrupted, done, taken off, superseded - with ids minted where issued (`OP-n`, `T-n`, `F-n`, `S-n`) and the order above it | 1 |
| `decision` | point | what an echelon was shown and what it chose, and the orders it issued; `rule` empty until the deciders name the rule that fired | 2 |
| `act` | point | a block dug or placed with its tool, an item taken, crafted or eaten, an attack | 3 |
| `incident` | point | a death and its cause, a contact, damage, an alert, a disconnect, a fault | 3 |
| `status` | point, every 5 s | each soldier's SITREP status | 3 |

1. `order_event`, the ids and the task register's typed changes: `[Register]`, `[Verify]` and the OPORD lines out.
2. `decision`: `[PL] wakes`, holds and discarding out.
3. `act`, `incident` and `status`: `[Dig]`, `[Place]`, `[Contact]`, `[Casualty]`, `[Alert]`, the disconnect line and
   the SITREP's per-soldier lines out.
4. **The operator's views and queries** (the watch's assertions are backlog/watches.md's): a per-unit, per-minute
   count of orders received (`SummingMergeTree`) for "more than x in y", the operator's three questions and the four
   below as SQL files under `tools/ops/telemetry/`;
   `[Idle]`, `[Errand]`, `[Productivity]` and `[Ledger]` out, the views replacing them.
Each kind's readers - `round-report.sh`, `soldier.sh`, docs/watches/garrison.md, DEVELOPMENT.md, the
`garrison-checker` and `field-tracer` briefs, the simulation tests - move in the commit that takes its line out.
Out of this item: the `[Mission]` lines and a mission's lifecycle, whose id belongs on the register's row
(backlog/authority-and-missions.md); squad task spans in `activity`; naming the rule a decision fired.

## Done when
- `docker compose up -d` brings up the store with its schema; the garrison writes the five tables, and a squad
  simulation writes the same events to its own sink, where a test reads them.
- For a day's run, the queries answer: who died in the past hour and their five minutes before; who was idle in
  the last eight hours and the orders before; who received more than x orders in y over the last z; and per
  soldier, time on each task, blocks an hour, time stuck and where, orders never done and why.
- No fact is both an event and a log line, and the log's size an hour has fallen from 13.1 MB (the 24 hours to
  2026-11-27 22:00Z: the SITREP's per-soldier lines 29% of it, `[Contact]` 9%, `[State]` 8%, `[Register]` 4%).
- The live check after a deploy reads the queries, not the log.
- An hour's partitions drop at the retention.

## Notes
- **Decision waiting:** the retention below seven days, once the views show what's read; whether the log's own seven
  days (DEVELOPMENT.md, the log) come down with it.
- The dawn review (`[AAR]`, `[Scoreboard]`; `app.Scoreboard`, `app.CommandScorecard`) stays computed in the app;
  whether it becomes views is a later question.
- Don't record what the world model holds each tick: too much, and its staleness is a separate study
  (backlog/world-model-stale.md). Recording a soldier's observations for replay is
  backlog/soldier-state-machine.md's.
