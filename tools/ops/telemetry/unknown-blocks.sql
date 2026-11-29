-- The blocks of no known break time met in a run's digs, by description: how many cells, and one of them - what the
-- block tables want.
SELECT cause AS block, count() AS cells, any(concat(toString(x), ',', toString(y), ',', toString(z))) AS one_at,
       formatDateTime(min(ts), '%H:%i:%S') AS first
FROM force.incident
WHERE kind = 'alert' AND what = 'unknown block' AND run = {run:String}
GROUP BY cause
ORDER BY cells DESC
