package io.github.jayessdeesea.minecraft.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The telemetry store's schema: numbered files under {@code db/telemetry/}, one statement each, applied in order and
 * never edited once landed - a change is a new file, as the registers' migrations are. Which are pending, and what
 * brings each table's retention to the one setting, are decided here; the sink does the I/O.
 */
final class SchemaFiles {

    private static final Pattern NAME = Pattern.compile("V(\\d{3})__(\\w+)\\.sql");
    /** A table's TTL as written in its file, or as the store gives its create query back. */
    private static final Pattern TTL = Pattern.compile("TTL (.+?) \\+ (?:INTERVAL (\\d+) DAY|toIntervalDay\\((\\d+)\\))");

    private SchemaFiles() {
    }

    /** One numbered file: {@code V003__activity.sql} is version 3, "activity". */
    record File(int version, String name, String sql) {

        /** The file {@code filename} holding {@code sql}: one statement, a trailing semicolon allowed. */
        static File of(String filename, String sql) {
            Matcher m = NAME.matcher(filename);
            if (!m.matches()) {
                throw new IllegalArgumentException("a schema file is named V<nnn>__<name>.sql, not " + filename);
            }
            String statement = sql.strip();
            statement = statement.endsWith(";") ? statement.substring(0, statement.length() - 1).strip() : statement;
            if (statement.contains(";")) {
                throw new IllegalArgumentException(filename + " holds more than one statement");
            }
            return new File(Integer.parseInt(m.group(1)), m.group(2), statement);
        }
    }

    /**
     * The files not yet applied, in order of version. Two files of one version are a fault; so is a version the store
     * has applied that no file has - the store is ahead of this build - and a file numbered below the highest applied
     * that isn't itself: files are added at the end, never between, so one there was numbered wrong or the store
     * skipped it.
     */
    static List<File> pending(List<File> files, Set<Integer> applied) {
        Set<Integer> versions = new HashSet<>();
        for (File file : files) {
            if (!versions.add(file.version())) {
                throw new IllegalArgumentException("two schema files are version " + file.version());
            }
        }
        if (!versions.containsAll(applied)) {
            Set<Integer> unknown = new HashSet<>(applied);
            unknown.removeAll(versions);
            throw new IllegalStateException("the store has schema versions " + unknown + " that this build has no file for");
        }
        int highest = applied.stream().mapToInt(Integer::intValue).max().orElse(0);
        List<File> pending = files.stream().filter(f -> !applied.contains(f.version())).sorted(Comparator.comparingInt(File::version)).toList();
        for (File file : pending) {
            if (file.version() < highest) {
                throw new IllegalStateException("V" + file.version() + " " + file.name() + " isn't applied, and the store has applied V" + highest
                        + " after it: a file is added at the end, never between");
            }
        }
        return pending;
    }

    /**
     * The ALTERs that bring each table's TTL to {@code days}, from {@code createQueries} - its create query by its
     * qualified name. A table at {@code days} already has none; a table with no TTL is a fault: every table of the
     * store is kept only so long. Each ALTER changes the table's metadata only
     * ({@code materialize_ttl_after_modify = 0}): parts already written drop at the TTL they were written with.
     */
    static List<String> retentionAlters(Map<String, String> createQueries, int days) {
        List<String> alters = new ArrayList<>();
        new TreeMap<>(createQueries).forEach((table, query) -> {
            Matcher m = TTL.matcher(query);
            if (!m.find()) {
                throw new IllegalStateException(table + " has no TTL: " + query);
            }
            int now = Integer.parseInt(m.group(2) != null ? m.group(2) : m.group(3));
            if (now != days) {
                alters.add("ALTER TABLE " + table + " MODIFY TTL " + m.group(1) + " + INTERVAL " + days + " DAY"
                        + " SETTINGS materialize_ttl_after_modify = 0");
            }
        });
        return alters;
    }
}
