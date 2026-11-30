-- DIG: a soldier stood still under orders, at work or in contact, or recovering, for 600 s in one spell is stuck - the
-- 2026-11-26 design's "stationary 10 min", ten times the stationary alert's 60 s. stuck.sql's spells and kinds
-- (stood still other than without work, a task of recovering; never a spell with the hands), restated over {since}
-- and {at}: a spell, its run, unit, kind and start, counted once, in the window holding its first such span to end
-- 600 s or more after the spell began - the span that reached it, or the first after it where the spell was without
-- work then. A span with a negative held_ms (the wall clock stepped back) reaches nothing. A spell's earlier spans
-- are read however long before {since}. A row a squad (a soldier with none, by its name) and the kind it reached in.
SELECT f_unit, f_cause, count() AS n, min(reached) AS first_ts, max(reached) AS last_ts,
       map('soldiers', arraySort(groupUniqArray(unit)), 'runs', arraySort(groupUniqArray(run))) AS evidence
FROM (
    SELECT toString(run) AS run, toString(unit) AS unit,
           minIf(ts, from_ts <= ts AND ts >= started + INTERVAL 600 SECOND) AS reached,
           toString(argMinIf(if(squad != '', squad, unit), ts, from_ts <= ts AND ts >= started + INTERVAL 600 SECOND)) AS f_unit,
           argMinIf(concat(toString(kind), ': ', toString(activity)), ts, from_ts <= ts AND ts >= started + INTERVAL 600 SECOND) AS f_cause
    FROM force.activity
    WHERE ((kind = 'still' AND activity != 'without work') OR (kind = 'task' AND activity = 'recovering'))
      AND ts <= {at:DateTime64(3, 'UTC')}
      AND (run, unit, kind, started) IN (
          SELECT run, unit, kind, started FROM force.activity
          WHERE ((kind = 'still' AND activity != 'without work') OR (kind = 'task' AND activity = 'recovering'))
            AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')})
    GROUP BY run, unit, kind, started
    HAVING countIf(from_ts <= ts AND ts >= started + INTERVAL 600 SECOND) > 0
       AND reached > {since:DateTime64(3, 'UTC')}
)
GROUP BY f_unit, f_cause
ORDER BY f_unit, f_cause
