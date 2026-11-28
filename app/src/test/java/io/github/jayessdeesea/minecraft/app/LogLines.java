package io.github.jayessdeesea.minecraft.app;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * The lines one class logs on the thread that opened this, while it is open. A test that reads a line runs what says
 * it on its own thread - the flusher's Runnable by hand, never start(); a line from another test's thread is not
 * caught.
 *
 * <p>It listens on the logger config the class's lines already go through ({@code log4j2-test.xml}'s), never one of
 * its own: a config made for one class takes that class's lines from the test log for the rest of the run. Closed, it
 * leaves that config as it found it.
 */
final class LogLines extends AbstractAppender implements AutoCloseable {

    private final List<String> lines = Collections.synchronizedList(new ArrayList<>());
    private final String of;
    private final LoggerConfig config;
    private final long thread = Thread.currentThread().threadId();

    LogLines(Class<?> of) {
        super("lines-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
        this.of = of.getName();
        this.config = ((LoggerContext) LogManager.getContext(false)).getConfiguration().getLoggerConfig(this.of);
        start();
        config.addAppender(this, null, null);
    }

    @Override
    public void append(LogEvent event) {
        if (event.getLoggerName().equals(of) && event.getThreadId() == thread) {
            lines.add(event.getMessage().getFormattedMessage());
        }
    }

    /** The lines so far that contain {@code text}. */
    List<String> containing(String text) {
        return List.copyOf(lines).stream().filter(l -> l.contains(text)).toList();
    }

    @Override
    public void close() {
        config.removeAppender(getName());
        stop();
    }
}
