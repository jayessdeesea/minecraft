package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.time.Instant;
import java.util.List;

/**
 * One line of the one cap's ledger, sessions.jsonl, shared by every source of sessions: a session started - by which
 * job, at what severity, given what - and its end: {@code done} by its own word, {@code stale} closed by a pass when it
 * gave none in {@link SessionCap#STALE}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SessionRecord.Started.class, name = "Started"),
        @JsonSubTypes.Type(value = SessionRecord.Ended.class, name = "Ended")})
public sealed interface SessionRecord {

    String token();

    Instant at();

    record Started(String token, Instant at, String source, Severity severity, List<Fingerprint> keys)
            implements SessionRecord {
        public Started {
            keys = List.copyOf(keys);
        }
    }

    /** {@code said}: the session's line of what it found, or why a pass closed it. */
    record Ended(String token, Instant at, String how, String said) implements SessionRecord {
    }
}
