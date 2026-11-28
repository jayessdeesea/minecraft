-- Each soldier's time on each activity over the last {hours} hours, longest first, and in how many spells.
SELECT unit, activity, round(sum(held_ms) / 1000) AS seconds, uniqExact(started) AS spells
FROM force.activity
WHERE kind = 'task' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY unit, activity
ORDER BY unit, seconds DESC
