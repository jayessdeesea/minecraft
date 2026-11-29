-- A run's disconnects by soldier and the server's reason: how many, first and last - a repeat is one to dig into.
SELECT unit, what AS exception, cause AS reason, count() AS n, formatDateTime(min(ts), '%H:%i:%S') AS first,
       formatDateTime(max(ts), '%H:%i:%S') AS last
FROM force.incident
WHERE kind = 'disconnect' AND run = {run:String}
GROUP BY unit, what, cause
ORDER BY n DESC
