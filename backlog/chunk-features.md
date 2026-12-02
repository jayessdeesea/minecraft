---
status: proposed
priority: P2
depends-on: []
---

# The chunk register a row a feature, read by the platoon leader through an interface

## Why
The operator (2026-12-01): the platoon leader tracks what's where - a tree farm at y 64 last maintained at a time, a
stronghold at y 32 under it - and carries work across days and squads: Alpha does half a flatten one day, Bravo
finishes it the next, and a soldier holds nothing but its current order. Today the register's `chunk` table keeps one
row a chunk (`chunk_x`, `chunk_z`, `kind`, `level`, `stage`, `measured_at`): no height, one kind, no time maintained.
And `command.DrillPlatoonLeader` reads no register at all - its state is the camp it's told of; `app.Registers` is a
concrete H2 class, so a platoon leader's test needs a database file.

Decided (operator, 2026-12-01): a row a feature, not a column a kind.

## Done when
1. The table keyed `(chunk_x, chunk_z, section_y, feature)` - `section_y` the 16-block section, `feature` what is
   there (camp, outpost, wheat, trees, supply point, flattened ground, mine head, stronghold, ...) - each row its
   level, stage, `measured_at`, and `maintained_at` (optional). A new feature is a value, not a migration.
2. `ChunkRecord` and its readers moved to the new key; the migration keeps every row of the old table.
3. The platoon leader reads the register through `command.PlatoonRegisters` (or its successor), so its tests run on an
   in-memory register with no H2; `app.Registers` is one implementation.
4. A platoon-leader test: a flatten half done by Alpha (its objective's rows say how far), the garrison restarted,
   Bravo given the rest the next day and finishing it - its soldiers holding only their orders.

## Notes
- Touches what the platoon leader owns: `designer` first.
- The objective table already carries a mission's step across restarts (`ObjectiveBook`); this item gives it the
  ground's state to read beside it.
