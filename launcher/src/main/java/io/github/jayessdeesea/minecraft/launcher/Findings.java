package io.github.jayessdeesea.minecraft.launcher;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The findings across passes, by fingerprint: a fingerprint not seen before is new; one seen again is counted; a PAGE
 * not seen for {@link #EXPIRY_PAGE} is dropped, and new when it returns. A finding is due - wants a session - when it
 * was never dug, or its count has doubled since it was.
 */
public final class Findings {

    public static final Duration EXPIRY_PAGE = Duration.ofHours(4);

    private Findings() {
    }

    /**
     * {@code prior} with this pass's {@code seen} counted in, in the build {@code run}, at {@code at}; each finding seen
     * keeps this pass's lines, its key before each.
     */
    public static List<Finding> fold(List<Finding> prior, List<Seen> seen, Run run, Instant at) {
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
            if (expired(f, at)) {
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

    /** A DIG's expiry is the four-hour set's to set (backlog/watches.md, L2): until then a DIG stands. */
    private static boolean expired(Finding f, Instant at) {
        return f.severity() == Severity.PAGE && !f.lastSeen().isAfter(at.minus(EXPIRY_PAGE));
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
