-- PAGE: with soldiers on, each writes a status row every 5 s; none from the build running in the 3 minutes to {at} is
-- the sink or its producer stopped, and every other assertion is then reading nothing. A run younger than 3 minutes
-- is given its time to write. One row, its first_ts the last status row the run wrote (its start if none). Its
-- evidence names the runs whose rows are fresh: a build writing under another name than runs.log's reads as that.
SELECT 'status' AS f_unit, 'no rows from the build running' AS f_cause, toUInt64(1) AS n,
       greatest(last_written, {started:DateTime64(3, 'UTC')}) AS first_ts, {at:DateTime64(3, 'UTC')} AS last_ts,
       map('run', [{run:String}], 'last_status', if(written = 0, emptyArrayString(), [toString(last_written)]),
           'fresh_runs', fresh_runs) AS evidence
FROM (
    SELECT countIf(run = {run:String}) AS written,
           countIf(run = {run:String} AND ts > {at:DateTime64(3, 'UTC')} - INTERVAL 3 MINUTE) AS fresh,
           maxIf(ts, run = {run:String}) AS last_written,
           arraySort(groupUniqArrayIf(toString(run), ts > {at:DateTime64(3, 'UTC')} - INTERVAL 3 MINUTE)) AS fresh_runs
    FROM force.status
    WHERE ts <= {at:DateTime64(3, 'UTC')} AND (run = {run:String} OR ts > {at:DateTime64(3, 'UTC')} - INTERVAL 3 MINUTE)
)
WHERE fresh = 0 AND {soldiers:UInt32} > 0
  AND {started:DateTime64(3, 'UTC')} <= {at:DateTime64(3, 'UTC')} - INTERVAL 3 MINUTE
