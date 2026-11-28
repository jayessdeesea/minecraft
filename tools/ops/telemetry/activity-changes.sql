-- One run's changes of activity by soldier, most first, and how many were returns: back within ten seconds to the
-- activity just left (bot.ActivityTrack).
SELECT unit, countIf(ended_by = 'change') AS changes, countIf(returned = 1) AS returns
FROM force.activity
WHERE kind = 'task' AND run = {run:String}
GROUP BY unit
ORDER BY changes DESC, unit
