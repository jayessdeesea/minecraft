package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Verdict.Kind;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The garrison watch's pass, decided (docs/watches/garrison.md, "A run from the schedule"): the window it reads, what it
 * found, and - composing {@link Findings} and {@link SessionCap} - whether it is quiet, known, held or a brief.
 */
public final class Watch {

    /** A build younger than this, with no rows or soldiers or garrison answering yet, is a deploy in flight. */
    public static final Duration YOUNG = Duration.ofMinutes(3);
    /** The whole set - the DIGs with the PAGEs - runs once in this. */
    public static final Duration FULL_SET = Duration.ofHours(4);
    /** A restart is offered only of a build started this long before, so one that won't stay up isn't restarted again. */
    public static final Duration RESTART_SPACING = Duration.ofMinutes(45);
    /** The source a watch's session is started by, in the one cap's ledger. */
    public static final String SOURCE = "garrison-watch";
    /** The control's query, assert/live.sql: its watermark is the last pass the control answered. */
    public static final String CONTROL = "live";

    /** The probes' fingerprints: what the store can't say of itself. */
    public static final Fingerprint GARRISON_DOWN = new Fingerprint("garrison", "jvm", "no answer");
    public static final Fingerprint NO_SOLDIERS = new Fingerprint("garrison", "roster", "no soldiers");
    public static final Fingerprint STORE_DOWN = new Fingerprint("store", "clickhouse", "no answer");
    public static final Fingerprint NO_COUNT = new Fingerprint("status", "live", "no count");
    public static final Fingerprint NO_ROWS = new Fingerprint("status", "live", "no rows");

    private static final DateTimeFormatter COMPACT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final Map<Admission.Ruling, String> HELD_BY = Map.of(Admission.Ruling.HELD, "one-at-a-time",
            Admission.Ruling.SPACING, "spacing", Admission.Ruling.RESERVE, "reserve", Admission.Ruling.CAP, "cap");
    /** A passes-log line of a pass that read the whole store: quiet, young or page, with no query unanswered or refused. */
    private static final Pattern WHOLE = Pattern.compile("^(\\S+) \\S+ \\S+ (?:quiet|young|page) .*");
    private static final Duration SEED_WITHIN = Duration.ofDays(7);

    private Watch() {
    }

    /**
     * The window to {@code at}: each query from its own watermark, however long ago, and the whole set once
     * {@link #FULL_SET} has passed since it last ran. A query with none reads the window its set last read, so one added
     * later starts on the scale of the windows after it, never back to the first pass: a DIG from the last whole set, or
     * {@link #FULL_SET} back, no further than the first pass, when none has run; a PAGE from the last pass the control
     * answered, or the first pass when there is none. With no pass before, the first pass's start is {@code seed} - the last
     * whole read the passes log shows - or else the build's start, and the whole set runs.
     */
    public static Window window(Optional<PassRecord> last, Optional<Instant> seed, Run run, Instant at) {
        if (last.isEmpty()) {
            Instant from = seed.orElse(run.started());
            return new Window(from, Map.of(), fresh(latest(from, at.minus(FULL_SET)), from, at), at, true);
        }
        Instant fullSetAt = last.get().fullSetAt();
        Instant from = last.get().from() == null ? run.started() : last.get().from();
        Instant dig = fullSetAt != null ? fullSetAt : latest(from, at.minus(FULL_SET));
        Instant page = last.get().read().getOrDefault(CONTROL, from);
        return new Window(from, last.get().read(), fresh(dig, page, at), at, fullSetAt == null || !fullSetAt.isAfter(at.minus(FULL_SET)));
    }

    /**
     * Each set's fresh start, never after {@code at}: a build started inside the minute the pass reads behind starts
     * after it, and a watermark pinned there would count as a pass answered since a finding seen at {@code at}.
     */
    private static Map<Severity, Instant> fresh(Instant dig, Instant page, Instant at) {
        return Map.of(Severity.DIG, dig.isAfter(at) ? at : dig, Severity.PAGE, page.isAfter(at) ? at : page);
    }

    private static Instant latest(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    /**
     * Where a first pass reads from, when the passes log holds a pass from before pass.json: the time of its last line
     * that read the whole store - within 7 days of {@code at} and before it - so what that pass paged isn't paged again.
     */
    public static Optional<Instant> seed(List<String> passes, Instant at) {
        Optional<Instant> seed = Optional.empty();
        for (String line : passes) {
            Matcher whole = WHOLE.matcher(line);
            if (!whole.matches() || line.contains(" store/") || line.contains(" assertion/")) {
                continue;
            }
            try {
                Instant when = Instant.parse(whole.group(1));
                if (!when.isBefore(at.minus(SEED_WITHIN)) && when.isBefore(at)) {
                    seed = Optional.of(when);
                }
            } catch (DateTimeParseException e) {
                // a line not the pass's own: no time to read from
            }
        }
        return seed;
    }

    /** Whether {@code run} started under {@link #YOUNG} before {@code at}. */
    public static boolean young(Run run, Instant at) {
        return run.started().isAfter(at.minus(YOUNG));
    }

    /**
     * What {@code observed} found: each assertion's rows; the garrison not answering, or listing no soldier, unless the
     * build is young; the store not answering, once; each query refused; and, with nothing else found, a control that
     * gave no count, or no rows of a build that isn't young.
     */
    public static List<Seen> seen(Observed observed) {
        boolean young = young(observed.run(), observed.at());
        List<Seen> seen = new ArrayList<>();
        if (observed.soldiers().isEmpty() && !young) {
            seen.add(probe(GARRISON_DOWN, observed.statusSaid()));
        } else if (observed.soldiers().filter(n -> n == 0).isPresent() && !young) {
            seen.add(probe(NO_SOLDIERS, "no soldiers: " + observed.statusSaid() + " answers and lists none"));
        }
        boolean storeDown = false;
        for (Answer answer : Stream.concat(Stream.of(observed.control()), observed.answers().stream()).toList()) {
            switch (answer.outcome()) {
                case NO_ANSWER -> {
                    if (!storeDown) {
                        seen.add(probe(STORE_DOWN, answer.said()));
                        storeDown = true;
                    }
                }
                case REFUSED -> seen.add(new Seen(Fingerprint.refused(answer.assertion()), answer.severity(),
                        "assertion/" + answer.assertion(), 1, answer.said()));
                case ROWS -> answer.rows().forEach(r -> seen.add(new Seen(new Fingerprint(answer.assertion(), r.unit(), r.cause()),
                        answer.severity(), answer.assertion(), r.n(), r.line())));
            }
        }
        if (seen.isEmpty() && observed.control().outcome() == Outcome.ROWS) {
            if (observed.statusRows().isEmpty()) {
                seen.add(probe(NO_COUNT, "the control's answer has no count of rows: " + observed.control().said().strip()));
            } else if (observed.statusRows().get() == 0 && !young) {
                seen.add(probe(NO_ROWS, "no status rows of " + observed.run().name() + " in the 5 minutes to " + Codec.storeTime(observed.at())));
            }
        }
        return seen;
    }

    private static Seen probe(Fingerprint print, String said) {
        return new Seen(print, Severity.PAGE, print.assertion() + "/" + print.unit(), 1, said);
    }

    /**
     * Whether a brief given {@code due} offers the restart: for the garrison down as this pass saw it, once a finding -
     * none offered yet - and only of a build {@link #RESTART_SPACING} old; a brief that said too soon offered nothing.
     */
    public static Restart restart(List<Finding> due, Run run, Instant at) {
        Optional<Finding> down = due.stream().filter(f -> f.print().equals(GARRISON_DOWN) && f.lastSeen().equals(at)).findFirst();
        if (down.isEmpty()) {
            return Restart.NONE;
        }
        if (down.get().restartOfferedAt() != null) {
            return Restart.GIVEN;
        }
        return run.started().isAfter(at.minus(RESTART_SPACING)) ? Restart.TOO_SOON : Restart.OFFER;
    }

    /** The garrison down, seen this pass, its restart not offered and its build now old enough: due, doubled or not. */
    static boolean wantsRestart(Finding finding, Run run, Instant at) {
        return finding.print().equals(GARRISON_DOWN) && finding.lastSeen().equals(at) && finding.restartOfferedAt() == null
                && !run.started().isAfter(at.minus(RESTART_SPACING));
    }

    /** A session's token: {@code w-} and the pass's {@code at}, compact UTC. */
    public static String token(Instant at) {
        return "w-" + COMPACT.format(at);
    }

    /**
     * The pass's verdict over what it observed in {@code window}, the findings, pass and ledger as they stood. Sessions
     * gone stale are closed first, each with its spend as {@code spent} reads it by token, so their findings can be due in
     * this pass; then nothing found is quiet (or unproven, the build too young to show rows), found and nothing due is
     * known, and what is due is one brief - for every due finding at once, or its PAGEs alone beside an open DIG
     * session - if the cap admits it, else held.
     */
    public static Verdict decide(Observed observed, Window window, Optional<PassRecord> last, List<Finding> findings,
                                 List<SessionRecord> ledger, Map<String, SpendReading> spent, Setting setting) {
        Instant at = observed.at();
        List<Seen> seen = seen(observed);
        List<Started> stale = SessionCap.stale(ledger, at);
        List<SessionRecord> append = new ArrayList<>(stale.stream()
                .map(s -> (SessionRecord) SessionCap.ended(s.token(), at, "stale", "no done within 3 hours", spent(spent, s))).toList());
        List<SessionRecord> closed = new ArrayList<>(ledger);
        closed.addAll(append);
        Set<String> answered = Stream.concat(Stream.of(observed.control()), observed.answers().stream())
                .filter(a -> a.outcome() == Outcome.ROWS).map(Answer::assertion).collect(Collectors.toSet());
        Set<String> open = SessionCap.open(closed).stream().map(Started::token).collect(Collectors.toSet());
        List<Finding> now = Findings.fold(Findings.staleClosed(findings, stale), seen, answered, window.read(), open, observed.run(), at);
        List<Finding> due = now.stream().filter(f -> Findings.due(f) || wantsRestart(f, observed.run(), at))
                .sorted(Comparator.comparing(Finding::severity).thenComparing(Finding::firstSeen)).toList();

        Kind kind;
        String outcome = "";
        Optional<String> brief = Optional.empty();
        if (due.isEmpty()) {
            boolean proven = observed.statusRows().filter(n -> n > 0).isPresent() && observed.soldiers().filter(n -> n > 0).isPresent();
            kind = !seen.isEmpty() ? Kind.KNOWN : proven ? Kind.QUIET : Kind.UNPROVEN;
        } else {
            Severity severity = due.getFirst().severity();
            Admission admission = SessionCap.admit(closed, severity, at);
            if (!admission.allowed()) {
                kind = Kind.HELD;
                outcome = " held=" + HELD_BY.get(admission.ruling());
            } else {
                kind = Kind.BRIEF;
                String token = token(at);
                outcome = " brief=" + token;
                // A PAGE admitted beside an open DIG session is given the PAGEs alone: a DIG due waits until no session is open.
                List<Finding> given = SessionCap.open(closed).isEmpty() ? due : due.stream().filter(f -> f.severity() == Severity.PAGE).toList();
                List<Finding> waiting = due.stream().filter(f -> !given.contains(f)).toList();
                List<Finding> others = now.stream().filter(f -> !due.contains(f)).toList();
                Restart restart = restart(given, observed.run(), at);
                brief = Optional.of(Briefs.text(token, observed, window, seen, given, waiting, others, restart, setting));
                append.add(new Started(token, at, SOURCE, severity, given.stream().map(Finding::print).toList(), setting.claudeSession()));
                now = now.stream().map(f -> !given.contains(f) ? f
                        : restart == Restart.OFFER && f.print().equals(GARRISON_DOWN) ? f.dug(f.count(), token).restartOffered(at)
                        : f.dug(f.count(), token)).toList();
            }
        }
        String staleSaid = stale.isEmpty() ? "" : " stale=" + stale.stream().map(Started::token).collect(Collectors.joining(","));
        String line = at + " " + observed.run().name() + " " + observed.run().commit() + " " + kind.word()
                + " soldiers=" + observed.soldiers().orElse(0) + " status_rows=" + observed.statusRows().map(String::valueOf).orElse("unread")
                + keys(seen) + outcome + staleSaid + (setting.stale().isEmpty() ? "" : "; stale: " + setting.stale());
        return new Verdict(kind, line, brief, now, append, pass(observed, window, last, kind));
    }

    /** The spend read of a session gone stale: the shell reads one for each, so one missing is its fault, named. */
    private static SpendReading spent(Map<String, SpendReading> spent, Started stale) {
        SpendReading reading = spent.get(stale.token());
        if (reading == null) {
            throw new IllegalArgumentException("no spend read for " + stale.token() + ", a session gone stale: the pass reads one for each");
        }
        return reading;
    }

    /** Each key and how many findings it had: {@code page/death=2}. */
    private static String keys(List<Seen> seen) {
        Map<String, Long> counted = seen.stream().collect(Collectors.groupingBy(Seen::key, LinkedHashMap::new, Collectors.counting()));
        return counted.entrySet().stream().map(e -> " " + e.getKey() + "=" + e.getValue()).collect(Collectors.joining());
    }

    /**
     * pass.json after this pass: each query answered moves its own watermark to {@code at}; one not asked, not answered
     * or refused keeps its own - an assertion of the pass's set with none yet takes the {@code since} it was, or would
     * have been, asked with, as its set's window moves on without it - so each row is read by one answered pass of its
     * query. The control's watermark is the last pass the control answered, so only its answer sets it. The whole set's
     * time moves on when it ran and the store answered.
     */
    private static PassRecord pass(Observed observed, Window window, Optional<PassRecord> last, Kind kind) {
        List<Answer> asked = Stream.concat(Stream.of(observed.control()), observed.answers().stream()).toList();
        Map<String, Instant> read = new LinkedHashMap<>(window.read());
        asked.stream().filter(a -> a.outcome() == Outcome.ROWS).forEach(a -> read.put(a.assertion(), window.at()));
        observed.answers().forEach(a -> read.putIfAbsent(a.assertion(), window.since(a.assertion(), a.severity())));
        observed.unasked().forEach((name, severity) -> read.putIfAbsent(name, window.since(name, severity)));
        boolean answered = asked.stream().noneMatch(a -> a.outcome() == Outcome.NO_ANSWER);
        Instant fullSetAt = window.fullSet() && answered ? window.at() : last.map(PassRecord::fullSetAt).orElse(null);
        return new PassRecord(window.from(), read, observed.run().name(), fullSetAt, kind.word());
    }
}
