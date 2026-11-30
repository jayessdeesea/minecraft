# The watch's assertions

An assertion is a query over the force's telemetry that returns rows only when it fails: no row when its rule holds,
a row a finding when it doesn't. Its rule and the reason for it are its head comment. The watch's pass runs them
(the `launcher` module, through `tools/ops/telemetry.sh`); `app`'s `AssertionFixturesTest` runs each against rows it
must flag and rows it must pass, in a store built from the app's own schema files.

**Severity is where the file is.** A file under `page/` is a PAGE, run at every pass. A file under `dig/` is a DIG,
run with the PAGEs once in four hours, the whole set.

**Parameters.** Every query is given all five, and uses what it needs:

| Name | Type | What |
|---|---|---|
| `run` | `String` | the build running: the name on the last line of runs.log |
| `started` | `DateTime64(3, 'UTC')` | when that run started |
| `since` | `DateTime64(3, 'UTC')` | the window's start, not in it |
| `at` | `DateTime64(3, 'UTC')` | the window's end, in it: the instant the pass reads |
| `soldiers` | `UInt32` | the soldiers `GET /status` listed; 0 when it gave no answer |

No query reads the store's clock - `now()`, `now64()`, `today()`, `yesterday()`, `CURRENT_TIMESTAMP`: time is `at`, so a
fixture gives the same answer whenever it runs, and one pass reads one instant. The window is `(since, at]`. The pass
sets `at` to its own time less 60 s - the sink flushes every 5 s - so no row arrives behind it, and each query's
`since` to that query's own watermark: the `at` of the last pass in which the store answered it, however long ago, or,
never answered, the `since` it was pinned at (below). A query unanswered or refused keeps its watermark, one answered
moves it on, so each row is read by one answered pass of its query - a DIG's window spans the four hours since it last
ran. A query with none yet - a file added later included - reads the window its set last read, never back to the first
pass: a DIG from the last whole set, or 4 hours back, but not before the first pass's start, when none has run; a PAGE
from `live`'s watermark, the last pass the control answered, else the first pass's start - the last pass the passes log
shows reading the whole store, within 7 days, else the run's start - and neither after `at`. One of the pass's set not
answered - refused, unanswered, or not asked once the store stopped answering - keeps the `since` it was, or would have
been, asked with as its watermark.

**A finding's row** has six columns:

| Column | Type | What |
|---|---|---|
| `f_unit` | `String` | who or what the finding is of |
| `f_cause` | `String` | what is wrong, bounded by the code: never a free text that differs each time |
| `n` | `UInt64` | how many times in the window |
| `first_ts`, `last_ts` | `DateTime64(3, 'UTC')` | the first and the last of them |
| `evidence` | `Map(String, Array(String))` | the rest, each array sorted |

`f_unit` and `f_cause` carry `f_` because `unit` and `cause` are columns of the tables, and an alias is resolved before a column.
The assertion's path, `f_unit` and `f_cause` are the finding's fingerprint, so `f_unit` too is bounded: one finding is
one fingerprint however often it is seen, and `n` its count. A row that isn't these six columns is refused like a query
the store refused.

`live.sql` is the control, not an assertion: one row always, `status_rows` and `last_ts` of the build running in the
5 minutes to `at`. A pass is quiet only once it has read rows there.
