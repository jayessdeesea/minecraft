package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.time.Instant;
import java.util.List;

/**
 * One line of the one cap's ledger, sessions.jsonl, shared by every source of sessions: a session started - by which
 * job, at what severity, given what, in which Claude Code session - and its end: {@code done} by its own word,
 * {@code stale} closed by a pass when it gave none in {@link SessionCap#STALE}, with its spend then. A field added later
 * is left out of a line while it is empty, so a line written before it still reads back as written.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SessionRecord.Started.class, name = "Started"),
        @JsonSubTypes.Type(value = SessionRecord.Ended.class, name = "Ended")})
public sealed interface SessionRecord {

    String token();

    Instant at();

    /** {@code claudeSession}: the Claude Code session it runs in, whose transcripts hold its spend; empty outside one. */
    record Started(String token, Instant at, String source, Severity severity, List<Fingerprint> keys,
                   @JsonInclude(JsonInclude.Include.NON_EMPTY) String claudeSession) implements SessionRecord {
        public Started {
            keys = List.copyOf(keys);
            claudeSession = claudeSession == null ? "" : claudeSession;
        }
    }

    /**
     * {@code said}: the session's line of what it found, or why a pass closed it; {@code spent}: its spend when it closed,
     * null when its transcripts couldn't be read, {@code said} then saying why.
     */
    record Ended(String token, Instant at, String how, String said, @JsonInclude(JsonInclude.Include.NON_NULL) Long spent)
            implements SessionRecord {
    }
}
