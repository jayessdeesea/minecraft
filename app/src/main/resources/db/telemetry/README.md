# The telemetry store's schema

Each `V<nnn>__<name>.sql` is one statement, applied in order by the app at its first send of a run
(`app.ClickHouseSink`, `app.SchemaFiles`) and recorded in `force.schema_version`. A change is a new file with the next
number; a file is never edited once landed, and none is added below the highest the store has applied.

**Every file is idempotent** - `CREATE ... IF NOT EXISTS`, `ADD COLUMN IF NOT EXISTS` and the like - because applying a
file and recording it are two requests: a file applied and not yet recorded, when the store or the app went down
between them, is applied again at the next run's first send.

Every table names the database `force` (`ClickHouseSink.DATABASE`) and has a TTL, which the app brings to
`minecraft.telemetry.retention-days`.
