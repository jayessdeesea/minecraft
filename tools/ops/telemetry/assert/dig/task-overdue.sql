-- DIG: a task not completing in its time. Anything stalled - a soldier's tasking reporting work while what's left
-- hasn't fallen (command.TaskRegister), a squad's task its SITREP measures stalled (stalled.sql) - n the orders that
-- stalled in the window, a task's kind from its issued row, however long before. And a tasking open 30 min - no done,
-- taken_off or superseded by then (never-done.sql's ends) - counted once, in the window holding its run's first status
-- row at or after its 30 min, so a run still writing; one whose 30 min ended a window back or more isn't read: of
-- 10,104 taskings ended, p99.9 took 12 min and the most 26. A task is judged by its stalls alone - a standing task has
-- no end - and a FRAGO, with no ends at all, not at all. A row a squad (a soldier with none, by its name), the level
-- and the kind.
SELECT * FROM (
    SELECT if(t.squad != '', t.squad, t.unit) AS f_unit, concat(t.level, if(t.kind = '', '', concat(' ', t.kind)), ' stalled') AS f_cause,
           uniqExact(t.run, t.order_id) AS n, min(t.ts) AS first_ts, max(t.ts) AS last_ts,
           map('orders', arraySort(groupUniqArray(t.order_id)), 'units', arraySort(groupUniqArray(t.unit)),
               'runs', arraySort(groupUniqArray(t.run))) AS evidence
    FROM (SELECT toString(s.run) AS run, s.order_id AS order_id, toString(s.unit) AS unit, toString(s.squad) AS squad,
                 toString(s.level) AS level, s.ts AS ts, if(s.own_kind != '', s.own_kind, i.issued_kind) AS kind
          FROM (SELECT run, order_id, unit, squad, level, toString(kind) AS own_kind, ts FROM force.order_event
                WHERE event = 'stalled' AND level IN ('tasking', 'task')
                  AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}) AS s
          LEFT JOIN (SELECT run, order_id, any(toString(kind)) AS issued_kind FROM force.order_event
                     WHERE event = 'issued' AND level IN ('tasking', 'task') AND ts <= {at:DateTime64(3, 'UTC')}
                       AND (run, order_id) IN (SELECT run, order_id FROM force.order_event
                                               WHERE event = 'stalled' AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')})
                     GROUP BY run, order_id) AS i ON s.run = i.run AND s.order_id = i.order_id) AS t
    GROUP BY f_unit, f_cause
    UNION ALL
    SELECT if(o.squad != '', o.squad, o.unit) AS f_unit, concat('tasking', if(o.kind = '', '', concat(' ', o.kind)), ' open 30 min') AS f_cause,
           count() AS n, min(o.deadline) AS first_ts, max(o.deadline) AS last_ts,
           map('orders', arraySort(groupUniqArray(o.order_id)), 'units', arraySort(groupUniqArray(o.unit)),
               'runs', arraySort(groupUniqArray(toString(o.run)))) AS evidence
    FROM (SELECT run, order_id, toString(argMinIf(unit, ts, event = 'issued')) AS unit, toString(argMinIf(squad, ts, event = 'issued')) AS squad,
                 toString(argMinIf(kind, ts, event = 'issued')) AS kind, countIf(event = 'issued') AS issued,
                 minIf(ts, event = 'issued') + INTERVAL 30 MINUTE AS deadline,
                 groupArrayIf(ts, event IN ('done', 'taken_off', 'superseded')) AS ends
          FROM force.order_event
          WHERE level = 'tasking' AND event IN ('issued', 'done', 'taken_off', 'superseded') AND ts <= {at:DateTime64(3, 'UTC')}
            AND ts > subtractMilliseconds({since:DateTime64(3, 'UTC')},
                                          dateDiff('millisecond', {since:DateTime64(3, 'UTC')}, {at:DateTime64(3, 'UTC')})) - INTERVAL 30 MINUTE
          GROUP BY run, order_id) AS o
    -- each run's last status row in the window, and its last in the window's length before it
    INNER JOIN (SELECT run, maxIf(ts, ts > {since:DateTime64(3, 'UTC')}) AS last, maxIf(ts, ts <= {since:DateTime64(3, 'UTC')}) AS before
                FROM force.status
                WHERE ts <= {at:DateTime64(3, 'UTC')}
                  AND ts > subtractMilliseconds({since:DateTime64(3, 'UTC')},
                                                dateDiff('millisecond', {since:DateTime64(3, 'UTC')}, {at:DateTime64(3, 'UTC')}))
                GROUP BY run) AS r ON o.run = r.run
    WHERE o.issued > 0 AND NOT arrayExists(e -> e <= o.deadline, o.ends)
      AND r.last > {since:DateTime64(3, 'UTC')} AND r.last >= o.deadline
      AND (o.deadline > {since:DateTime64(3, 'UTC')} OR r.before < o.deadline)
    GROUP BY f_unit, f_cause
)
ORDER BY f_unit, f_cause
