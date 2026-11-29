-- Each death in the last given hours and the five minutes before it, a row an event: the soldier's SITREPs (status),
-- its activity's spans, what it did (act) and what befell it (incident) - oldest first, the death itself last.
WITH deaths AS (
  SELECT run, unit, ts AS died, what AS key, cause AS killer
  FROM force.incident
  WHERE kind = 'death' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
),
before AS (
  SELECT run, unit, ts, 'status' AS source,
         concat(report, ' under ', order_said, ' at (', toString(round(x, 1)), ', ', toString(round(y, 1)), ', ', toString(round(z, 1)),
                '), health ', ifNull(toString(health), '?'), ', food ', ifNull(toString(food), '?'), ', ', activity,
                if(hands = '', '', concat(' [', hands, ']'))) AS said
  FROM force.status
  WHERE ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 5 MINUTE
  UNION ALL
  SELECT run, unit, ts, if(ended_by = 'death', 'activity death', 'activity') AS source,
         concat(activity, ' ', ended_by, if(next = '', '', concat(' -> ', next)), ' after ', toString(intDiv(held_ms, 1000)), ' s') AS said
  FROM force.activity
  WHERE kind = 'task' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 5 MINUTE
  UNION ALL
  SELECT run, unit, ts, concat('act ', kind) AS source,
         concat(if(item = '', target, item), if(tool = '', '', concat(' with ', tool)), ' at (', toString(round(x, 1)), ', ',
                toString(round(y, 1)), ', ', toString(round(z, 1)), ') - ', routine) AS said
  FROM force.act
  WHERE ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 5 MINUTE
  UNION ALL
  SELECT run, unit, ts, concat('incident ', kind) AS source,
         concat(what, if(cause = '', '', concat(': ', cause)), ', health ', ifNull(toString(health), '?')) AS said
  FROM force.incident
  WHERE ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 5 MINUTE
)
SELECT d.unit AS unit, formatDateTime(d.died, '%H:%i:%S') AS died, d.key AS key, d.killer AS killer, b.source AS source,
       round(dateDiff('millisecond', b.ts, d.died) / 1000, 1) AS s_before, b.said AS said
FROM deaths AS d
INNER JOIN before AS b ON b.run = d.run AND b.unit = d.unit
-- The span the death closed may be stamped up to a tick after it: a death heard after the tick closed its span is a
-- marker at that span's end. It is let in a second late and sorted at the death.
WHERE b.ts >= d.died - INTERVAL 5 MINUTE
  AND (b.ts <= d.died OR (b.source = 'activity death' AND b.ts <= d.died + INTERVAL 1 SECOND))
ORDER BY d.died, d.unit, least(b.ts, d.died), b.source = 'incident death' -- the death last
