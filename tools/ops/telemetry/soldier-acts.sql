-- One soldier's acts in a run, by kind, item and the routine that had its hands, the most first: how many, how many
-- items, the tools in hand and the targets struck, and when the first and the last were.
SELECT kind, item, routine, count() AS acts, sum(count) AS items, groupUniqArray(tool) AS tools, groupUniqArray(target) AS targets,
       formatDateTime(min(ts), '%H:%i:%S') AS first, formatDateTime(max(ts), '%H:%i:%S') AS last
FROM force.act
WHERE run = {run:String} AND unit = {unit:String}
GROUP BY kind, item, routine
ORDER BY acts DESC, kind, item, routine
