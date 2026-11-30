package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@code landing state --json [<id>]}'s decisions (backlog/objective-lifecycle.md, 3b): which entries the view holds,
 * where each one's {@code Backlog-Item} values are read from, and each entry's view - so a reader of it, the dispatcher,
 * reads no journal itself.
 */
public final class StateView {

    /** The form's version: a reader refuses one it does not know. */
    public static final int VERSION = 1;

    private StateView() {
    }

    /**
     * Where an entry's {@code Backlog-Item} values are: its request ({@code refs/queue/<id>}) while it is unsettled,
     * main's commit once landed, its settle record once failed, bounced or withdrawn.
     */
    public sealed interface Items {
        record Request(EntryId id) implements Items {
        }

        record OnMain(Sha commit) implements Items {
        }

        record Settled(List<String> items) implements Items {
            public Settled {
                items = List.copyOf(items);
            }
        }
    }

    /**
     * The entries the view holds, oldest first: every one unsettled, and every one submitted within
     * {@link Triage#KEEP_FAILED} of {@code now} - those the journal names, those queued and those landed.
     */
    public static List<EntryId> window(List<JournalRecord> journal, Landings landed, Set<EntryId> queued, Instant now) {
        Set<EntryId> known = new TreeSet<>(queued);
        known.addAll(landed.commits().keySet());
        for (JournalRecord record : journal) {
            record.entry().ifPresent(known::add);
            if (record instanceof JournalRecord.Batch b) {
                b.members().forEach(m -> known.add(m.id()));
            }
        }
        Instant since = now.minus(Triage.KEEP_FAILED);
        return known.stream().filter(id -> !id.submitted().isBefore(since)
                || !Entries.state(id, journal, landed).settled()).toList();
    }

    /** Where entry {@code id}'s items are read ({@link Items}). */
    public static Items itemsFrom(EntryId id, List<JournalRecord> journal, Landings landed) {
        if (Entries.state(id, journal, landed) instanceof EntryState.Landed l) {
            return new Items.OnMain(l.sha());
        }
        return settle(id, journal).<Items>map(r -> new Items.Settled(r.items())).orElse(new Items.Request(id));
    }

    /**
     * Entry {@code id}'s view, {@code items} read from where {@link #itemsFrom} says. Unsettled, it is {@code VERIFYING}
     * while its last batch is open, and {@code QUEUED} once that batch is over ({@link BatchView#over}) or before any.
     * Its candidate and the main it was built on are its last attempt's, the batch's base for every member; landed, its
     * candidate is main's commit; bounced, it has no candidate and was built on the last main seen before the bounce.
     */
    public static QueueView.EntryView entry(EntryId id, List<JournalRecord> journal, Landings landed, List<String> items,
                                            String verify) {
        EntryState state = Entries.state(id, journal, landed);
        Optional<JournalRecord> settle = settle(id, journal);
        Optional<JournalRecord.Attempt> attempt = journal.stream()
                .filter(r -> r instanceof JournalRecord.Attempt a && a.id().equals(id))
                .map(r -> (JournalRecord.Attempt) r).reduce((first, second) -> second);
        Sha candidate = attempt.map(JournalRecord.Attempt::candidate).orElse(null);
        Sha builtOn = attempt.map(a -> base(a, journal)).orElse(null);
        String word;
        String reason = null;
        String detail = null;
        List<String> named = List.of();
        switch (state) {
            case EntryState.Queued q -> word = "QUEUED";
            case EntryState.Verifying v -> word = open(id, journal) ? "VERIFYING" : "QUEUED";
            case EntryState.Landed l -> {
                word = "LANDED";
                candidate = l.sha();
            }
            case EntryState.Failed f -> {
                word = "FAILED";
                reason = f.reason().name();
                detail = ((JournalRecord.Failed) settle.orElseThrow()).detail();
            }
            case EntryState.Bounced b -> {
                word = "BOUNCED";
                reason = b.reason().name();
                named = ((JournalRecord.Bounced) settle.orElseThrow()).named();
                candidate = null;
                builtOn = seenBefore(settle.orElseThrow(), journal).orElse(null);
            }
            case EntryState.Withdrawn w -> word = "WITHDRAWN";
        }
        QueueView.Charge culprit = state instanceof EntryState.Failed f && f.reason() == FailReason.BUILD_FAILED
                ? charge(id, journal, verify).orElse(null) : null;
        return new QueueView.EntryView(id, id.submitted(), word, reason, detail, named, culprit, candidate, builtOn, items);
    }

    /** The view: {@code entries} read at {@code at}, main at {@code main}, and the halt in force, if any. */
    public static QueueView queue(Instant at, Sha main, List<JournalRecord> journal, List<QueueView.EntryView> entries) {
        return new QueueView(VERSION, at, main, Integrator.halted(journal).map(JournalRecord.Halted::reason).orElse(null),
                entries);
    }

    /**
     * The view as JSON, one line: times as {@link Instant#toString} writes them, ids and shas as text, and ASCII alone -
     * anything outside it escaped as {@code \\uXXXX} - so it reads the same whatever the console's code page.
     */
    public static String json(QueueView view) {
        JsonMapper json = JsonMapper.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII)
                .addModule(new SimpleModule("instants").addSerializer(Instant.class, ToStringSerializer.instance)).build();
        try {
            return json.writeValueAsString(view);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the queue's view not written as JSON", e);
        }
    }

    /** The record that settled entry {@code id}, if one did. */
    private static Optional<JournalRecord> settle(EntryId id, List<JournalRecord> journal) {
        return journal.stream().filter(r -> r.settles() && Entries.about(r, id)).findFirst();
    }

    /** The main an attempt was built on: its batch's base, or - in no batch, or one never formed - its parent. */
    private static Sha base(JournalRecord.Attempt attempt, List<JournalRecord> journal) {
        return attempt.inBatch().flatMap(b -> journal.stream()
                .filter(r -> r instanceof JournalRecord.Batch h && h.batch().equals(b))
                .map(r -> ((JournalRecord.Batch) r).base()).findFirst()).orElse(attempt.parent());
    }

    /** Whether entry {@code id}'s last batch is still open: none is over ({@link BatchView#over}). */
    private static boolean open(EntryId id, List<JournalRecord> journal) {
        List<BatchLog> batches = Batches.of(journal);
        for (int i = batches.size() - 1; i >= 0; i--) {
            if (batches.get(i).member(id).isPresent()) {
                return BatchView.over(batches.get(i), i + 1 < batches.size()).isEmpty();
            }
        }
        return false;
    }

    /** The last main seen before {@code record}, in journal order. */
    private static Optional<Sha> seenBefore(JournalRecord record, List<JournalRecord> journal) {
        Sha seen = null;
        for (JournalRecord r : journal) {
            if (r == record) {
                break;
            }
            if (r instanceof JournalRecord.SeenMain s) {
                seen = s.sha();
            }
        }
        return Optional.ofNullable(seen);
    }

    /** Entry {@code id}'s charge: the last batch that charged it, and its reproduction there ({@link BatchView#reproduction}). */
    private static Optional<QueueView.Charge> charge(EntryId id, List<JournalRecord> journal, String verify) {
        QueueView.Charge charge = null;
        for (BatchLog batch : Batches.of(journal)) {
            Optional<Member> culprit = BatchView.culprit(batch).filter(m -> m.id().equals(id));
            if (batch.id().isPresent() && culprit.isPresent()) {
                Optional<BatchView.Reproduction> r = BatchView.reproduction(batch, culprit.get(), verify);
                charge = new QueueView.Charge(batch.id().get(), culprit.get().candidate(),
                        r.map(BatchView.Reproduction::failing).orElse(List.of()),
                        r.map(BatchView.Reproduction::command).orElse(null));
            }
        }
        return Optional.ofNullable(charge);
    }
}
