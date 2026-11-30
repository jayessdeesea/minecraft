-- Who received more than {more_than} orders in any {minutes} minutes over the last {hours} hours, by unit and level -
-- every level apart (a mission, a task, a FRAGO, a tasking): the most in one window, how many windows were over, the
-- first over and the busiest - each named by its last minute - and the total. A window ends at each minute with an
-- order, within the last hours, and is whole: it reads back {minutes} more. A window is one run's: a run's last minutes
-- and the next run's first are never one. The most over all runs, the most first. {minutes} is 1 or more. Read from
-- orders_received, which counts from when it was made: none before it.
WITH per_minute AS (
  SELECT run, unit, level, minute, sum(n) AS n
  FROM force.orders_received
  WHERE minute > now() - INTERVAL {hours:UInt32} HOUR - INTERVAL {minutes:UInt32} MINUTE
  GROUP BY run, unit, level, minute),
windows AS (
  SELECT unit, level, minute AS ends, n,
         sum(n) OVER (PARTITION BY run, unit, level ORDER BY toRelativeMinuteNum(minute)
                      RANGE BETWEEN {minutes:UInt32} - 1 PRECEDING AND CURRENT ROW) AS orders
  FROM per_minute)
SELECT unit, level, max(orders) AS most, countIf(orders > {more_than:UInt32}) AS windows_over,
       minIf(ends, orders > {more_than:UInt32}) AS first_over, argMax(ends, (orders, -toUInt32(ends))) AS busiest,
       sum(n) AS total
FROM windows
WHERE ends > now() - INTERVAL {hours:UInt32} HOUR
GROUP BY unit, level
HAVING most > {more_than:UInt32}
ORDER BY most DESC, unit, level
