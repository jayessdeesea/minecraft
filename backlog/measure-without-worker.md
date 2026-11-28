---
status: ready
priority: P1
depends-on: []
---

# A mission's measure counts work no order gives

## Why
Two missions stood at their last step all night with their squads on them and nothing to do, because the measure that
says "done" counts cells the squad's work list never holds - two measures of one thing (AGENTS.md, one home for a
fact). Live, field751, 2026-11-28 00:00-05:00Z: "[Outcome] ... no progress in 20 min" at 00:09:52 (the tree farm at
chunk (2,3)) and 00:10:32 (the supply point at chunk (1,2)); status "stalled: nobody has worked at it for 2 min; 4 of 4
stand with nothing to do"; "[Alert] <name> without work" 77-87 times each for Dana, Eli, Fran, Hal and Liam. Bravo's
squad leader gave "FRAGO: move to" over and over (540 lines), never work.

- **The tree farm.** The measure (`TemplateMeasures.trees`, done from `TreeChunk.stage` PRODUCING) wants all 16 trunk
  cells planted: "PLANTED - 15 of 16 trunk cells take a sapling, not planted: [34,64,58, 38,64,50, 46,64,62]". The
  planters' list (`CampTrees.farm` ~72) is built from `plantable(world)`, which leaves out (38,64,50). A dig was
  ordered there ("dig the camp's ground", Hal and Fran at 00:56) and looped against planting ("[Loop] Hal: plant the
  tree farm <-> dig the camp's ground, 8 returns in 5 min"); the cell never became plantable. The other two are walked
  to and fail - "no route from (31, 64, 58) to within 0 of (34, 64, 58)" 126 times, the Forester's "stops planting for
  a while" every 16-32 minutes, the cell barred by `Setbacks` and given back to the same walk (the CANTCO tasking given
  afresh: backlog/cantco-register.md).
- **The supply point.** Done only when `StoresChunk.stocked` (stage GROWN or past); `StoresChunk.stage` (~167-170)
  stays `GROUND` while any of the 256 ground cells at y 63 is neither cobblestone nor solid under solid. The
  "[Mission]" line read "GROUND - to put up: nothing" from 01:08:12 on, the stage `GROUND` throughout. No order paves
  a `StoresChunk` ground cell after its paving step (`TemplateGround` orders a `ChunkFarm`'s and a `TreeChunk`'s
  ground; nothing a `StoresChunk`'s), and the line doesn't name the cell.

## Done when
- Each template's "done" counts only what an order of that template's gives, or every cell it counts has an order:
  a trunk cell that can't take a sapling is made able to or dropped from the count by rule; a supply point's ground
  cell short of its template is ordered like the farms' (the general rule is backlog/renewables.md, "A site made to
  match its template, first").
- The "[Mission]" line names the cells that hold a stage back, as the tree farm's does.
- A squad simulation pins each first, failing for today's reason: a tree chunk with one unplantable and two walled-off
  trunk cells; a supply point with its fixtures up and one ground cell not cobblestone.

## Notes
- Not established: what makes (38,64,50) unplantable or the other two unreachable, and which supply point ground cell
  holds it back - the kept worlds predate the run; a fresh snapshot of x 32..47 z 48..63 and of chunk (1,2) at y 63
  says.
- What counts as done touches shared state (a mission's measure): `designer` first.
