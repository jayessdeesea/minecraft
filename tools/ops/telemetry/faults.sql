-- A run's faults, a row a phase - failed (its stack is in the log), alarm, recovered - oldest first: the task, its
-- signature, how often it had failed and for how long. The sink's own faults are in the log, not here.
SELECT formatDateTime(ts, '%H:%i:%S') AS at, what AS task, JSONExtractString(detail, 'phase') AS phase,
       JSONExtractInt(detail, 'count') AS failures, round(held_ms / 1000) AS since_s, cause AS signature
FROM force.incident
WHERE kind = 'fault' AND run = {run:String}
ORDER BY ts
