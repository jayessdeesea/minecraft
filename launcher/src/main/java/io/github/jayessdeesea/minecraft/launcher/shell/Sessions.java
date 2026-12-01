package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.SessionCap;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Spend;

import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The one cap's ledger, sessions.jsonl, read and appended under launch.lock - an OS lock the kernel drops with its
 * holder's process, however it ends - and what a session asks of it: its spend so far ({@code launch.sh spend}) and its
 * own end ({@code launch.sh done}), with its spend.
 */
public final class Sessions {

    private final Places places;
    private final Codec codec;
    private final InstantSource clock;
    private final Duration lockWait;
    private final Transcripts transcripts;

    public Sessions(Places places, Codec codec, InstantSource clock, Duration lockWait) {
        this.places = places;
        this.codec = codec;
        this.clock = clock;
        this.lockWait = lockWait;
        this.transcripts = new Transcripts(places.projects(), codec);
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

    /** {@code done <token> <line>}: 0 with an open session ended, its {@code Ended} and spend appended; 1 with none, said. */
    public int done(String token, String said, PrintStream err) {
        return open(token, "not ended", err, started -> {
            append(List.of(SessionCap.ended(token, clock.instant(), "done", said, transcripts.reading(started))));
            return 0;
        });
    }

    /**
     * {@code spend <token>}: 0 with the open session's spend printed, {@code go} or {@code stop} against {@link Spend#CAP};
     * 1 when there is no such session or its transcripts can't be read, said - the session then starts no agent.
     */
    public int spend(String token, PrintStream out, PrintStream err) {
        return open(token, "spend not read", err, started -> {
            Spend spend;
            try {
                spend = transcripts.spend(started);
            } catch (IllegalArgumentException | IllegalStateException | UncheckedIOException e) {
                err.println("launcher: " + token + "'s spend not read: " + e.getMessage());
                return 1;
            }
            out.print(spend.line(Spend.CAP) + "\n");
            out.flush();
            return 0;
        });
    }

    /** {@code then} the open session {@code token}, under launch.lock; 1, said, when the lock or the session isn't to be had. */
    private int open(String token, String otherwise, PrintStream err, Function<Started, Integer> then) {
        Optional<LaunchLock.Held> lock = LaunchLock.acquire(places.lock(), lockWait);
        if (lock.isEmpty()) {
            err.println("launcher: " + places.lock() + " held by another launch for " + lockWait.toSeconds() + " s: " + token + " " + otherwise);
            return 1;
        }
        try (LaunchLock.Held held = lock.get()) {
            Optional<Started> open = SessionCap.open(read()).stream().filter(s -> s.token().equals(token)).findFirst();
            if (open.isEmpty()) {
                err.println("launcher: no open session " + token + " in " + places.sessions() + " - ended already, closed as stale, or never started");
                return 1;
            }
            return then.apply(open.get());
        }
    }
}
