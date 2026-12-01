package io.github.jayessdeesea.minecraft.launcher;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The findings across passes, by fingerprint: a fingerprint not seen before is new; one seen again is counted; a PAGE
 * dug or given up and not seen for {@link #EXPIRY_PAGE}, or a DIG absent from two answered passes of its query running,
 * is dropped, and new when it returns. A finding is due - wants a session - when it was never dug, or its count has
 * doubled since it was.
 */
public final class Findings {

    public static final Duration EXPIRY_PAGE = Duration.ofHours(4);

    private Findings() {
    }

    /**
     * {@code prior} with this pass's {@code seen} counted in, in the build {@code run}, at {@code at}; each finding seen
     * keeps this pass's lines, its key before each. {@code answered} are the queries this pass had rows of, none or
     * some; {@code read} each query's watermark before this pass; {@code open} the tokens of the sessions open, those
     * gone stale already closed and {@code prior} already {@link #staleClosed}.
     */
    public static List<Finding> fold(List<Finding> prior, List<Seen> seen, Set<String> answered, Map<String, Instant> read,
                                     Set<String> open, Run run, Instant at) {
        Map<Fingerprint, Long> counted = new LinkedHashMap<>();
        Map<Fingerprint, List<String>> lines = new LinkedHashMap<>();
        Map<Fingerprint, Severity> severity = new LinkedHashMap<>();
        for (Seen s : seen) {
            counted.merge(s.print(), s.n(), Long::sum);
            lines.computeIfAbsent(s.print(), p -> new ArrayList<>()).add(s.key() + " " + s.line());
            severity.putIfAbsent(s.print(), s.severity());
        }
        List<Finding> folded = new ArrayList<>();
        for (Finding f : prior) {
            if (gone(f, counted.containsKey(f.print()), answered, read, open, at)) {
                continue;
            }
            Long again = counted.remove(f.print());
            folded.add(again == null ? f : new Finding(f.print(), f.severity(), f.firstSeen(), f.firstRun(), f.firstCommit(), at,
                    f.count() + again, f.dugAtCount(), f.session(), f.staleRetries(), f.restartOfferedAt(), lines.get(f.print())));
        }
        counted.forEach((print, n) -> folded.add(new Finding(print, severity.get(print), at, run.name(), run.commit(), at, n, 0, null,
                0, null, lines.get(print))));
        return folded;
    }

    /**
     * A PAGE no session has dug stays however long unseen (operator, 2026-12-01) - {@link #due}, or with a session still
     * open - as a death is seen in one pass only, and a hold or a stalled session past the expiry would lose it undug.
     * Not due - dug and not doubled since - and its session no longer open, it was dug by one that ended done, or given
     * up when its retry went stale too: then it is gone once unseen for {@link #EXPIRY_PAGE}. A DIG absent from two
     * answered passes of its query running: its query answered now without it, and already answered once since it was
     * last seen - its watermark before this pass later than that sighting. Counted in answers, not time, so a set run
     * late or the store down drops nothing; a query refused, unanswered or not asked drops nothing, what it would have
     * found unknown.
     */
    private static boolean gone(Finding f, boolean seenNow, Set<String> answered, Map<String, Instant> read, Set<String> open,
                                Instant at) {
        return switch (f.severity()) {
            case PAGE -> !due(f) && (f.session() == null || !open.contains(f.session()))
                    && !f.lastSeen().isAfter(at.minus(EXPIRY_PAGE));
            case DIG -> {
                Instant before = read.get(f.print().query());
                yield !seenNow && answered.contains(f.print().query()) && before != null && before.isAfter(f.lastSeen());
            }
        };
    }

    public static boolean due(Finding finding) {
        return finding.dugAtCount() == 0 || finding.count() >= 2 * finding.dugAtCount();
    }

    /**
     * {@code findings} once the {@code stale} sessions are closed: each finding a stale session was given, and not given
     * to another since, is due once more - the first time a session given it goes stale, never a third time - and a
     * restart offered the dead session is offered again: whether it ran is unknown, and the spacing since a deploy holds.
     */
    public static List<Finding> staleClosed(List<Finding> findings, List<SessionRecord.Started> stale) {
        return findings.stream().map(f -> {
            boolean given = stale.stream().anyMatch(s -> s.token().equals(f.session()) && s.keys().contains(f.print()));
            return given && f.staleRetries() == 0
                    ? new Finding(f.print(), f.severity(), f.firstSeen(), f.firstRun(), f.firstCommit(), f.lastSeen(), f.count(), 0,
                    f.session(), 1, null, f.rows())
                    : f;
        }).toList();
    }
}
