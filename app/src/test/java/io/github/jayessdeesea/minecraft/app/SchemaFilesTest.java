package io.github.jayessdeesea.minecraft.app;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaFilesTest {

    private static final SchemaFiles.File DATABASE = SchemaFiles.File.of("V001__database.sql", "CREATE DATABASE IF NOT EXISTS force");
    private static final SchemaFiles.File VERSIONS = SchemaFiles.File.of("V002__schema_version.sql", "CREATE TABLE force.schema_version");
    private static final SchemaFiles.File ACTIVITY = SchemaFiles.File.of("V003__activity.sql", "CREATE TABLE force.activity");

    /** As the store gives a table's create query back: its TTL written as a function. */
    private static String created(String ttl) {
        return "CREATE TABLE force.activity (`ts` DateTime64(3, 'UTC'), `unit` LowCardinality(String)) ENGINE = MergeTree "
                + "PARTITION BY toStartOfHour(ts) ORDER BY (unit, ts) " + ttl
                + "SETTINGS ttl_only_drop_parts = 1, merge_with_ttl_timeout = 3600, index_granularity = 8192";
    }

    @Test
    void aFileIsItsVersionAndItsName() {
        assertEquals(3, ACTIVITY.version());
        assertEquals("activity", ACTIVITY.name());
        assertEquals("CREATE TABLE force.activity", ACTIVITY.sql());
        assertThrows(IllegalArgumentException.class, () -> SchemaFiles.File.of("activity.sql", "x"), "a file with no version");
        assertThrows(IllegalArgumentException.class, () -> SchemaFiles.File.of("V004__two.sql", "SELECT 1; SELECT 2"), "two statements in one file");
    }

    @Test
    void whatsPendingIsWhatsNotAppliedInOrderOfVersion() {
        assertEquals(List.of(DATABASE, VERSIONS, ACTIVITY), SchemaFiles.pending(List.of(ACTIVITY, DATABASE, VERSIONS), Set.of()), "a new store: all, in order");
        assertEquals(List.of(ACTIVITY), SchemaFiles.pending(List.of(ACTIVITY, DATABASE, VERSIONS), Set.of(1, 2)));
        assertEquals(List.of(), SchemaFiles.pending(List.of(ACTIVITY, DATABASE, VERSIONS), Set.of(1, 2, 3)));
        assertThrows(IllegalArgumentException.class, () -> SchemaFiles.pending(List.of(ACTIVITY, SchemaFiles.File.of("V003__other.sql", "x")), Set.of()),
                "two files of one version");
        assertThrows(IllegalStateException.class, () -> SchemaFiles.pending(List.of(DATABASE, VERSIONS), Set.of(1, 2, 3)),
                "a version applied that no file has: the store is ahead of this app");
        IllegalStateException between = assertThrows(IllegalStateException.class, () -> SchemaFiles.pending(List.of(DATABASE, VERSIONS, ACTIVITY), Set.of(1, 3)),
                "a file below the highest applied, not applied itself: never applied late");
        assertTrue(between.getMessage().contains("V2 schema_version"), between.getMessage());
    }

    @Test
    void aTableKeptTheRetentionAlreadyIsLeftAlone() {
        assertEquals(List.of(), SchemaFiles.retentionAlters(Map.of("force.activity", created("TTL toDateTime(ts) + toIntervalDay(7) ")), 7));
        assertEquals(List.of(), SchemaFiles.retentionAlters(Map.of("force.activity", created("TTL toDateTime(ts) + INTERVAL 7 DAY ")), 7));
    }

    @Test
    void aTableKeptAnotherRetentionIsAlteredWithoutRewritingItsParts() {
        assertEquals(List.of("ALTER TABLE force.activity MODIFY TTL toDateTime(ts) + INTERVAL 3 DAY SETTINGS materialize_ttl_after_modify = 0"),
                SchemaFiles.retentionAlters(Map.of("force.activity", created("TTL toDateTime(ts) + toIntervalDay(7) ")), 3));
    }

    @Test
    void aTableWithNoTtlIsAFault() {
        assertThrows(IllegalStateException.class, () -> SchemaFiles.retentionAlters(Map.of("force.activity", created("")), 7));
    }
}
