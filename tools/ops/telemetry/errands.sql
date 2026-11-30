-- Each routine's spells with a soldier's hands over the last given hours, the most walked first: how many, the blocks
-- and items a spell, how many didn't pay (40 blocks or more for 3 items or fewer: app.ErrandLedger.unpaid), the
-- blocks walked for each item moved, and what its spells used up, by item.
SELECT activity AS routine, count() AS spells, round(avg(JSONExtractFloat(detail, 'walked'))) AS blocks_a_spell,
       round(avg(JSONExtractInt(detail, 'moved')), 1) AS items_a_spell, countIf(JSONExtractBool(detail, 'unpaid')) AS unpaid,
       round(sum(JSONExtractFloat(detail, 'walked')) / greatest(1, sum(JSONExtractInt(detail, 'moved'))), 1) AS blocks_an_item,
       sumMap(JSONExtract(detail, 'used', 'Map(String, Int32)')) AS used
FROM force.activity
WHERE kind = 'hands' AND ts > now64(3) - INTERVAL {hours:UInt32} HOUR
GROUP BY routine
ORDER BY sum(JSONExtractFloat(detail, 'walked')) DESC
