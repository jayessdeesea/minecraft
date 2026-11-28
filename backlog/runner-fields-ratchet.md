---
status: ready
priority: P3
---

# The field ratchet counts fields, not lines inside methods

## Why
`ArchitectureTest.theRunnersStateAndTheLongLinesOnlyShrink` counts `SoldierRunner`'s fields with a pattern anchored
at four spaces whose type's character class also takes spaces, and an exclusion (`notAField`) anchored at exactly
four, so a line indented deeper matches and nothing excludes it. Of the 586 it counts, 253 are inside methods:
`return`s, `continue;` and `break;`, bare assignments (`x = y;`) and locals with no `(` on the line. The
`RUNNER_FIELDS` ratchet (docs/conventions.md, the caps that only come down) partly measures method bodies, so a
change that shortens a method can look like one that removed a field, and the other way round.

## Done when
- Rows: a class with one field and a method holding a local, a `return x;`, an `x = y;`, a `break;` and a
  `continue;` counts one field.
- The cap is re-read once with the fixed count and set to it.
