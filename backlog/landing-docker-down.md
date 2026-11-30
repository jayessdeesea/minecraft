---
status: proposed
priority: P2
depends-on: [watches]
---

# A red with Docker down is the queue's, not the entry's

## Why
The telemetry assertions' fixture tests (backlog/watches.md, Done when 3) run `clickhouse local` in the store's image
through `docker run`, there being no native ClickHouse on this machine. With Docker Desktop stopped - as on 2026-11-29
from 18:27Z - that class fails loud, its confirm rerun fails the same way, and the queue charges whichever entry it was
verifying, exit 1, for a fault of the machine (operator, 2026-11-29: accept that for now, and write this item).

## Done when
1. A verify red only on a class that names Docker unanswering is the integrator's fault, journaled as such, and charges
   no entry; the queue holds until Docker answers, as it does for its other faults.
2. A red on that class with Docker up - the assertion or its fixture broken - is charged as any red.

## Notes
How the class says Docker didn't answer, and how the integrator reads it, is the design's: a failure message the
integrator matches is prose compared as text (backlog/one-home.md A2); a probe of `docker version` before the verify, or
a marker file the test writes, are the other courses.
