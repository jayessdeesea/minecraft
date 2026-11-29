-- One run's orders as issued, in order: who gave what to whom under which order, and what became of each since -
-- its transitions in turn, and how long after it was issued the last came.
SELECT i.ts AS ts, i.level AS level, i.order_id AS order_id, i.parent_id AS parent_id, i.from_unit AS from_unit,
       i.unit AS unit, i.kind AS kind, e.events AS events, e.last_ms AS last_ms
FROM (SELECT ts, level, order_id, parent_id, from_unit, unit, kind FROM force.order_event
      WHERE run = {run:String} AND event = 'issued') AS i
LEFT JOIN (SELECT order_id, arrayMap(x -> x.2, arraySort(x -> x.1, groupArray((ts, event)))) AS events, argMax(age_ms, ts) AS last_ms
           FROM force.order_event
           WHERE run = {run:String} AND event != 'issued'
           GROUP BY order_id) AS e ON i.order_id = e.order_id
ORDER BY ts, order_id
