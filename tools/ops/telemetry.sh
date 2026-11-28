#!/bin/sh
# Runs one of the force's telemetry queries, tools/ops/telemetry/<name>.sql, against the store compose.yaml brings up
# (ClickHouse's HTTP interface), each param=value given as the query's {param:Type}. Reads only.
# Usage: telemetry.sh <name> [param=value ...]    e.g. telemetry.sh time-on-task hours=8
#        TELEMETRY_URL (default http://127.0.0.1:8123), TELEMETRY_USER and TELEMETRY_PASSWORD (default force) override;
#        TELEMETRY_FORMAT the output's (default PrettyCompactMonoBlock; TabSeparated for a script to read).
D="$(dirname "$0")/telemetry"
Q="$D/$1.sql"
if [ $# -lt 1 ] || [ ! -f "$Q" ]; then
  echo "usage: telemetry.sh <name> [param=value ...]; names: $(ls "$D" | sed 's/\.sql$//' | tr '\n' ' ')" >&2
  exit 2
fi
shift
n=$#
while [ "$n" -gt 0 ]; do
  set -- "$@" --data-urlencode "param_$1"
  shift
  n=$((n - 1))
done
exec curl -sS --fail-with-body -G "${TELEMETRY_URL:-http://127.0.0.1:8123}/" \
  -H "X-ClickHouse-User: ${TELEMETRY_USER:-force}" -H "X-ClickHouse-Key: ${TELEMETRY_PASSWORD:-force}" \
  --data-urlencode "query@$Q" --data-urlencode "default_format=${TELEMETRY_FORMAT:-PrettyCompactMonoBlock}" "$@"
