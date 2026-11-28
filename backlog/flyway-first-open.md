---
status: ready
priority: P2
---

# The registers' migrations run whichever thread opens them first

## Why
When the chat's thread opens the registers before the garrison does, Flyway logs "no migration could be resolved".
It is harmless while there are three migrations; the day a V4 is added, that V4 is skipped. The scheduler's job table
(backlog/chunk-tasks.md) needs a V4, so this is fixed before any V4 lands.

## Done when
- A test opens the registers from the chat's path first, with a V4 present, and V4 is applied.
