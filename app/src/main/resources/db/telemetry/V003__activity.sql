CREATE TABLE IF NOT EXISTS force.activity (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  kind LowCardinality(String), activity LowCardinality(String),
  started DateTime64(3, 'UTC'), from_ts DateTime64(3, 'UTC'), held_ms Int64,
  ended_by LowCardinality(String), next LowCardinality(String), returned UInt8,
  report LowCardinality(String), order_kind LowCardinality(String), hands LowCardinality(String),
  x Float32, y Float32, z Float32, detail String DEFAULT '{}')
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
