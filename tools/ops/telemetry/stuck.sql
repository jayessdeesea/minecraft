-- Time stuck in the last given hours (run '' for every run, unit '' for every soldier): each spell stood still past
-- the pause other than without work - under orders, at work, in contact - and each spell recovering, of at least the
-- given seconds (60, the stationary alert's, app.IdleWatch), the longest first: its kinds and hands, when it began and
-- how long, where it stood at its first span's end, the order it began under, whether it is still going, and the
-- soldier's total of such spells. A spell stood still ends when the soldier moves, rests, or its watch lets it go.
WITH spells AS (
  SELECT run, unit, started, arraySort(groupUniqArray(concat(kind, ': ', activity))) AS kinds, arraySort(groupUniqArrayIf(hands, hands != '')) AS hands,
         round(dateDiff('millisecond', started, max(ts)) / 1000) AS seconds, argMin((x, y, z), ts) AS at, argMin(order_id, ts) AS order_id,
         argMax(ended_by, ts) = 'segment' AS going
  FROM force.activity
  WHERE ((kind = 'still' AND activity != 'without work') OR (kind = 'task' AND activity = 'recovering'))
    AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR AND ({run:String} = '' OR run = {run:String}) AND ({unit:String} = '' OR unit = {unit:String})
  GROUP BY run, unit, started
  HAVING seconds >= {seconds:UInt32}
)
SELECT unit, kinds, hands, formatDateTime(started, '%H:%i:%S') AS began, seconds,
       concat('(', toString(round(at.1, 1)), ', ', toString(round(at.2, 1)), ', ', toString(round(at.3, 1)), ')') AS began_at, order_id, going,
       sum(seconds) OVER (PARTITION BY unit) AS unit_total_s, run
FROM spells
ORDER BY seconds DESC, unit
LIMIT 40
