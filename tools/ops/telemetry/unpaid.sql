-- The trips that didn't pay over the last given hours - a spell with the hands that walked 40 blocks or more for 3
-- items or fewer (app.ErrandLedger.unpaid) - by soldier and routine: how many, the blocks a trip, and the last one's
-- start, farthest point - the place it walked to, whose distance it paid for - how far out that was, and when; the
-- most trips first. The positions are the detail's JSON as the store gives it back, without a trailing .0: [0,64,0].
SELECT unit, activity AS routine, count() AS trips, round(avg(JSONExtractFloat(detail, 'walked'))) AS blocks_a_trip,
       argMax(JSONExtractRaw(detail, 'from'), ts) AS last_from, argMax(JSONExtractRaw(detail, 'farthest'), ts) AS last_farthest,
       round(argMax(JSONExtractFloat(detail, 'out'), ts)) AS last_out, formatDateTime(max(ts), '%H:%i:%S') AS last
FROM force.activity
WHERE kind = 'hands' AND JSONExtractBool(detail, 'unpaid') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY unit, routine
ORDER BY trips DESC, unit, routine
LIMIT 20
