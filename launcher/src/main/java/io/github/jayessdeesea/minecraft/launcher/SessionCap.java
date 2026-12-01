package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.Admission.Ruling;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The one cap on sessions, for every source that starts one (the watches, the dispatcher): one at a time but that a PAGE
 * preempts a DIG's lock (operator, 2026-12-01) - a DIG is held while any session is open, a PAGE while a PAGE session
 * is, so at most one DIG and one PAGE are open at once and a death isn't held behind a dig for hours - 30 minutes apart,
 * eight in a rolling day, two of them kept for a PAGE, which skips the spacing but not the count
 * (docs/watches/garrison.md, "The one cap and the session lock"). A session open longer than {@link #STALE} holds
 * nothing: it died, and the caller closes it. The lock is the ledger's open {@code Started}, never a file of its own.
 */
public final class SessionCap {

    /** Under the 30-minute slot, so a run a few seconds early isn't held. */
    public static final Duration SPACING = Duration.ofMinutes(29);
    public static final Duration DAY = Duration.ofHours(24);
    public static final int MOST = 8;
    public static final int RESERVE = 2;
    /** Longer than a session takes, and under the four-hour set's slot. */
    public static final Duration STALE = Duration.ofHours(3);

    private SessionCap() {
    }

    /** The cap's answer for a session at {@code asks} at {@code now}, over {@code ledger} as it stands. */
    public static Admission admit(List<SessionRecord> ledger, Severity asks, Instant now) {
        List<Started> stale = stale(ledger, now);
        List<Started> holding = open(ledger).stream().filter(s -> !stale.contains(s)).toList();
        if (holding.stream().anyMatch(s -> asks == Severity.DIG || s.severity() == Severity.PAGE)) {
            return new Admission(Ruling.HELD, stale);
        }
        List<Started> today = started(ledger).stream().filter(s -> s.at().isAfter(now.minus(DAY))).toList();
        if (today.size() >= MOST) {
            return new Admission(Ruling.CAP, stale);
        }
        if (asks == Severity.DIG && today.size() >= MOST - RESERVE) {
            return new Admission(Ruling.RESERVE, stale);
        }
        if (asks == Severity.DIG && today.stream().anyMatch(s -> s.at().isAfter(now.minus(SPACING)))) {
            return new Admission(Ruling.SPACING, stale);
        }
        return new Admission(Ruling.ALLOW, stale);
    }

    /** The sessions started and not ended, in the ledger's order. */
    public static List<Started> open(List<SessionRecord> ledger) {
        Set<String> ended = ledger.stream().filter(r -> r instanceof Ended).map(SessionRecord::token).collect(Collectors.toSet());
        return started(ledger).stream().filter(s -> !ended.contains(s.token())).toList();
    }

    /** The open sessions started {@link #STALE} or more before {@code now}. */
    public static List<Started> stale(List<SessionRecord> ledger, Instant now) {
        return open(ledger).stream().filter(s -> !s.at().isAfter(now.minus(STALE))).toList();
    }

    /**
     * A session's end, {@code how} it ended and what it {@code said}, with its spend as read - whether it closed at the
     * token cap is the spend's to say, never a third {@code how}, so done and stale stay told apart; a spend not read is
     * said and left null, as a close never waits on a transcript.
     */
    public static Ended ended(String token, Instant at, String how, String said, SpendReading reading) {
        return switch (reading) {
            case SpendReading.Read read -> new Ended(token, at, how, said, read.spend().total());
            case SpendReading.Unread unread -> new Ended(token, at, how, (said.isEmpty() ? "" : said + "; ") + "spend unread: " + unread.why(), null);
        };
    }

    private static List<Started> started(List<SessionRecord> ledger) {
        return ledger.stream().filter(r -> r instanceof Started).map(r -> (Started) r).toList();
    }
}
