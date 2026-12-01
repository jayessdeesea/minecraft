package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Answer;
import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.Finding;
import io.github.jayessdeesea.minecraft.launcher.Observed;
import io.github.jayessdeesea.minecraft.launcher.PassRecord;
import io.github.jayessdeesea.minecraft.launcher.Run;
import io.github.jayessdeesea.minecraft.launcher.RunLine;
import io.github.jayessdeesea.minecraft.launcher.SessionCap;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord;
import io.github.jayessdeesea.minecraft.launcher.Setting;
import io.github.jayessdeesea.minecraft.launcher.Severity;
import io.github.jayessdeesea.minecraft.launcher.SpendReading;
import io.github.jayessdeesea.minecraft.launcher.Verdict;
import io.github.jayessdeesea.minecraft.launcher.Watch;
import io.github.jayessdeesea.minecraft.launcher.Window;
import io.github.jayessdeesea.minecraft.launcher.shell.Queries.Reply;

import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * One pass of the garrison watch, from the schedule: reads the build running, the garrison and the store, decides
 * ({@code Watch.decide}), and writes - the ledger's records first, then findings.json and pass.json, the passes log's
 * line and the brief's file - before it prints the brief: a crash leaves a session that goes stale, never a lost page.
 * A session gone stale is closed with its spend, read from its transcripts here so the decision stays pure. The whole
 * pass holds launch.lock, so passes and a session's {@code done} never interleave.
 */
public final class WatchPass {

    private final Places places;
    private final Queries queries;
    private final GarrisonStatus garrison;
    private final InstantSource clock;
    private final Duration lockWait;
    private final Setting setting;
    private final PrintStream out;
    private final PrintStream err;
    private final Codec codec = new Codec();
    private final Sessions sessions;
    private final Transcripts transcripts;

    public WatchPass(Places places, Queries queries, GarrisonStatus garrison, InstantSource clock, Duration lockWait,
                     Setting setting, PrintStream out, PrintStream err) {
        this.places = places;
        this.queries = queries;
        this.garrison = garrison;
        this.clock = clock;
        this.lockWait = lockWait;
        this.setting = setting;
        this.out = out;
        this.err = err;
        this.sessions = new Sessions(places, codec, clock, lockWait);
        this.transcripts = new Transcripts(places.projects(), codec);
    }

    /** 0 with a pass made, its line written; 1 with none, its line an error. */
    public int pass() {
        Optional<LaunchLock.Held> lock = LaunchLock.acquire(places.lock(), lockWait);
        if (lock.isEmpty()) {
            return noPass(now(), "- -", "launch.lock held", places.lock() + " held by another launch for " + lockWait.toSeconds() + " s");
        }
        try (LaunchLock.Held held = lock.get()) {
            return held(now());
        }
    }

    /** The pass's instant: a minute back, so no row the sink is still flushing arrives behind it; taken once the lock is held. */
    private Instant now() {
        return clock.instant().minus(Duration.ofSeconds(60)).truncatedTo(ChronoUnit.SECONDS);
    }

    private int held(Instant at) {
        String last;
        try {
            last = StateFiles.read(places.runsLog()).orElse("").lines().filter(l -> !l.isBlank()).reduce((a, b) -> b).orElse(null);
        } catch (UncheckedIOException e) {
            return noPass(at, "- -", "runs.log unreadable", places.runsLog() + " unreadable: " + e.getCause());
        }
        Run run;
        switch (RunLine.of(last)) {
            case RunLine.NoRun none -> {
                return noPass(at, "- -", "no run line in runs.log", "no build running to watch - " + places.runsLog() + " has no run line");
            }
            case RunLine.Unreadable bad -> {
                return noPass(at, bad.name() + " " + bad.commit(), "runs.log's start unreadable: " + bad.start(),
                        "runs.log's last line has no start time: " + last);
            }
            case RunLine.Read read -> run = read.run();
        }
        return pass(at, run, run.name() + " " + run.commit());
    }

    private int pass(Instant at, Run run, String who) {
        Optional<PassRecord> lastPass;
        List<Finding> findings;
        List<SessionRecord> ledger;
        Optional<Instant> seed;
        Path reading = places.pass();
        try {
            lastPass = StateFiles.read(reading).map(codec::pass);
            reading = places.findings();
            findings = StateFiles.read(reading).map(codec::findings).orElse(List.of());
            reading = places.sessions();
            ledger = sessions.read();
            reading = places.passes();
            seed = lastPass.isPresent() ? Optional.empty() : Watch.seed(tail(StateFiles.read(reading).orElse(""), SEED_LINES), at);
        } catch (IllegalArgumentException | UncheckedIOException e) {
            return noPass(at, who, reading.getFileName() + " unreadable", reading + " unreadable: " + e.getMessage());
        }
        Window window = Watch.window(lastPass, seed, run, at);

        GarrisonStatus.Status status = garrison.ask();
        Optional<Integer> soldiers = Optional.empty();
        if (status.body().isPresent()) {
            try {
                soldiers = Optional.of(codec.soldiers(status.body().get()));
            } catch (IllegalArgumentException e) {
                return noPass(at, who, "/status unreadable", garrison.url() + " answered 200 with a status that isn't the garrison's: "
                        + e.getMessage());
            }
        }

        int listed = soldiers.orElse(0);
        BiFunction<String, Severity, Map<String, String>> params = (name, severity) -> Map.of("run", run.name(), "started",
                Codec.storeTime(run.started()), "since", Codec.storeTime(window.since(name, severity)), "at", Codec.storeTime(at),
                "soldiers", String.valueOf(listed));
        Reply live = queries.ask(Watch.CONTROL, params.apply(Watch.CONTROL, Severity.PAGE));
        Answer control = new Answer(Watch.CONTROL, Severity.PAGE, live.outcome(), List.of(),
                live.outcome() == Outcome.ROWS ? live.body() : live.said());
        List<Answer> answers = new ArrayList<>();
        Map<String, Severity> unasked = new LinkedHashMap<>();
        boolean answering = control.outcome() != Outcome.NO_ANSWER;
        for (Severity severity : window.fullSet() ? List.of(Severity.PAGE, Severity.DIG) : List.of(Severity.PAGE)) {
            for (String name : queries.names(severity)) {
                if (!answering) {
                    unasked.put(name, severity);
                    continue;
                }
                Answer answer = answer(name, severity, queries.ask(name, params.apply(name, severity)));
                answers.add(answer);
                answering = answer.outcome() != Outcome.NO_ANSWER;
            }
        }
        Optional<Long> statusRows = control.outcome() == Outcome.ROWS ? codec.statusRows(live.body()) : Optional.empty();
        Observed observed = new Observed(at, run, soldiers, status.said(), control, statusRows, answers, unasked);
        Map<String, SpendReading> spent = new LinkedHashMap<>();
        SessionCap.stale(ledger, at).forEach(s -> spent.put(s.token(), transcripts.reading(s)));
        Verdict verdict = Watch.decide(observed, window, lastPass, findings, ledger, spent, setting);

        sessions.append(verdict.append());
        StateFiles.replace(places.findings(), codec.findings(verdict.findings()));
        StateFiles.replace(places.pass(), codec.pass(verdict.pass()));
        StateFiles.append(places.passes(), List.of(verdict.line()));
        if (verdict.brief().isPresent()) {
            String token = verdict.append().getLast().token();
            StateFiles.replace(places.brief(token), verdict.brief().get());
            out.print(verdict.brief().get());
            out.flush();
        }
        return 0;
    }

    /** How far back in the passes log a first pass looks for the last pass that read the whole store. */
    private static final int SEED_LINES = 400;

    private static List<String> tail(String text, int most) {
        List<String> lines = text.lines().toList();
        return lines.subList(Math.max(0, lines.size() - most), lines.size());
    }

    /** An assertion's reply as an answer: rows not in the six columns are refused like a query the store refused. */
    private Answer answer(String name, Severity severity, Reply reply) {
        if (reply.outcome() != Outcome.ROWS) {
            return new Answer(name, severity, reply.outcome(), List.of(), reply.said());
        }
        try {
            return new Answer(name, severity, Outcome.ROWS, codec.rows(reply.body()), "");
        } catch (IllegalArgumentException e) {
            return new Answer(name, severity, Outcome.REFUSED, List.of(), "refused: its answer isn't a finding's six columns: " + e.getMessage());
        }
    }

    /** No pass: said, and its line - {@code <at> <run> <commit> error <why>} - written. */
    private int noPass(Instant at, String who, String why, String said) {
        err.println("launcher: " + said);
        StateFiles.append(places.passes(), List.of(at + " " + who + " error " + why + (setting.stale().isEmpty() ? "" : "; stale: " + setting.stale())));
        return 1;
    }
}
