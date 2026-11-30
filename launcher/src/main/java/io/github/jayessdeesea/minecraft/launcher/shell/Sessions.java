package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.SessionCap;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;

import java.io.PrintStream;
import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The one cap's ledger, sessions.jsonl, read and appended under launch.lock - an OS lock the kernel drops with its
 * holder's process, however it ends - and a session's own end ({@code launch.sh done}).
 */
public final class Sessions {

    private final Places places;
    private final Codec codec;
    private final InstantSource clock;
    private final Duration lockWait;

    public Sessions(Places places, Codec codec, InstantSource clock, Duration lockWait) {
        this.places = places;
        this.codec = codec;
        this.clock = clock;
        this.lockWait = lockWait;
    }

    /** The ledger, every line read as the codec wrote it; a line it didn't write is named with its number. */
    public List<SessionRecord> read() {
        String text = StateFiles.read(places.sessions()).orElse("");
        List<SessionRecord> ledger = new ArrayList<>();
        List<String> lines = text.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            try {
                ledger.add(codec.session(lines.get(i)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(places.sessions() + " line " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        return ledger;
    }

    /** Appended in order, under launch.lock, which the caller holds. */
    void append(List<SessionRecord> records) {
        StateFiles.append(places.sessions(), records.stream().map(codec::line).toList());
    }

    /** {@code done <token> <line>}: 0 with an open session ended, its {@code Ended} appended; 1 with none, said. */
    public int done(String token, String said, PrintStream err) {
        Optional<LaunchLock.Held> lock = LaunchLock.acquire(places.lock(), lockWait);
        if (lock.isEmpty()) {
            err.println("launcher: " + places.lock() + " held by another launch for " + lockWait.toSeconds() + " s: " + token + " not ended");
            return 1;
        }
        try (LaunchLock.Held held = lock.get()) {
            List<SessionRecord> ledger = read();
            if (SessionCap.open(ledger).stream().noneMatch(s -> s.token().equals(token))) {
                err.println("launcher: no open session " + token + " in " + places.sessions() + " - ended already, closed as stale, or never started");
                return 1;
            }
            append(List.of(new Ended(token, clock.instant(), "done", said)));
            return 0;
        }
    }
}
