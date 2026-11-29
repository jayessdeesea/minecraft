CREATE TABLE IF NOT EXISTS force.status (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  report_kind LowCardinality(String), report String, order_kind LowCardinality(String), order_said String,
  x Float32, y Float32, z Float32, blocks_known UInt8,
  health Nullable(Float32), food Nullable(Int16), deaths Nullable(Int32), weapon LowCardinality(String),
  kit Map(LowCardinality(String), Int32), carried Map(LowCardinality(String), Int32),
  activity LowCardinality(String), hands LowCardinality(String))
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
