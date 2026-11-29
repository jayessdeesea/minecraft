CREATE TABLE IF NOT EXISTS force.decision (
  ts DateTime64(3, 'UTC'), run LowCardinality(String), world_tick Int64, day_tick Int32,
  echelon LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String), order_id String,
  decider LowCardinality(String), trigger String, took_ms Int64, outcome LowCardinality(String),
  rule LowCardinality(String), shown String DEFAULT '{}', chose String DEFAULT '{}', issued Array(String))
ENGINE = MergeTree PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts)
TTL toDateTime(ts) + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
