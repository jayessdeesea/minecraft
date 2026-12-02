-- The timed acts of the last day, by act and routine, the most overrun first: how many, how many confirmed, how many of
-- those overran - confirmed past 1.25 x their expected time, as the app marked them (docs/conventions.md, "An expected
-- time flags; it never finishes") - and their share of the confirmed, how many refused and how many never answered,
-- and the expected and the median ticks taken. A "dig start" is confirmed by its acknowledgement alone, so never
-- refused: a refused start shows as its "dig"'s refusal.
SELECT item AS act, routine, count() AS acts, countIf(answer = 'confirmed') AS confirmed, sum(overrun) AS overruns,
       round(100 * overruns / nullIf(confirmed, 0), 1) AS overrun_pct, countIf(answer = 'refused') AS refused,
       countIf(answer = 'unanswered') AS unanswered, any(expected_ticks) AS expected, quantile(0.5)(ticks) AS median_ticks
FROM force.act
WHERE kind = 'step' AND ts > now64(3) - INTERVAL 1 DAY
GROUP BY act, routine
ORDER BY overrun_pct DESC, acts DESC, act, routine
