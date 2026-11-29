-- Orders stalled in the last given hours: a soldier's tasking reporting work while what's left hasn't fallen
-- (command.TaskRegister.VERIFY_MILLIS), or a squad's task its SITREP measures stalled - newest first.
SELECT ts, run, level, squad, unit, kind, order_id, age_ms,
       JSONExtractInt(params, 'not_fallen_ms') AS not_fallen_ms, JSONExtractInt(params, 'left') AS units_left,
       JSONExtractString(params, 'report') AS report, JSONExtractString(params, 'detail') AS detail
FROM force.order_event
WHERE event = 'stalled' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
ORDER BY ts DESC
