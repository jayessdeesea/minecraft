-- Who stood idle in the last given hours, by soldier: the seconds stood still past the pause under orders (the
-- soldier's) and without work (the chain of command's), the seconds on no task beside them, and how many spells of
-- idleness - the most idle first (app.StoodStill).
SELECT squad, unit,
  round(sumIf(greatest(held_ms, 0), kind = 'still' AND activity = 'under orders') / 1000) AS under_orders_s,
  round(sumIf(greatest(held_ms, 0), kind = 'still' AND activity = 'without work') / 1000) AS without_work_s,
  round(sumIf(greatest(held_ms, 0), kind = 'task' AND activity = 'no task') / 1000) AS no_task_s,
  uniqExactIf(started, kind = 'still' AND activity IN ('under orders', 'without work')) AS spells
FROM force.activity WHERE kind IN ('still', 'task') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY squad, unit HAVING under_orders_s + without_work_s + no_task_s > 0
ORDER BY under_orders_s + without_work_s DESC, unit
