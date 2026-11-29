CREATE TABLE IF NOT EXISTS force.act (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  kind LowCardinality(String), item LowCardinality(String), tool LowCardinality(String), target LowCardinality(String),
  count Int32, x Float32, y Float32, z Float32, routine LowCardinality(String), detail String DEFAULT '{}')
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
