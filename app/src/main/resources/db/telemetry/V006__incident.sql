CREATE TABLE IF NOT EXISTS force.incident (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  kind LowCardinality(String), what LowCardinality(String), cause String,
  x Nullable(Float32), y Nullable(Float32), z Nullable(Float32), health Nullable(Float32),
  hostiles Array(LowCardinality(String)), held_ms Int64, detail String DEFAULT '{}')
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
