-- One soldier's activity as last recorded in a run: the last span, what it was doing and what it changed to.
SELECT ts, activity, next, ended_by, round(held_ms / 1000) AS held_s, report, hands
FROM force.activity
WHERE kind = 'task' AND run = {run:String} AND unit = {unit:String}
ORDER BY ts DESC
LIMIT 1
