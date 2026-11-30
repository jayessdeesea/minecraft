-- The control, not an assertion: one row always - the build running's status rows in the 5 minutes to {at} and the
-- last of them. With soldiers on, each writes one every 5 s; none means the assertions read nothing live, and no row
-- from them proves nothing.
SELECT count() AS status_rows, max(ts) AS last_ts
FROM force.status
WHERE run = {run:String}
  AND ts > {at:DateTime64(3, 'UTC')} - INTERVAL 5 MINUTE AND ts <= {at:DateTime64(3, 'UTC')}
