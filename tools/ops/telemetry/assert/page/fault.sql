-- PAGE: a guarded task that threw is a fault of ours, and one signature is one cause whatever tasks it struck - a row
-- a signature, across the force and any run. Only the first failure's row counts: an alarm comes once a minute while
-- a fault stands, and counting those would grow the count each pass with nothing new.
SELECT 'force' AS f_unit, cause AS f_cause, count() AS n, min(ts) AS first_ts, max(ts) AS last_ts,
       map('tasks', arraySort(groupUniqArray(toString(what))), 'runs', arraySort(groupUniqArray(toString(run)))) AS evidence
FROM force.incident
WHERE kind = 'fault' AND JSONExtractString(detail, 'phase') = 'failed'
  AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}
GROUP BY f_cause
ORDER BY f_cause
