---
status: ready
priority: P1
---

# A join that fails is retried and said, however it fails

## Why
A soldier whose join fails is never retried and nothing says so: live (run field752, 2026-11-29) the Minecraft server
went down at 18:27Z, all 16 soldiers logged "disconnected unexpectedly ... - reconnecting", and the garrison then logged
nothing for five hours - after the server was back too - its JVM up, `/clock` answering, no soldier connected. It took a
restart. This breaks "fail loud - per request, never the whole app" and "a retry changes something" (AGENTS.md).

The cause, read in the code (`SoldierRunner.connect`, the join's continuation at ~5946): the retry and its "failed to
join ... trying again" line are an `exceptionally` on `joined.thenAcceptBoth(firstPosition, ...)`. A both-stage settles
only once both futures are complete, and `firstPosition` is completed only by a joined session's first Player Position,
so a join that fails before Play - refused (`MinecraftClient.connect`'s listener, protocol), closed mid-login
(`PlayClientHandler.channelInactive`), the login rejected (its `LoginDisconnectPacket`), or an exception caught before
Play - leaves the stage pending for ever: no retry, no line. The first connect in
`run()` has the same path. `SimServer`'s connector only ever returns a completed join, so no simulation fails one.

## Done when
- A row with today's answer, then flipped: a failed `joined` with `firstPosition` never completed reaches the failure
  handler - the retry scheduled and "failed to join ... (attempt n)" logged.
- A squad simulation whose connector refuses joins from a sim time on, past two backoffs (`REJOIN_FIRST_MILLIS`
  doubling to `REJOIN_MAX_MILLIS`), then accepts: the failures logged with their attempt counts and growing delays,
  and every soldier connected again after.
- Live: a Minecraft server stopped and started under a running garrison - each soldier's failed joins logged, and all
  back without a restart.

## Notes
The failure handler hangs on `joined` itself (or the join's own `whenComplete`), not on the both-stage; the success
path still waits for both. Today's `exceptionally` also catches a throw from `onJoined` inside the both-stage - logged
as a failed join and retried; moved, that throw must still be logged and retried (a row for it), not left to complete
a stage nothing listens to. `onDisconnected`'s javadoc, which says a failed join is retried by `connect`'s
`exceptionally`, is made true by the fix. Only which future the handler hangs on changes - the join count and the
rejoin scheduler are used as today - so no design before the build (CLAUDE.md, "Delegating").
