package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One line of the journal ({@code C:/mc-state/landing/journal.jsonl}), written only by the integrator holding the
 * lock. Every record carries its run's token (I5) and when it was written. Landed is never a record: it is a commit on
 * main bearing the entry's {@code Landing-Id}, so nothing is written after a push and nothing is guessed back.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = JournalRecord.Attempt.class, name = "Attempt"),
        @JsonSubTypes.Type(value = JournalRecord.Verified.class, name = "Verified"),
        @JsonSubTypes.Type(value = JournalRecord.Failed.class, name = "Failed"),
        @JsonSubTypes.Type(value = JournalRecord.Bounced.class, name = "Bounced"),
        @JsonSubTypes.Type(value = JournalRecord.Withdrawn.class, name = "Withdrawn"),
        @JsonSubTypes.Type(value = JournalRecord.Fault.class, name = "Fault"),
        @JsonSubTypes.Type(value = JournalRecord.Halted.class, name = "Halted"),
        @JsonSubTypes.Type(value = JournalRecord.Resumed.class, name = "Resumed"),
        @JsonSubTypes.Type(value = JournalRecord.SeenMain.class, name = "SeenMain"),
        @JsonSubTypes.Type(value = JournalRecord.Adopted.class, name = "Adopted"),
        @JsonSubTypes.Type(value = JournalRecord.Cutover.class, name = "Cutover"),
        @JsonSubTypes.Type(value = JournalRecord.Batch.class, name = "Batch"),
        @JsonSubTypes.Type(value = JournalRecord.Probe.class, name = "Probe"),
        @JsonSubTypes.Type(value = JournalRecord.Probed.class, name = "Probed"),
        @JsonSubTypes.Type(value = JournalRecord.Held.class, name = "Held"),
        @JsonSubTypes.Type(value = JournalRecord.Flake.class, name = "Flake")})
public sealed interface JournalRecord {

    RunToken run();

    Instant at();

    /** The entry the record is about; none for one about main or the integrator. */
    default Optional<EntryId> entry() {
        return Optional.empty();
    }

    /** The batch the record names; none for one about no batch, and for every record written before batches. */
    default Optional<BatchId> inBatch() {
        return Optional.empty();
    }

    /** Whether it settles its entry - Failed, Bounced, Withdrawn: at most one an entry (I4). */
    default boolean settles() {
        return false;
    }

    /**
     * A settle record's request's {@code Backlog-Item} values, in its message's order, read before its refs go; none
     * for a record that settles nothing, and for every settle record written before they were kept.
     */
    default List<String> items() {
        return List.of();
    }

    /**
     * Step 5: candidate {@code candidate}, built on {@code parent}, about to be verified. In {@code batch}, one a member,
     * its parent the member before it or the batch's base; with none - null, and no field on the line - a batch of one
     * on main, as every Attempt written before batches is.
     */
    record Attempt(RunToken run, Instant at, EntryId id, Sha candidate, Sha parent,
                   @JsonInclude(JsonInclude.Include.NON_NULL) BatchId batch) implements JournalRecord {
        public Attempt {
            present("Attempt", run, at, id, candidate, parent);
        }

        /** An attempt in no batch: the entry alone on main. */
        public Attempt(RunToken run, Instant at, EntryId id, Sha candidate, Sha parent) {
            this(run, at, id, candidate, parent, null);
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }

        @Override
        public Optional<BatchId> inBatch() {
            return Optional.ofNullable(batch);
        }
    }

    /**
     * Step 7: the candidate verified on {@code parent} - the one commit the integrator may push for the entry. With
     * {@code exempt}, the suite was not run: every path the candidate changes is outside what runs ({@link Exemption}),
     * and {@code exempt} says so; without it - null, and no field on the line - the suite ran and passed. With
     * {@code batch}, a member of that batch; without it, an entry alone. {@code batch} follows {@code exempt} on the
     * line, since the codec's field order is every journal's.
     */
    record Verified(RunToken run, Instant at, EntryId id, Sha candidate, Sha parent,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String exempt,
                    @JsonInclude(JsonInclude.Include.NON_NULL) BatchId batch) implements JournalRecord {
        public Verified {
            present("Verified", run, at, id, candidate, parent);
        }

        /** Verified by the suite. */
        public Verified(RunToken run, Instant at, EntryId id, Sha candidate, Sha parent) {
            this(run, at, id, candidate, parent, null, null);
        }

        /** Verified alone, exempt when {@code exempt} is not null. */
        public Verified(RunToken run, Instant at, EntryId id, Sha candidate, Sha parent, String exempt) {
            this(run, at, id, candidate, parent, exempt, null);
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }

        @Override
        public Optional<BatchId> inBatch() {
            return Optional.ofNullable(batch);
        }
    }

    /**
     * Refused after an attempt. {@code items}, last on the line and only when it names some, its request's
     * {@code Backlog-Item} values ({@link JournalRecord#items}): a line written before them reads as naming none, and
     * writes back as it was.
     */
    record Failed(RunToken run, Instant at, EntryId id, FailReason reason, String detail,
                  @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> items) implements JournalRecord {
        public Failed {
            present("Failed", run, at, id, reason, detail);
            items = listed(items);
        }

        /** Naming no item. */
        public Failed(RunToken run, Instant at, EntryId id, FailReason reason, String detail) {
            this(run, at, id, reason, detail, List.of());
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }

        @Override
        public boolean settles() {
            return true;
        }
    }

    /**
     * Sent back unverified; {@code named} the conflicting files, or the commits at fault; {@code items} as a
     * {@link Failed}'s.
     */
    record Bounced(RunToken run, Instant at, EntryId id, BounceReason reason, List<String> named,
                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> items) implements JournalRecord {
        public Bounced {
            present("Bounced", run, at, id, reason, named);
            named = List.copyOf(named);
            items = listed(items);
        }

        /** Naming no item. */
        public Bounced(RunToken run, Instant at, EntryId id, BounceReason reason, List<String> named) {
            this(run, at, id, reason, named, List.of());
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }

        @Override
        public boolean settles() {
            return true;
        }
    }

    /**
     * Taken back by its author's request ({@code refs/queue-withdraw/<id>}), settled by the integrator; {@code items}
     * as a {@link Failed}'s.
     */
    record Withdrawn(RunToken run, Instant at, EntryId id,
                     @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> items) implements JournalRecord {
        public Withdrawn {
            present("Withdrawn", run, at, id);
            items = listed(items);
        }

        /** Naming no item. */
        public Withdrawn(RunToken run, Instant at, EntryId id) {
            this(run, at, id, List.of());
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }

        @Override
        public boolean settles() {
            return true;
        }
    }

    /**
     * A {@code [Fault]}: its kind says whose it is. A fault inside a step carries its entry, so the halt that bounds
     * the integrator's faults counts every one. A fetch's, and a pass's own git failure's, may be about one or none;
     * an audit's is about the journal
     * and main, never one entry, so it carries none ({@code id} null) - it neither raises I7 about its own record nor
     * keeps a try charged. A fault in a batch of more than one names the batch and no entry, so no member is charged
     * for it; one in a batch of one keeps its entry, so the entry's strikes and tries fold as they did alone.
     */
    record Fault(RunToken run, Instant at, FaultKind kind, EntryId id, String detail,
                 @JsonInclude(JsonInclude.Include.NON_NULL) BatchId batch) implements JournalRecord {
        public Fault {
            present("Fault", run, at, kind, detail);
            if (id == null && batch == null && kind != FaultKind.FETCH_FAILED && kind != FaultKind.AUDIT
                    && kind != FaultKind.REPO) {
                throw new IllegalArgumentException("a " + kind + " fault about no entry and no batch");
            }
            if (id != null && kind == FaultKind.AUDIT) {
                throw new IllegalArgumentException("an AUDIT fault about entry " + id + ": an audit's is about no entry");
            }
            if (batch != null && kind == FaultKind.AUDIT) {
                throw new IllegalArgumentException("an AUDIT fault about batch " + batch + ": an audit's is about no batch");
            }
        }

        /** A fault in no batch. */
        public Fault(RunToken run, Instant at, FaultKind kind, EntryId id, String detail) {
            this(run, at, kind, id, detail, null);
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.ofNullable(id);
        }

        @Override
        public Optional<BatchId> inBatch() {
            return Optional.ofNullable(batch);
        }
    }

    /** The integrator stops attempting until a {@code Resumed} follows: every waiter exits 4. */
    record Halted(RunToken run, Instant at, String reason) implements JournalRecord {
        public Halted {
            present("Halted", run, at, reason);
        }
    }

    /** The operator lifts a halt ({@code landing resume <reason>}); the refusals that halted it count from here again. */
    record Resumed(RunToken run, Instant at, String reason) implements JournalRecord {
        public Resumed {
            present("Resumed", run, at, reason);
        }
    }

    /** Main's tip as a run found it: each an ancestor of the next (I6). */
    record SeenMain(RunToken run, Instant at, Sha sha) implements JournalRecord {
        public SeenMain {
            present("SeenMain", run, at, sha);
        }
    }

    /** An outside commit on main accepted ({@code landing adopt <sha> <reason>}): no longer a fault under I2. */
    record Adopted(RunToken run, Instant at, Sha sha, String reason) implements JournalRecord {
        public Adopted {
            present("Adopted", run, at, sha, reason);
        }
    }

    /**
     * K: from this commit on, every commit of main is the queue's (I1 to I3) and the pre-push hook is installed. K is
     * the journal's last Cutover ({@link Audit#cutover}); the journal is kept whole, so it is never lost to a rotation.
     */
    record Cutover(RunToken run, Instant at, Sha sha) implements JournalRecord {
        public Cutover {
            present("Cutover", run, at, sha);
        }
    }

    /**
     * The stack formed, written once every candidate is built and before any of its Attempts: {@code members} in
     * order, oldest first, the first on {@code base} - main's tip when formed - and each other on the one before it,
     * no entry twice. With {@code alone}, a batch of one formed so because its entry must go alone - an earlier probe
     * with no verdict, two flake batches running, a change to the gate - and the reason; the decisions that read the
     * journal cannot see the tree, so the header says it. Without it - null, and no field on the line - the entry
     * may share a batch.
     */
    record Batch(RunToken run, Instant at, BatchId batch, Sha base, List<Member> members,
                 @JsonInclude(JsonInclude.Include.NON_NULL) String alone) implements JournalRecord {
        public Batch {
            present("Batch", run, at, batch, base, members);
            members = List.copyOf(members);
            if (members.isEmpty()) {
                throw new IllegalArgumentException("a Batch record with no members");
            }
            if (alone != null && members.size() > 1) {
                throw new IllegalArgumentException("a Batch of " + members.size() + " formed alone");
            }
            Sha below = base;
            Set<EntryId> seen = new HashSet<>();
            for (Member m : members) {
                if (!m.parent().equals(below)) {
                    throw new IllegalArgumentException("member " + m.id() + " of batch " + batch + " on " + m.parent()
                            + ", not on " + below);
                }
                if (!seen.add(m.id())) {
                    throw new IllegalArgumentException("entry " + m.id() + " stacked twice in batch " + batch);
                }
                below = m.candidate();
            }
        }

        /** A batch its entries may share. */
        public Batch(RunToken run, Instant at, BatchId batch, Sha base, List<Member> members) {
            this(run, at, batch, base, members, null);
        }

        @Override
        public Optional<BatchId> inBatch() {
            return Optional.of(batch);
        }
    }

    /**
     * A verify of {@code candidate} begun, in the batch last formed: the whole suite, the build alone, or the
     * {@code tests} named - fully qualified classes, at least one, for {@link Scope#TESTS} and none for another scope.
     */
    record Probe(RunToken run, Instant at, Sha candidate, Scope scope, List<String> tests) implements JournalRecord {
        public Probe {
            present("Probe", run, at, candidate, scope, tests);
            tests = List.copyOf(tests);
            if ((scope == Scope.TESTS) == tests.isEmpty()) {
                throw new IllegalArgumentException("a " + scope + " Probe naming " + tests.size() + " tests");
            }
        }
    }

    /**
     * The last Probe's answer: passed, or the test classes that failed, the modules the reactor skipped - a red
     * naming neither failed to build - and the red log's error lines, so a culprit charged in a later run is told why
     * from the journal, not from a log since pruned. A pass names none of them.
     */
    record Probed(RunToken run, Instant at, boolean passed, List<String> failing, List<String> skipped,
                  List<String> errors) implements JournalRecord {
        public Probed {
            present("Probed", run, at, failing, skipped, errors);
            failing = List.copyOf(failing);
            skipped = List.copyOf(skipped);
            errors = List.copyOf(errors);
            if (passed && !(failing.isEmpty() && skipped.isEmpty() && errors.isEmpty())) {
                throw new IllegalArgumentException("a passed Probed naming what failed, was skipped or erred");
            }
        }
    }

    /**
     * Not stacked this time: entry {@code id} merges clean on main but meets the members {@code ahead} of it on the
     * files {@code named}, so it waits for the next batch. It settles nothing and is no try.
     */
    record Held(RunToken run, Instant at, EntryId id, List<String> named, List<EntryId> ahead) implements JournalRecord {
        public Held {
            present("Held", run, at, id, named, ahead);
            named = List.copyOf(named);
            ahead = List.copyOf(ahead);
            if (ahead.isEmpty()) {
                throw new IllegalArgumentException("a Held record naming no member ahead");
            }
        }

        @Override
        public Optional<EntryId> entry() {
            return Optional.of(id);
        }
    }

    /**
     * {@code candidate}, red on the whole suite, passed on the {@code tests} that failed: a flake, in the batch last
     * formed, which is over; its members queue again.
     */
    record Flake(RunToken run, Instant at, Sha candidate, List<String> tests) implements JournalRecord {
        public Flake {
            present("Flake", run, at, candidate, tests);
            tests = List.copyOf(tests);
            if (tests.isEmpty()) {
                throw new IllegalArgumentException("a Flake naming no test");
            }
        }
    }

    /** A settle record's items: none on its line - written before they were kept, or naming none - is none. */
    private static List<String> listed(List<String> items) {
        return items == null ? List.of() : List.copyOf(items);
    }

    private static void present(String record, Object... fields) {
        for (Object field : fields) {
            if (field == null) {
                throw new IllegalArgumentException("a " + record + " record with a field missing");
            }
        }
    }
}
