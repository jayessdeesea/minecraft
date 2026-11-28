-- One soldier's changes of activity in a run, by what it left for what: how many, how many were returns, first and last.
SELECT count() AS changes, countIf(returned = 1) AS returns, formatDateTime(min(ts), '%H:%i:%S') AS first,
       formatDateTime(max(ts), '%H:%i:%S') AS last, concat(activity, ' -> ', next) AS change
FROM force.activity
WHERE kind = 'task' AND run = {run:String} AND unit = {unit:String} AND ended_by = 'change'
GROUP BY activity, next
ORDER BY changes DESC
LIMIT 12
