package io.github.jayessdeesea.minecraft.objectives;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Which session each item's next stage needs (backlog/objective-lifecycle.md, "The dispatcher's rows"), from the queue,
 * what git says of the items and the starts already made: no model, no clock but {@code now}. Each start is keyed by
 * its event, never by "the" item - a failed or bounced entry's id (one start an entry, however many items it names), a
 * rework's commit, the commit that answered an item's round of Questions - so one event never starts two sessions. An
 * item acts only in the lifecycle form: a {@code stream:}, a Questions entry, or an entry of the queue naming it.
 */
public final class Dispatcher {

    /** A start whose item and stream have not moved this long is said. */
    public static final Duration NOT_MOVED = Duration.ofHours(3);
    /** An in-progress item's stream unmoved this long, with no entry, is said. */
    public static final Duration STALE = Duration.ofHours(48);
    /** Failures a round before the item goes back to design or to the operator: never a third submission. */
    public static final int FAILURES = 2;
    /** Bounces running that are rebased; the next is said. */
    public static final int BOUNCES = 2;

    static final String LANDING = "refs/dispatch/landing/";
    static final String REWORK = "refs/dispatch/rework/";
    static final String ANSWER = "refs/dispatch/answer/";
    private static final String NOTHING_TO_LAND = "NOTHING_TO_LAND";
    /** The one bounce whose {@code named} holds paths: a conflict's files. */
    private static final String CONFLICT = "CONFLICT";

    private Dispatcher() {
    }

    public static Dispatch decide(Queue queue, List<ItemFacts> facts, List<Started> started, Instant now) {
        Map<ItemPath, ItemFacts> items = facts.stream().collect(Collectors.toMap(ItemFacts::path, Function.identity(),
                (a, b) -> {
                    throw new IllegalArgumentException("facts given twice for " + a.path());
                }, LinkedHashMap::new));
        List<Said> said = new ArrayList<>();
        if (queue.halted() != null) {
            said.add(new Said(Saying.HALTED, "queue", "the queue is halted (" + queue.halted() + "): nothing starts"));
        }
        for (ItemFacts f : facts) {
            ItemView v = f.current();
            if (v != null && v.status() == null) {
                said.add(new Said(Saying.ITEM_UNREADABLE, f.path().toString(), f.path() + " can't be read: " + v.unreadable()));
            }
        }
        List<Queue.Entry> entries = queue.entries().stream()
                .sorted(Comparator.comparing(Queue.Entry::submitted).thenComparing(Queue.Entry::id)).toList();
        Map<ItemPath, List<Queue.Entry>> byItem = new LinkedHashMap<>();
        Set<String> notItems = new LinkedHashSet<>();
        for (Queue.Entry e : entries) {
            for (ItemPath p : named(e, notItems)) {
                if (!items.containsKey(p)) {
                    throw new IllegalArgumentException("entry " + e.id() + " names " + p + ", and no facts were given for it");
                }
                byItem.computeIfAbsent(p, k -> new ArrayList<>()).add(e);
            }
        }
        notItems.forEach(value -> said.add(new Said(Saying.ITEM_UNREADABLE, value,
                "an entry's Backlog-Item " + value + " names no item")));
        List<Start> candidates = new ArrayList<>();
        for (Queue.Entry e : entries) {
            if (e.state() == EntryState.FAILED || e.state() == EntryState.BOUNCED || e.state() == EntryState.WITHDRAWN) {
                settled(e, queue.main(), items, byItem, said).ifPresent(candidates::add);
            }
        }
        List<ItemPath> waiting = new ArrayList<>();
        for (ItemFacts f : facts) {
            item(f, queue.main(), byItem.getOrDefault(f.path(), List.of()), now, said, waiting).ifPresent(candidates::add);
        }
        Map<String, Started> made = started.stream().collect(Collectors.toMap(Started::ref, Function.identity(),
                (a, b) -> {
                    throw new IllegalArgumentException("a start made twice: " + a.ref());
                }));
        List<Start> starts = new ArrayList<>();
        for (Start s : candidates) {
            Started before = made.get(s.ref());
            Answer answer = s.kind().returnsTo() ? items.get(s.items().getFirst()).answer() : null;
            if (before == null) {
                starts.add(s);
            } else if (answer != null && (askedSince(answer, before) || reaskedSince(answer, before))) {
                String what = askedSince(answer, before) && reaskedSince(answer, before)
                        ? " set back to needs-decision and its round changed"
                        : askedSince(answer, before) ? " set back to needs-decision"
                        : " holds a new round of Questions written already answered";
                said.add(new Said(Saying.ANSWER_TAKEN_UP, s.ref(), s.items() + what + " since its answer was taken up at "
                        + before.at() + ": a round is asked open"));
            } else if (!now.isBefore(before.at().plus(NOT_MOVED)) && !moved(before, s.items(), items)) {
                said.add(new Said(Saying.NOT_MOVED, s.ref(), s.kind() + " for " + s.items() + " started " + before.at()
                        + ", and neither the item nor its stream has moved since"));
            }
        }
        starts.sort(Comparator.comparing(Start::since).thenComparing(Start::ref));
        Start next = queue.halted() != null ? null : starts.stream()
                .filter(s -> waiting.isEmpty() || s.kind().returnsTo()).findFirst().orElse(null);
        return new Dispatch(starts, next, said, waiting);
    }

    /** The entry's items, each once, in order; a value naming no item is kept aside to be said. */
    private static List<ItemPath> named(Queue.Entry e, Set<String> notItems) {
        Set<ItemPath> paths = new LinkedHashSet<>();
        for (String value : e.items()) {
            Optional<ItemPath> p = ItemPath.parse(value);
            if (p.isPresent()) {
                paths.add(p.get());
            } else {
                notItems.add(value);
            }
        }
        return List.copyOf(paths);
    }

    /**
     * A failed, bounced or withdrawn entry: for each item it is the last entry of, and in progress, a triage by the
     * item's failures this round or a rebase by its bounces running. One start for the entry, its items those not over
     * their cap - each of those said - and its kind the highest count's among them. An item never on main is read at a
     * failed entry's candidate; a bounce has none, so it is said.
     */
    private static Optional<Start> settled(Queue.Entry e, String main, Map<ItemPath, ItemFacts> items,
                                           Map<ItemPath, List<Queue.Entry>> byItem, List<Said> said) {
        List<ItemPath> acting = new ArrayList<>();
        Kind kind = null;
        boolean nothingSaid = false;
        for (ItemPath p : named(e, new LinkedHashSet<>())) {
            List<Queue.Entry> its = byItem.get(p);
            if (its.getLast() != e) {
                continue;
            }
            ItemFacts f = items.get(p);
            if (!f.everOnMain() && e.state() == EntryState.BOUNCED) {
                said.add(new Said(Saying.NEVER_ON_MAIN, p.toString(), "entry " + e.id() + " bounced (" + e.reason()
                        + ") naming " + p + ", never on main: no candidate to read it at"));
                continue;
            }
            ItemView v = e.state() == EntryState.FAILED ? f.current() : f.onMain();
            if (v == null) {
                if (!f.everOnMain() && e.state() == EntryState.FAILED) {
                    said.add(new Said(Saying.ITEM_UNREADABLE, p.toString(), p + " not read at entry " + e.id()
                            + "'s candidate"));
                }
                continue;
            }
            if (v.status() != Status.IN_PROGRESS) {
                continue;
            }
            switch (e.state()) {
                case FAILED -> {
                    if (f.roundStart() != null && e.submitted().isBefore(f.roundStart())) {
                        continue;
                    }
                    long failures = its.stream().filter(x -> x.state() == EntryState.FAILED)
                            .filter(x -> f.roundStart() == null || !x.submitted().isBefore(f.roundStart())).count();
                    if (failures > FAILURES) {
                        said.add(new Said(Saying.OVER_CAP, p.toString(), p + " failed " + failures + " times this round,"
                                + " the last entry " + e.id() + ": over the cap, the operator's"));
                    } else {
                        Kind k = failures == 1 ? Kind.TRIAGE_FIX : Kind.TRIAGE_DIAGNOSE;
                        kind = kind == null || k.ordinal() > kind.ordinal() ? k : kind;
                        acting.add(p);
                    }
                }
                case BOUNCED -> {
                    if (NOTHING_TO_LAND.equals(e.reason())) {
                        if (!nothingSaid) {
                            said.add(new Said(Saying.NOTHING_TO_LAND, e.id(), "entry " + e.id() + " bounced: nothing to"
                                    + " land, the change already on main"));
                            nothingSaid = true;
                        }
                        continue;
                    }
                    List<Queue.Entry> running = running(its);
                    if (running.size() > BOUNCES) {
                        said.add(new Said(Saying.THIRD_BOUNCE, p.toString(), p + " bounced " + running.size()
                                + " times running, the last entry " + e.id() + ": not rebased again"));
                        continue;
                    }
                    Queue.Entry before = running.size() == BOUNCES ? running.get(1) : null;
                    if (before != null && CONFLICT.equals(before.reason()) && CONFLICT.equals(e.reason())) {
                        Set<String> common = new LinkedHashSet<>(before.named());
                        common.retainAll(e.named());
                        if (!common.isEmpty()) {
                            said.add(new Said(Saying.PATH_AT_FAULT, p.toString(), p + "'s last two entries bounced naming "
                                    + String.join(", ", common) + ": that file is the fault, not the entry"));
                        }
                    }
                    kind = kind == null ? Kind.REBASE : kind;
                    acting.add(p);
                }
                case WITHDRAWN -> said.add(new Said(Saying.WITHDRAWN, p.toString(), p + "'s entry " + e.id()
                        + " was withdrawn"));
                default -> throw new IllegalStateException("entry " + e.id() + " is " + e.state() + ", not settled");
            }
        }
        return acting.isEmpty() ? Optional.empty()
                : Optional.of(new Start(LANDING + e.id(), kind, acting, e.submitted(), e, null, main));
    }

    /**
     * The item's bounces running, newest first: its entries back from the last while they bounced, a
     * {@code NOTHING_TO_LAND} passed over - the change was already on main, no fault of the entry's.
     */
    private static List<Queue.Entry> running(List<Queue.Entry> its) {
        List<Queue.Entry> running = new ArrayList<>();
        for (int i = its.size() - 1; i >= 0 && its.get(i).state() == EntryState.BOUNCED; i--) {
            if (!NOTHING_TO_LAND.equals(its.get(i).reason())) {
                running.add(its.get(i));
            }
        }
        return running;
    }

    /**
     * An item on main by its own status: a rework's design; a needs-decision's held question or its answer's
     * {@code returns-to}, keyed by the commit that answered its round, so only a later round is a new event; an
     * in-progress stream gone stale, with no entry of its own queued or verifying; an open question where it holds
     * nothing.
     */
    private static Optional<Start> item(ItemFacts f, String main, List<Queue.Entry> its, Instant now, List<Said> said,
                                        List<ItemPath> waiting) {
        ItemView v = f.onMain();
        if (v == null || v.status() == null) {
            return Optional.empty();
        }
        String p = f.path().toString();
        if (v.status() != Status.NEEDS_DECISION && v.asks()) {
            said.add(new Said(Saying.OPEN_QUESTION, p, p + " is " + v.status().word() + " with an open question: it holds"
                    + " nothing"));
        }
        boolean lifecycle = v.stream() != null || !v.questions().isEmpty() || !its.isEmpty();
        boolean unsettled = its.stream().anyMatch(e -> e.state() == EntryState.QUEUED || e.state() == EntryState.VERIFYING);
        switch (v.status()) {
            case IN_PROGRESS -> {
                if (v.stream() != null && !unsettled && !f.streamExists()) {
                    said.add(new Said(Saying.NO_STREAM_BRANCH, p, p + "'s stream " + v.stream() + " is no branch"));
                } else if (v.stream() != null && !unsettled && !f.streamTipAt().isAfter(now.minus(STALE))) {
                    said.add(new Said(Saying.STALE, p, p + "'s stream " + v.stream() + " unmoved since " + f.streamTipAt()
                            + ", with no entry queued or verifying: stale"));
                }
            }
            case REWORK -> {
                if (lifecycle) {
                    return Optional.of(new Start(REWORK + f.path().slug() + "/" + f.reworkCommit().substring(0, 12),
                            Kind.DESIGN, List.of(f.path()), f.roundStart(), null, null, main));
                }
            }
            case NEEDS_DECISION -> {
                if (v.asks()) {
                    waiting.add(f.path());
                } else if (v.answered()) {
                    Question last = v.questions().stream().max(Comparator.comparingInt(Question::n)).orElseThrow();
                    Optional<ReturnsTo> stage = v.questions().stream().map(Question::returnsTo)
                            .filter(r -> r != null).min(Comparator.naturalOrder());
                    if (stage.isEmpty()) {
                        said.add(new Said(Saying.NO_RETURNS_TO, p, p + " is answered with no returns-to to take up"));
                    } else {
                        return Optional.of(new Start(ANSWER + f.path().slug() + "/" + f.answer().commit().substring(0, 12),
                                Kind.returningTo(stage.get()), List.of(f.path()), f.answer().at(), null, last, main));
                    }
                }
            }
            default -> {
            }
        }
        return Optional.empty();
    }

    /** Whether the item became needs-decision again after the answer's start was made. */
    private static boolean askedSince(Answer answer, Started before) {
        return answer.asked().isAfter(before.at());
    }

    /** Whether its round changed shape after the answer's start was made. */
    private static boolean reaskedSince(Answer answer, Started before) {
        return answer.reaskedAt() != null && answer.reaskedAt().isAfter(before.at());
    }

    /** Whether any of the start's items, or its stream, changed after it was made. */
    private static boolean moved(Started before, List<ItemPath> paths, Map<ItemPath, ItemFacts> items) {
        return paths.stream().map(items::get).anyMatch(f -> f.itemMovedAt() != null && f.itemMovedAt().isAfter(before.at())
                || f.streamTipAt() != null && f.streamTipAt().isAfter(before.at()));
    }
}
