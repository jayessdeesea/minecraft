-- Each soldier's blocks an hour over the last given hours: those it dug and placed in each clock hour, at any height,
-- and the routine that had its hands for most of them - newest hour first, the busiest soldier first.
SELECT formatDateTime(toStartOfHour(ts), '%Y-%m-%d %H:00') AS hour, unit, countIf(kind = 'dig') AS dug, countIf(kind = 'place') AS placed,
       topK(1)(routine)[1] AS mostly
FROM force.act
WHERE kind IN ('dig', 'place') AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY hour, unit
ORDER BY hour DESC, dug + placed DESC, unit
