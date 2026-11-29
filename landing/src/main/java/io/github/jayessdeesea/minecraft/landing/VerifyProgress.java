package io.github.jayessdeesea.minecraft.landing;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The lock holder's word on the verify it is running, for waiters ({@code verify-progress.json}): written at each of
 * the watchdog's looks, there only while a verify runs. A waiter reads this one file - never verify.log, which does not
 * say whose verify it is, nor the history.
 *
 * @param batch     the batch whose probe it is; none in a file an integrator from before batches wrote
 * @param members   the batch's members, oldest first - the entries whose verify it is; such a file's one entry
 * @param candidate the candidate probed
 * @param started   when the verify began
 * @param at        the integrator's last look - over a minute old, it may be gone
 * @param lastGrew  when the log last changed
 * @param logBytes  the log's size then
 * @param stall     the stall limit
 * @param cap       this verify's cap
 * @param maven     where the build is
 * @param estimate  percent done and time left, if a verify has passed
 */
public record VerifyProgress(Optional<BatchId> batch, List<EntryId> members, Sha candidate, Instant started, Instant at,
                             Instant lastGrew, long logBytes, Duration stall, Duration cap, MavenProgress maven,
                             Optional<VerifyEstimate> estimate) {

    public VerifyProgress {
        members = List.copyOf(members);
        if (members.isEmpty()) {
            throw new IllegalArgumentException("the progress of batch " + batch + ", of no members");
        }
    }

    /** Whether entry {@code id} is one of the batch's. */
    public boolean of(EntryId id) {
        return members.contains(id);
    }
}
