---
status: landed
priority: P1
stream: silent-rejoin
---

# A join that fails is retried and said, however it fails

## Why
A join that failed before Play never reached its retry, and nothing said so: the failure handler hung on a stage over
the join and its first position, which a failed join never settles. Every Minecraft server outage took a garrison
restart. `Joins.settle` now hangs the failure on the join itself.

## Done when
1. A failed `joined` with `firstPosition` never completed reaches the failure handler once; a throw from `onJoined`
   is still logged and retried; a join with its first position joins once.
2. A squad simulation whose server stops, refusing joins past two backoffs, then starts: the failures logged with
   their attempt counts and growing waits, every soldier connected again after.
3. Live: a Minecraft server stopped and started under a running garrison - each soldier's failed joins logged, and
   all back without a restart.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| Failed joins said | the log, "failed to join" | one line a soldier a refused try while the server is down, attempt n rising, waits 5, 10, 20, 40, 60 s | a server stop of two minutes or more | none logged while the server is down |
| All back | the log, "joined at real spawn" after the server's start | every soldier connected within a minute of the server's start, no garrison restart | the same stop | any soldier not back five minutes after the start |

## Proven
1. proven: `JoinsTest` (`aJoinThatFailsBeforePlayFailsOnce` red on the old both-stage, then green;
   `aJoinedHookThatThrowsFailsOnce`, `aJoinWithItsFirstPositionJoinsOnce`).
2. proven: `RejoinSimulationTest.aSquadWhoseServerStopsAndStartsRejoinsBackingOff` (no "failed to join" line on the
   old code; attempts 1-4 at 5/10/20/40 s and both back after).
3. not proven: the live stop and start, read after the deploy that carries this.

## History
- 2026-11-29: built rows first (behaviour-implementer), reviewed (equivalence-reviewer: no blocking fault); the
  follow-ups it found are `backlog/rejoin-dropped-before-position.md` and `backlog/sim-clock-before-registries.md`.
