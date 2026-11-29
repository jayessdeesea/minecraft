-- One soldier's CANTCOs in a run, by task and reason: how many, first and last, the most first.
SELECT count() AS n, formatDateTime(min(ts), '%H:%i:%S') AS first, formatDateTime(max(ts), '%H:%i:%S') AS last,
       kind AS task, reason
FROM force.order_event
WHERE level = 'tasking' AND run = {run:String} AND unit = {unit:String} AND event = 'cantco'
GROUP BY kind, reason
ORDER BY n DESC
LIMIT 10
