-- DIG: a squad whose soldiers stood still without work - the chain of command's time, not the soldiers' (app.StoodStill)
-- - 600 soldier-seconds an hour of the window is idle with work open: of 10 minutes an hour, a soldier's in six. idle.sql's
-- without_work_s by squad, restated over {since} and {at}: each span whole, in the window it ends in, so none is lost
-- at a window's edge or counted in two; a span with a negative held_ms (the wall clock stepped back) none. A row a
-- squad (a soldier with none, by its name), n its soldier-seconds.
-- Not yet: a squad on no task while the platoon has work open - the missions open are the registers', not the store's.
SELECT f_unit, 'without work 600 s an hour' AS f_cause, toUInt64(intDiv(ms, 1000)) AS n, first_ts, last_ts, evidence
FROM (
    SELECT if(squad != '', toString(squad), toString(unit)) AS f_unit,
           sum(greatest(toInt64(0), dateDiff('millisecond', from_ts, ts))) AS ms, min(ts) AS first_ts, max(ts) AS last_ts,
           map('soldiers', arraySort(groupUniqArray(toString(unit))), 'runs', arraySort(groupUniqArray(toString(run)))) AS evidence
    FROM force.activity
    WHERE kind = 'still' AND activity = 'without work'
      AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}
    GROUP BY f_unit
)
WHERE ms * 3600 >= 600 * dateDiff('millisecond', {since:DateTime64(3, 'UTC')}, {at:DateTime64(3, 'UTC')})
ORDER BY f_unit
