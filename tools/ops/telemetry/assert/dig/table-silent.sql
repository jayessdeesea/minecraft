-- DIG: with soldiers on, a build that wrote status 30 min or more of the window - its first status row to its last -
-- writes activity, order events, decisions and acts in it too; a table with none of the build's rows is a producer
-- stopped while the sink ran, and every assertion over it reads nothing. table-rates.sql's tables, restated over
-- {since} and {at}; incident is left out, written only on an event. A row a silent table, by its name.
SELECT table_name AS f_unit, 'no rows while the build wrote status' AS f_cause, toUInt64(1) AS n, first_ts, last_ts,
       map('run', [{run:String}]) AS evidence
FROM (
    SELECT min(ts) AS first_ts, max(ts) AS last_ts
    FROM force.status
    WHERE run = {run:String} AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}
    HAVING count() > 0
)
ARRAY JOIN ['act', 'activity', 'decision', 'order_event'] AS table_name,
    [(SELECT count() FROM force.act WHERE run = {run:String} AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}),
     (SELECT count() FROM force.activity WHERE run = {run:String} AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}),
     (SELECT count() FROM force.decision WHERE run = {run:String} AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')}),
     (SELECT count() FROM force.order_event WHERE run = {run:String} AND ts > {since:DateTime64(3, 'UTC')} AND ts <= {at:DateTime64(3, 'UTC')})]
    AS written
WHERE written = 0 AND last_ts >= first_ts + INTERVAL 30 MINUTE AND {soldiers:UInt32} > 0
ORDER BY f_unit
