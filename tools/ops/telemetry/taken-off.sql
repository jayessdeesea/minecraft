-- One run's taskings taken off unfinished, by soldier and task, most first: how many were churn - taken off within
-- 30 s of being given (command.TaskRegister.CHURN_MILLIS) - and how many were stalled when taken off.
SELECT unit, kind AS task, count() AS taken_off, countIf(age_ms < 30000) AS churned, countIf(reason = 'stalled') AS was_stalled
FROM force.order_event
WHERE event = 'taken_off' AND level = 'tasking' AND run = {run:String}
GROUP BY unit, task
ORDER BY taken_off DESC, unit, task
