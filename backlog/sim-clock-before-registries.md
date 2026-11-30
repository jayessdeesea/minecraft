---
status: proposed
priority: P3
---

# SimServer sends its clock to a player before the join's registries

## Why
`SimServer` adds a player to its map at connect, so its once-a-second time broadcast can reach a connection before
the 50 ms join has sent its registries; a join landing on a whole second then fails `OverworldClock` ("world clock 0
isn't in the synced registry"). No real server sends time before configuration. `RejoinSimulationTest` stops its
server half a second off the second to keep clear of it; any simulation that rejoins on a whole second meets it.

## Done when
1. A simulation rejoining on a whole second passes; `RejoinSimulationTest`'s half-second offset is dropped.

## Notes
Moving `players.put` into `join()` breaks `SquadSimulationTest.aSoldierWithoutABedHuntsSheepForOne`: scenarios spawn
entities between `start` and the join, sent to the players in the map. A joined flag the broadcast checks, or the
entities sent at join, keeps both. `SimServer.java` is at the 1000-line limit, so the room comes from an extraction.
