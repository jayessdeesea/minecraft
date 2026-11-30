-- Taskings and tasks issued in the last given hours with no done, for one unit or every unit ({unit} ''), by how each
-- ended - taken off or superseded, if it was either (the last of them, whatever came after), or open - and why: that
-- event's reason and the last CANTCO's. How many orders, how many of them stalled, the longest age - an ended one's at
-- its end, an open one's at its run's last order event, so a run that has ended shows how long it was held while it
-- ran - and the first issued; the most first. An order is its run and id: ids start again each run. Ties of time are
-- settled by the event's name.
SELECT i.unit AS unit, i.level AS level, i.kind AS kind,
       if(e.ends > 0, tupleElement(e.term, 1), 'open') AS ended, if(e.ends > 0, tupleElement(e.term, 2), '') AS reason,
       e.cantco AS cantco, count() AS orders, countIf(e.stalls > 0) AS stalled,
       max(if(e.ends > 0, tupleElement(e.term, 3), dateDiff('millisecond', i.ts, r.last))) AS longest_ms,
       min(i.ts) AS first_issued
FROM (SELECT run, order_id, unit, level, kind, ts FROM force.order_event
      WHERE event = 'issued' AND level IN ('tasking', 'task') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
        AND ({unit:String} = '' OR unit = {unit:String})) AS i
LEFT JOIN (SELECT run, order_id, countIf(event IN ('taken_off', 'superseded')) AS ends,
                  argMaxIf((event, reason, age_ms), (ts, event), event IN ('taken_off', 'superseded')) AS term,
                  argMaxIf(reason, (ts, event), event = 'cantco') AS cantco, countIf(event = 'stalled') AS stalls,
                  countIf(event = 'done') AS done
           FROM force.order_event
           WHERE event != 'issued' AND level IN ('tasking', 'task') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
           GROUP BY run, order_id) AS e ON i.run = e.run AND i.order_id = e.order_id
INNER JOIN (SELECT run, max(ts) AS last FROM force.order_event
            WHERE ts > now64(3) - INTERVAL {hours:UInt32} HOUR
            GROUP BY run) AS r ON i.run = r.run
WHERE e.done = 0
GROUP BY unit, level, kind, ended, reason, cantco
ORDER BY orders DESC, longest_ms DESC, unit
