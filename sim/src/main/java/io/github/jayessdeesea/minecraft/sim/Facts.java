package io.github.jayessdeesea.minecraft.sim;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What the server answers, as tables read from {@code facts/<protocol>/*.csv} beside this class: one value a model is
 * built with, never reached statically, so a test may build its own. Each row names its {@link Source}, so how far a
 * simulation can be trusted is read row by row (backlog/simulator-fidelity.md, item 7). A key twice in a table is an
 * error, not the later row winning.
 */
public record Facts(Map<Integer, Item> items, Map<Dig.Key, Dig> digs, Map<String, Hostile> hostiles,
                    Map<String, Timed> furnace, Map<String, Constant> constants) {

    /** Where a row's numbers come from; a row of several numbers takes its weakest's. */
    public enum Source {
        /** The server jar's generated reports (C:/mc-reference/&lt;version&gt;/generated/reports). */
        REPORT,
        /** The server's code, read decompiled. */
        DECOMPILED,
        /** Measured on the dev server: the garrison's own acts or a range run. */
        MEASURED,
        /** Scaled from what live runs showed, not measured. */
        LIVE_ESTIMATE,
        /** The bot's own estimate: circular as a check on the bot, to be replaced. */
        BOT_ESTIMATE,
        /** Written in by hand, with nothing measured behind it. */
        ESTIMATE
    }

    /** An item: how many a slot holds, uses, and what it does in the main hand (a player's base included). */
    public record Item(int id, String name, int maxStack, int maxDamage, double attackDamage, double attackSpeed,
                       Source source) {
    }

    /**
     * Ticks to break {@code block} holding {@code tool} ("hand" for none), on the ground, before modifiers: vanilla's exact
     * count, ceil(hardness x (30 if the tool harvests it, else 100) / speed); the server accepts a finish from
     * {@code dig_tolerance} of it. A client summing its progress as floats may take a tick more where that quotient is whole.
     */
    public record Dig(String block, String tool, int ticks, Source source) {
        public record Key(String block, String tool) {
        }

        Key key() {
            return new Key(block, tool);
        }
    }

    /** A hostile's persona: blocks a tick, health, how far it follows, its reach, damage and cooldown, where it holds off. */
    public record Hostile(String kind, double speed, double health, double follow, double reach, double damage,
                          int cooldown, double standoff, Source source) {
    }

    /** A furnace's time for {@code what}: a smelt, or a fuel's burn. */
    public record Timed(String what, int ticks, Source source) {
    }

    /** A number of the server's with no table of its own. */
    public record Constant(String name, double value, Source source) {
    }

    /** The facts for protocol {@code protocol}, from this module's resources. A blank cell or a short row is an error. */
    public static Facts read(String protocol) {
        CsvMapper csv = CsvMapper.builder()
                .enable(CsvParser.Feature.EMPTY_STRING_AS_NULL, CsvParser.Feature.FAIL_ON_MISSING_COLUMNS)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .build();
        return new Facts(
                table(csv, protocol, "items", Item.class, Item::id),
                table(csv, protocol, "dig", Dig.class, Dig::key),
                table(csv, protocol, "hostiles", Hostile.class, Hostile::kind),
                table(csv, protocol, "furnace", Timed.class, Timed::what),
                table(csv, protocol, "constants", Constant.class, Constant::name));
    }

    private static <K, R> Map<K, R> table(CsvMapper csv, String protocol, String name, Class<R> row, Function<R, K> key) {
        String path = "facts/" + protocol + "/" + name + ".csv";
        try (InputStream in = Facts.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("no facts table " + path);
            }
            Map<K, R> rows = new LinkedHashMap<>();
            try (MappingIterator<R> read = csv.readerFor(row).with(CsvSchema.emptySchema().withHeader()).readValues(in)) {
                for (R r : (List<R>) read.readAll()) {
                    if (rows.putIfAbsent(key.apply(r), r) != null) {
                        throw new IllegalArgumentException(path + ": " + key.apply(r) + " twice");
                    }
                }
            }
            return Map.copyOf(rows);
        } catch (IOException e) {
            throw new UncheckedIOException(path, e);
        }
    }
}
