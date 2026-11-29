-- A run's alerts by kind and unit - stood still, without work, crowded, moving again, room again, an unknown block, a
-- site unreviewed, no way off the lip: how many, first and last, the longest spell; the most first.
SELECT what AS alert, unit, count() AS n, formatDateTime(min(ts), '%H:%i:%S') AS first, formatDateTime(max(ts), '%H:%i:%S') AS last,
       round(max(held_ms) / 1000) AS longest_s, any(cause) AS cause, any(JSONExtractString(detail, 'doing')) AS doing
FROM force.incident
WHERE kind = 'alert' AND run = {run:String}
GROUP BY what, unit
ORDER BY n DESC
LIMIT 40
