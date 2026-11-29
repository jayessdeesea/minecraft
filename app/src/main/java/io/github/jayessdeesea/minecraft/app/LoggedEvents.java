package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The sink of a chain of command built without one - a test's: each event kept ({@link #recorded}) and written as a
 * line of the log, {@code [Event]} and its table and row as JSON ({@link EventRows#line}). A squad simulation's log is
 * its scenario's file, so a failed simulation's events can be read from disk; the garrison's sink is the store's, and
 * its log carries none. An event whose line can't be written is kept, counted ({@link #unwritable}) and said, never
 * thrown into the thread that recorded it.
 */
final class LoggedEvents implements EventSink {

    private static final Logger LOG = LogManager.getLogger(LoggedEvents.class);

    private final RecordedEvents recorded = new RecordedEvents();
    private final String run;

    /** @param run the run its rows say they're of */
    LoggedEvents(String run) {
        this.run = run;
    }

    @Override
    public void accept(ForceEvent event) {
        recorded.accept(event);
        String line;
        try {
            line = EventRows.line(event, run);
        } catch (RuntimeException e) {
            // Counted and said, never thrown into whoever recorded it - a connection's listener, a tick - as the store's sink drops one.
            unwritable.incrementAndGet();
            LOG.error("[Event] unwritable: {}", EventRows.unwritable(event, e), e);
            return;
        }
        LOG.info("[Event] {}", line);
    }

    /** How many events couldn't be written as a line. */
    int unwritable() {
        return unwritable.get();
    }

    private final java.util.concurrent.atomic.AtomicInteger unwritable = new java.util.concurrent.atomic.AtomicInteger();

    /** Every event so far. */
    RecordedEvents recorded() {
        return recorded;
    }
}
