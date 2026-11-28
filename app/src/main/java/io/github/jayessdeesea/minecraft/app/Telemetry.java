package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The force's events' one sink, {@code forceEvents}, by {@code minecraft.telemetry.store}: "clickhouse", the store in
 * compose ({@link ClickHouseSink}), or "none", every event dropped and that said once at the start. Anything else fails
 * the start. The garrison's journal is the chain of command's ({@link ForceJournal}).
 */
@Configuration
public class Telemetry {

    private static final Logger LOG = LogManager.getLogger(Telemetry.class);
    /** How long a send may take, connecting included, before its batch is lost. */
    static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** How long closing waits for the send under way and the last flush, before what's left is counted lost. */
    static final Duration CLOSE_WAIT = Duration.ofSeconds(5);
    /** Where the schema's numbered files are, on the classpath. */
    static final String SCHEMA = "classpath:db/telemetry/V*.sql";
    /** A run started by hand is named by when it started: the UTC instant, ISO 8601's basic form. */
    private static final DateTimeFormatter BASIC = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    @Bean("forceEvents")
    EventSink forceEvents(@Value("${minecraft.telemetry.store}") String store, @Value("${minecraft.telemetry.url}") String url,
                          @Value("${minecraft.telemetry.user}") String user, @Value("${minecraft.telemetry.password}") String password,
                          @Value("${minecraft.telemetry.run}") String run,
                          @Value("${minecraft.telemetry.retention-days}") int retentionDays, @Value("${minecraft.telemetry.flush-millis}") long flushMillis,
                          @Value("${minecraft.telemetry.batch-max}") int batchMax, @Value("${minecraft.telemetry.queue-max}") int queueMax) {
        return sink(store, new ClickHouseSink.Settings(URI.create(url), user, password, run(run, Clockwork.REAL.millis()), retentionDays,
                flushMillis, batchMax, queueMax, TIMEOUT, CLOSE_WAIT), Clockwork.REAL);
    }

    /**
     * The run its rows are of: {@code configured} - deploy.sh's name for it, passed by start-garrison.sh - or, empty,
     * {@code by-hand-} and the instant it started, so each run started by hand is a run of its own.
     */
    static String run(String configured, long startedMillis) {
        return configured.isEmpty() ? "by-hand-" + BASIC.format(Instant.ofEpochMilli(startedMillis)) : configured;
    }

    /** The sink {@code store} names, its flusher started. */
    static EventSink sink(String store, ClickHouseSink.Settings settings, Clockwork clockwork) {
        return switch (store) {
            case "clickhouse" -> {
                ClickHouseSink sink = new ClickHouseSink(settings, schema(), clockwork);
                sink.start();
                yield sink;
            }
            case "none" -> {
                LOG.warn("[Telemetry] minecraft.telemetry.store is none: the force's events are dropped");
                yield event -> {
                };
            }
            default -> throw new IllegalArgumentException("minecraft.telemetry.store is \"" + store + "\": \"clickhouse\" or \"none\"");
        };
    }

    /** The schema's files, as the app's resources hold them. */
    static List<SchemaFiles.File> schema() {
        try {
            List<SchemaFiles.File> files = new ArrayList<>();
            for (Resource file : new PathMatchingResourcePatternResolver().getResources(SCHEMA)) {
                files.add(SchemaFiles.File.of(file.getFilename(), file.getContentAsString(StandardCharsets.UTF_8)));
            }
            if (files.isEmpty()) {
                throw new IllegalStateException("no schema files at " + SCHEMA);
            }
            return files;
        } catch (IOException e) {
            throw new UncheckedIOException("couldn't read the telemetry schema at " + SCHEMA, e);
        }
    }
}
