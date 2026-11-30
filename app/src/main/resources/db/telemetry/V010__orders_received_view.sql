CREATE MATERIALIZED VIEW IF NOT EXISTS force.orders_received_view TO force.orders_received AS
SELECT toStartOfMinute(toDateTime(ts, 'UTC')) AS minute, run, unit, squad, level, count() AS n
FROM force.order_event WHERE event = 'issued'
GROUP BY minute, run, unit, squad, level
