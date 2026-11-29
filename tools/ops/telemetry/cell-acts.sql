-- Every act at one cell in the last given hours, oldest first - a dig or placing at the cell, or a blow, meal or take
-- by a soldier standing in it - with what was in hand and under which routine.
SELECT formatDateTime(ts, '%Y-%m-%d %H:%i:%S') AS at, run, unit, squad, kind, item, tool, routine, order_id, detail
FROM force.act
WHERE toInt32(floor(x)) = {x:Int32} AND toInt32(floor(y)) = {y:Int32} AND toInt32(floor(z)) = {z:Int32}
  AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
ORDER BY ts
