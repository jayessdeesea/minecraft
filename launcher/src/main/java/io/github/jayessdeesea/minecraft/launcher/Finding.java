package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * One fingerprint's record across passes: when it was first seen and in which build - a deploy then is a suspect -
 * when last, how many times in all, and the count a session last dug it at (0: not dug since it was new, or since its
 * session went stale). {@code session} is the token of the last session given it, none before the first;
 * {@code staleRetries} how often a session given it went stale and it was made due again: once at most.
 * {@code restartOfferedAt} is when a brief offered the garrison's restart for it, none until one did; {@code rows} the
 * lines it was last seen with, its key before each - at most {@link #ROWS} - so a brief given it later shows them.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Finding(Fingerprint print, Severity severity, Instant firstSeen, String firstRun, String firstCommit,
                      Instant lastSeen, long count, long dugAtCount, String session, int staleRetries,
                      Instant restartOfferedAt, List<String> rows) {

    public static final int ROWS = 12;

    public Finding {
        rows = rows == null ? List.of() : List.copyOf(rows.subList(0, Math.min(rows.size(), ROWS)));
    }

    /** One never offered a restart, with no rows kept. */
    public Finding(Fingerprint print, Severity severity, Instant firstSeen, String firstRun, String firstCommit,
                   Instant lastSeen, long count, long dugAtCount, String session, int staleRetries) {
        this(print, severity, firstSeen, firstRun, firstCommit, lastSeen, count, dugAtCount, session, staleRetries, null, List.of());
    }

    public Finding dug(long at, String token) {
        return new Finding(print, severity, firstSeen, firstRun, firstCommit, lastSeen, count, at, token, staleRetries, restartOfferedAt, rows);
    }

    public Finding restartOffered(Instant at) {
        return new Finding(print, severity, firstSeen, firstRun, firstCommit, lastSeen, count, dugAtCount, session, staleRetries, at, rows);
    }
}
