-- DIG: a soldier back again and again to the task it just left is churning - a return that makes its eighth, or each
-- eighth more, inside 5 min (bot.ActivityTrack: LOOP_RETURNS 8, LOOP_MILLIS, Change.loops; the [Loop] line). The
-- returns activity-changes.sql and activity-transitions.sql count, restated as the loop: a task span closed by a
-- return, its detail's returns_lately a multiple of 8. A row a squad (a soldier with none, by its name), a loop with
-- fighting on either side apart from one between tasks; the pairs, each its two activities in order, in evidence.
SELECT if(squad != '', toString(squad), toString(unit)) AS f_unit,
       if(activity = 'fighting' OR next = 'fighting', 'loop with fighting', 'loop between tasks') AS f_cause,
       count() AS n, min(ts) AS first_ts, max(ts) AS last_ts,
       map('pairs', arraySort(groupUniqArray(concat(least(toString(activity), toString(next)), ' <-> ', greatest(toString(activity), toString(next))))),
           'soldiers', arraySort(groupUniqArray(toString(unit))), 'runs', arraySort(groupUniqArray(toString(run)))) AS evidence
FROM force.activity
WHERE kind = 'task' AND returned = 1
  AND JSONExtractUInt(detail, 'returns_lately') > 0 AND JSONExtractUInt(detail, 'returns_lately') % 8 = 0
  AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}
GROUP BY f_unit, f_cause
ORDER BY f_unit, f_cause
