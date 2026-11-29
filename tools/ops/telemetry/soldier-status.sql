-- One soldier's SITREPs over the last given minutes, newest first: where, its report and order, its health and food,
-- what it's doing and with what in hand, and whether the world model has blocks where it stands.
SELECT formatDateTime(ts, '%H:%i:%S') AS at, run, round(x, 1) AS x, round(y, 1) AS y, round(z, 1) AS z, blocks_known,
       report, order_said, health, food, deaths, weapon, activity, hands, carried
FROM force.status
WHERE unit = {unit:String} AND ts > now64(3) - INTERVAL {minutes:UInt32} MINUTE
ORDER BY ts DESC
LIMIT 60
