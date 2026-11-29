-- Each death in a run, oldest first: who, when, the server's key and killer, where, and the fall before it if it fell
-- (FlightRecorder: 3 or more blocks from the highest it stood in its last 15 s).
SELECT formatDateTime(ts, '%H:%i:%S') AS at, unit, squad, order_id, what AS key, cause AS killer,
       round(x, 1) AS x, round(y, 1) AS y, round(z, 1) AS z, JSONExtractString(detail, 'hands') AS hands,
       JSONExtractFloat(detail, 'fall', 'height') AS fell, JSONExtractString(detail, 'fall', 'hands') AS fell_with
FROM force.incident
WHERE kind = 'death' AND run = {run:String}
ORDER BY ts
