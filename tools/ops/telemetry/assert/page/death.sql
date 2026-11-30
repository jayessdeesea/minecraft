-- PAGE: every death is dug into before anything else - a soldier lost is its kit and its work lost, and the same
-- death again is the same cause unmended. A row a squad (a soldier with none, by its name) and a death's key and
-- killer, over any run: a deploy may lie between two passes.
SELECT if(squad != '', toString(squad), toString(unit)) AS f_unit,
       if(cause = '', toString(what), concat(toString(what), ' by ', cause)) AS f_cause,
       count() AS n, min(ts) AS first_ts, max(ts) AS last_ts,
       map('soldiers', arraySort(groupUniqArray(toString(unit))), 'runs', arraySort(groupUniqArray(toString(run)))) AS evidence
FROM force.incident
WHERE kind = 'death' AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}
GROUP BY f_unit, f_cause
ORDER BY f_unit, f_cause
