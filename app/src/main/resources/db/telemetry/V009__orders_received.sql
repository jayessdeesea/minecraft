CREATE TABLE IF NOT EXISTS force.orders_received (
  minute DateTime('UTC'), run LowCardinality(String), unit LowCardinality(String), squad LowCardinality(String),
  level LowCardinality(String), n UInt64)
ENGINE = SummingMergeTree(n) PARTITION BY toStartOfHour(minute) ORDER BY (unit, level, minute, run, squad)
TTL minute + INTERVAL 7 DAY
SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600
