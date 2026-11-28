-- One run's changes of activity across the force, and how many were returns.
SELECT countIf(ended_by = 'change') AS changes, countIf(returned = 1) AS returns
FROM force.activity
WHERE kind = 'task' AND run = {run:String}
