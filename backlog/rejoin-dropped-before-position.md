---
status: proposed
priority: P2
---

# A soldier dropped between Play and its first position rejoins with no backoff

## Why
`PlayClientHandler.channelInactive` fails `joined` only before Play, and calls `onDisconnect` only after. A connection
that reaches Play and is dropped before its first Player Position goes to `onDisconnected`, which reconnects at once:
no backoff, no "failed to join" line, `joinAttempts` never cleared, and the `Joins.settle` stage over that join stays
pending (a closure a try). A server that lets soldiers in and drops them before placing them gets a tight reconnect
loop - "a retry changes something" (AGENTS.md) broken through Play rather than before it.

## Done when
1. A row: a join reaching Play, dropped before its first position, is retried with the join backoff and logged as a
   failed join (attempt n), once; today's answer first (immediate reconnect, no line).
2. No pending stage left per such try.

## Notes
Found in review of `backlog/silent-rejoin.md`'s fix (2026-11-29). Likely `Joins.settle` taking the session's
disconnect as a failure of `firstPosition` while it is incomplete - a decision of what `onDisconnected` owns, so the
design comes first.
