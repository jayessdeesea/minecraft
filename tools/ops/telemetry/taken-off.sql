-- One run's taskings taken off unfinished, by soldier and task, most first: how many were churn - taken off within
-- 30 s of being given (command.TaskRegister.CHURN_MILLIS) - and how many were stalled or in CANTCO when taken off. A
-- relief is its own row (relieved, soldier-tasks.sql), and a task its gate doesn't hold has no taken-off after it.
SELECT unit, kind AS task, count() AS taken_off, countIf(age_ms < 30000) AS churned, countIf(reason = 'stalled') AS was_stalled,
       countIf(reason = 'cantco') AS was_cantco
FROM force.order_event
WHERE event = 'taken_off' AND level = 'tasking' AND run = {run:String}
GROUP BY unit, task
ORDER BY taken_off DESC, unit, task
