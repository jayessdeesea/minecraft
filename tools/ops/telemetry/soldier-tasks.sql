-- One soldier's taskings in a run, by what became of them: put on (issued), stalled, resumed, relieved (stalled or
-- cantco), interrupted, done, taken off and why - how many, first and last, the most first. Its CANTCOs are
-- soldier-cantco.sql's.
SELECT count() AS n, formatDateTime(min(ts), '%H:%i:%S') AS first, formatDateTime(max(ts), '%H:%i:%S') AS last,
       event, kind AS task, reason
FROM force.order_event
WHERE level = 'tasking' AND run = {run:String} AND unit = {unit:String} AND event != 'cantco'
GROUP BY event, kind, reason
ORDER BY n DESC
LIMIT 16
