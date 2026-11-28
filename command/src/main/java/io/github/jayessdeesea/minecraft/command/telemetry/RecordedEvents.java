package io.github.jayessdeesea.minecraft.command.telemetry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Every event given it, in order, kept in memory: a test's sink, each test its own. Safe from any thread. */
public final class RecordedEvents implements EventSink {

    private final List<ForceEvent> events = new ArrayList<>();

    @Override
    public synchronized void accept(ForceEvent event) {
        events.add(Objects.requireNonNull(event, "event"));
    }

    /** Every event so far, in the order given. */
    public synchronized List<ForceEvent> all() {
        return List.copyOf(events);
    }

    /** The events so far of one kind, in the order given. */
    public <T extends ForceEvent> List<T> of(Class<T> type) {
        return all().stream().filter(type::isInstance).map(type::cast).toList();
    }
}
