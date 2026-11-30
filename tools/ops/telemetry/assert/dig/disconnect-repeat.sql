-- DIG: a soldier disconnected a second time in a run, for any reason, is a cause to dig into: one is the network, two
-- is us (disconnects.sql: "a repeat is one to dig into"). Each disconnect in the window that is its soldier's second
-- or later in its run, counted from the run's first whatever the window. A row a squad (a soldier with none, by its
-- name) and the cause, its digits masked so an address or a count makes no new finding.
SELECT if(squad != '', toString(squad), toString(unit)) AS f_unit, replaceRegexpAll(cause, '[0-9]+', '#') AS f_cause,
       count() AS n, min(ts) AS first_ts, max(ts) AS last_ts,
       map('soldiers', arraySort(groupUniqArray(toString(unit))), 'runs', arraySort(groupUniqArray(toString(run))),
           'exceptions', arraySort(groupUniqArray(toString(what)))) AS evidence
FROM (
    SELECT run, unit, squad, what, cause, ts, row_number() OVER (PARTITION BY run, unit ORDER BY ts) AS nth
    FROM force.incident
    WHERE kind = 'disconnect' AND ts <= {at:DateTime64(3, 'UTC')}
      AND run IN (SELECT run FROM force.incident
                  WHERE kind = 'disconnect' AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')})
)
WHERE nth >= 2 AND ts > {since:DateTime64(3, 'UTC')}
GROUP BY f_unit, f_cause
ORDER BY f_unit, f_cause
