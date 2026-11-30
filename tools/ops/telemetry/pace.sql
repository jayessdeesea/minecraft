-- Each kind of act's pace over the last given hours against the squad simulation's (app.Ledger.BASELINES): how many,
-- the quarter, median and three-quarter marks of what each took a unit planned, the rate over all of them, the least
-- and most of the simulation's rates its rows were measured against - two where a build changed it in the window - how
-- many times off it the game ran, each row against its own, and the totals planned and taken. An act planned at
-- nothing measures nothing.
SELECT kind, count() AS n,
       round(quantileExact(0.25)(took / planned), 2) AS q1, round(quantileExact(0.5)(took / planned), 2) AS median,
       round(quantileExact(0.75)(took / planned), 2) AS q3,
       round(sum(took) / sum(planned), 2) AS rate, min(baseline) AS simulation_min, max(baseline) AS simulation_max,
       round(sum(took) / sum(planned * baseline), 2) AS times_off,
       sum(planned) AS sum_planned, sum(took) AS sum_taken
FROM force.prediction
WHERE planned > 0 AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY kind
ORDER BY kind
