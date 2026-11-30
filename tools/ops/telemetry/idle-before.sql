-- Each spell a soldier stood idle - under orders or without work - for at least the given seconds in the last given
-- hours (run '' for every run, unit '' for every soldier), oldest first, with the orders before it: the last tasking
-- issued it before the spell began and who gave it, what became of that tasking since (its events in turn, with their
-- reasons), and the last task or FRAGO issued its squad - the first part of the unit it stood for - before then. A
-- spell's seconds run from its true start to its last idle span's end; it ends when the soldier moves, rests, or its
-- watch lets it go. A stand going from under orders to without work is two spells, the second's first row at least 10 s
-- after the first's last (each watch's pause), so the seconds apply to each. A tasking or squad order is looked for over a day before the hours.
WITH spells AS (
  SELECT run, unit, started, any(squad) AS squad, any(JSONExtractString(detail, 'unit')) AS stood_for,
         splitByChar('/', any(JSONExtractString(detail, 'unit')))[1] AS squad_of, groupUniqArray(activity) AS whose,
         round(dateDiff('millisecond', started, max(ts)) / 1000) AS seconds, argMax(ended_by, ts) = 'segment' AS going
  FROM force.activity
  WHERE kind = 'still' AND activity IN ('under orders', 'without work') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
    AND ({run:String} = '' OR run = {run:String}) AND ({unit:String} = '' OR unit = {unit:String})
  GROUP BY run, unit, started
  HAVING seconds >= {seconds:UInt32}
),
taskings AS (
  SELECT run, unit, ts AS issued, order_id AS tasking, kind AS task, from_unit AS given_by
  FROM force.order_event
  WHERE event = 'issued' AND level = 'tasking' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 1 DAY
),
squad_orders AS (
  SELECT run, unit AS squad_of, ts AS ordered, order_id AS squad_order, level AS squad_level, kind AS squad_kind, from_unit AS ordered_by
  FROM force.order_event
  WHERE event = 'issued' AND level IN ('task', 'frago') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 1 DAY
),
since AS (
  SELECT run, order_id AS tasking, arrayMap(x -> x.2, arraySort(x -> x.1, groupArray((ts, concat(event, if(reason = '', '', concat(': ', reason))))))) AS events
  FROM force.order_event
  WHERE level = 'tasking' AND event != 'issued' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR - INTERVAL 1 DAY
  GROUP BY run, order_id
)
SELECT s.unit AS unit, s.stood_for AS stood_for, formatDateTime(s.started, '%H:%i:%S') AS began, s.whose AS whose, s.seconds AS seconds,
       s.going AS going, t.tasking AS tasking, t.task AS task, t.given_by AS given_by,
       if(t.tasking = '', NULL, round(dateDiff('millisecond', t.issued, s.started) / 1000)) AS tasking_s_before, e.events AS tasking_since,
       o.squad_order AS squad_order, o.squad_level AS squad_level, o.squad_kind AS squad_kind, o.ordered_by AS ordered_by,
       if(o.squad_order = '', NULL, round(dateDiff('millisecond', o.ordered, s.started) / 1000)) AS squad_order_s_before
FROM spells AS s
ASOF LEFT JOIN taskings AS t ON s.run = t.run AND s.unit = t.unit AND s.started >= t.issued
ASOF LEFT JOIN squad_orders AS o ON s.run = o.run AND s.squad_of = o.squad_of AND s.started >= o.ordered
LEFT JOIN since AS e ON s.run = e.run AND t.tasking = e.tasking
ORDER BY s.started, s.unit
