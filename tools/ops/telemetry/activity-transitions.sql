-- One run's commonest changes of activity across the force: what was left for what, and how many were returns.
SELECT activity, next, count() AS changes, countIf(returned = 1) AS returns
FROM force.activity
WHERE kind = 'task' AND run = {run:String} AND ended_by = 'change'
GROUP BY activity, next
ORDER BY changes DESC
LIMIT 10
