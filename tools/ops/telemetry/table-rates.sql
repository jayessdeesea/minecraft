-- A run's rows in each table the force writes over its last {hours:UInt32} hours, a minute's worth over the span they
-- cover, and the last one. A table with none is no row: one the code writes, missing while soldiers are on, is a
-- stopped producer or sink.
SELECT source AS table_name, count() AS rows,
       round(count() * 60 / greatest(60, dateDiff('second', min(ts), max(ts))), 1) AS per_minute,
       formatDateTime(max(ts), '%H:%i:%S') AS last
FROM (
    SELECT 'activity' AS source, ts FROM force.activity WHERE run = {run:String}
    UNION ALL SELECT 'order_event', ts FROM force.order_event WHERE run = {run:String}
    UNION ALL SELECT 'decision', ts FROM force.decision WHERE run = {run:String}
    UNION ALL SELECT 'incident', ts FROM force.incident WHERE run = {run:String}
    UNION ALL SELECT 'status', ts FROM force.status WHERE run = {run:String}
    UNION ALL SELECT 'act', ts FROM force.act WHERE run = {run:String}
    UNION ALL SELECT 'prediction', ts FROM force.prediction WHERE run = {run:String}
)
WHERE ts >= now() - INTERVAL {hours:UInt32} HOUR
GROUP BY source
ORDER BY source
