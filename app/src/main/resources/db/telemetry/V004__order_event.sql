CREATE TABLE IF NOT EXISTS force.order_event (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  event LowCardinality(String), level LowCardinality(String), from_unit LowCardinality(String),
  kind LowCardinality(String), parent_id String, reason String, intent String, age_ms Int64,
  params String DEFAULT '{}')
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
