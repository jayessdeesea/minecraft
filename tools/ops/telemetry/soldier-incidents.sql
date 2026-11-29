-- What befell one soldier in a run, by kind and what: deaths, contacts, damage, alerts, disconnects - how many, first
-- and last, a cause; the most first.
SELECT kind, what, count() AS n, formatDateTime(min(ts), '%H:%i:%S') AS first, formatDateTime(max(ts), '%H:%i:%S') AS last,
       any(cause) AS cause, round(sum(JSONExtractFloat(detail, 'dealt'))) AS dealt
FROM force.incident
WHERE run = {run:String} AND unit = {unit:String}
GROUP BY kind, what
ORDER BY n DESC
LIMIT 20
