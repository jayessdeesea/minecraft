---
status: landed
stream: claude/character-telemetry-infra-0fd8c6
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

## Done when
1. `docker compose up -d` brings up the store with its schema; the garrison writes its tables, and a squad
   simulation writes the same events to its own sink, where a test reads them.
2. For a day's run, the queries answer: who died in the past hour and their five minutes before; who was idle in
   the last eight hours and the orders before; who received more than x orders in y over the last z; and per
   soldier, time on each task, blocks an hour, time stuck and where, orders never done and why.
3. No fact is both an event and a log line, and the log's size an hour has fallen from 13.1 MB (the 24 hours to
   2026-11-27 22:00Z: the SITREP's per-soldier lines 29% of it, `[Contact]` 9%, `[State]` 8%, `[Register]` 4%).
4. The live check after a deploy reads the queries, not the log.
5. An hour's partitions drop at the retention.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| rows a minute per table | `telemetry.sh table-rates run=<run> hours=1` | each table written while the garrison runs; `activity` a span a soldier a minute at least | the first hour after a deploy | a table the code writes missing from it for an hour with soldiers on |
| events lost | the `[Telemetry]` lost and unwritable lines, the dawn review's telemetry faults | none, the store up | each dawn | events lost while the store answers |
| log bytes an hour | the hourly log files' sizes | below 13.1 MB, falling with each step | a day after each step lands | none: a measure, not a revert |

## Proven
1. proven: `TelemetryLiveIT` against a scratch store (schema applied, rows round-tripped, every query run);
   `ActivityEventsSimulationTest`, `FarmMissionSimulationTest`, `DecisionPaceTest` (activity, order_event,
   decision, incident, status and act in a simulation's sink, a death and its five minutes before);
   `PlacementAuditTest`, `FarmDutiesSimulationTest` (digs, places and takes as acts); `orders_received` filled by its
   view under user `force`, `orders-received`'s window frame taking a parameter, `never-done`, and `orders_received`'s
   TTL following the retention, in `TelemetryLiveIT`; `still` and `hands` rows and `prediction` round-tripped there with
   `idle`, `idle-before`, `stuck`, `errands`, `unpaid` and `pace` (each row of `pace` against its own baseline), the
   nested `ASOF LEFT JOIN`s and `sumMap` over a `Map` answering right on 26.8; `StoodStillTest`, `SoldierStateTest`,
   `ErrandLedgerTest`, `LedgerTest`, `PavingRateIT` reading the rows.
2. not proven: the queries over a day's live run - after the next deploy.
3. not proven: the log's size - measured a day after each step lands.
4. not proven: the live check reading the queries - round-report.sh and soldier.sh read them; a live check hasn't.
5. not proven: a partition dropped at the retention - seen at seven days, or with `retention-days` lowered.

## Notes
- backlog/watches.md (its `[Idle]`, `[Errand]` and `[Productivity]` lines and the detectors that take them) and
  backlog/authority-and-missions.md (`[Idle]` as the platoon leader's measure) still read lines now gone: theirs to
  move to `still` and `hands` rows and the `idle`, `stuck`, `errands` and `unpaid` queries.
- Out of this item: the `[Mission]` lines and a mission's lifecycle, whose id belongs on the register's row
  (backlog/authority-and-missions.md); squad task spans in `activity`; naming the rule a decision fired; an act
  confirmed by the server's block or inventory update, so a refused one isn't counted.
- A view whose SELECT fails makes `order_event`'s insert answer an error, though `order_event` keeps its rows: the
  sink counts the view's table's rows lost and sends the other tables. The rate of `still` and `hands` rows is read in
  `table-rates` after the deploy.
- The dawn review (`[AAR]`, `[Scoreboard]`; `app.Scoreboard`, `app.CommandScorecard`) stays computed in the app;
  whether it becomes views is a later question.
- Don't record what the world model holds each tick: too much, and its staleness is a separate study
  (backlog/world-model-stale.md). Recording a soldier's observations for replay is
  backlog/soldier-state-machine.md's.

## Questions
1. The retention below seven days, once the views show what's read; and whether the log's own seven days
   (DEVELOPMENT.md, the log) come down with it. Options: keep seven; three days. Recommendation: keep seven until a
   week of the views shows what's read. `returns-to: design`. `answer:`
2. **What idle is, for "idle in the last eight hours".** Options: (a) stood still past 10 s, `StoodStill`'s two kinds -
   under orders and without work - with time with no tasking a column beside it; (b) no tasking counted as idle too;
   (c) only the 60 s alerts. Recommendation: (a). `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
3. **Still spans carry at work and in contact too,** so time stuck reads from one source; or only the two idle kinds,
   stuck read from the alerts. Recommendation: all four. `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
4. **A hands spell is one row at its end,** not segmented every minute - items moved don't add up across segments -
   amending the spans decision above. Recommendation: yes. `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
5. **Where `[Ledger]`'s facts go.** Options: (a) a seventh table, `prediction`; (b) `act` rows with planned and took in
   detail; (c) left to backlog/simulator-fidelity.md. Recommendation: (a) - an act is an action as sent, these are
   rates. `[Fidelity]` stays a line either way. `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
6. **Orders counted by a materialized view** (counts start at the deploy, and a failing view fails `order_event`'s
   inserts), or no view, the query counting `order_event` itself. Recommendation: the view, as Decided.
   `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
7. **"More than x in y"** over any y-minute window (sliding) or clock-aligned buckets; and orders as `order_event`'s
   alone, or each change of a soldier's order its status shows too. Recommendation: sliding, `order_event` alone.
   `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
8. **PavingRateIT sums every hands spell,** not only the unpaid ones its log regex saw. Recommendation: yes.
   `returns-to: design`. `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)
9. **One home for the list of queries:** it is restated in DEVELOPMENT.md (twice, one stale), the `field-tracer` and
   `garrison-checker` briefs and docs/watches/garrison.md. Proposal: one table in DEVELOPMENT.md, query to question,
   the rest pointing at it; each `.sql` file's head comment its own doc. How far to collapse is the operator's.
   `answer:` "Take the recommendations on questions 2-9" (operator, 2026-11-29)

## History
- 2026-11-27: the operator's words - "these text files are likely not the best way to track this telemetry data";
  "emit the events, not through log4j, and we don't need duplicate events, so the logs get smaller"; "7 days absolute
  max"; "Yes, add status".
- 2026-11-28: landed `cf9382f5` (the store, the sink, `activity`), after two bounces on docs/test-map.md; `6293e874`
  (the operator's orders out of ChainOfCommand, room for the order events); `93612fe7` (`order_event`).
- 2026-11-29: landed `3581fc49` (`decision`); `incident` and `status` submitted - the simulated server now sends a death
  before health 0, as the real one does, so simulations see their deaths.
- 2026-11-29: landed `1eb4c7c7` (`incident`, `status`); `act` submitted, with `table-rates.sql` so the field's first
  row is read by one query.
- 2026-11-29: `act` submission 1 (20261129T053845Z-4af806f8, from `ea135d88`) failed in the `landing` module's tests,
  which it doesn't touch; the module's 779 tests pass on the same tree rebased onto `cdc4c9a7`, and the verify's log was
  overwritten before the test was named. Submitted again unchanged.
- 2026-11-29: `act` landed `3311ef0c` on its second submission; `bot.OffTheLip`'s tries and hold as incidents submitted.
- 2026-11-29: `bot.OffTheLip`'s incidents landed `7e28f66d`. The design for the views, under What's left, waits on
  Questions 2-9.
- 2026-11-29: Questions 2-9 answered: the recommendations. Building C1-C4.
- 2026-11-29: C1 (the orders view, `orders-received`, `never-done`, the sink's per-table refusal, the query table in
  DEVELOPMENT.md) submitted.
- 2026-11-29: C1 landed `0715a494`. C2 (with C0: still spans, `[Idle]` out, `idle`, `idle-before`, `stuck`) submitted.
- 2026-11-29: C2 landed `771b2519`. C3 (hands rows, `[Errand]`/`[Productivity]` out, `errands`, `unpaid`) submitted;
  two edges left as they are: a spell begun in a connection's last second before a sub-second rejoin keeps its
  row, and the dawn review still counts the spells a reconnect drops from the store.
- 2026-11-30: C3 landed `217c6683`. C4 (`prediction`, `[Ledger]` out, `pace`) submitted, the item `landed`: the
  garrison is not yet deployed with C1-C4 (its store at schema 8), so In the field and Proven 2-5 wait on that.
