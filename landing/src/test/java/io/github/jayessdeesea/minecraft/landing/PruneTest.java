package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which files an install may delete: the queue's jars, never the one landing.args names now, the one it named before,
 * the installing process's own, or anything that is not a jar of the queue's.
 */
class PruneTest {

    private static String jar(int n) {
        return InstalledJar.name(Sha.parse(String.format("%040x", n)));
    }

    private static final List<String> HOME = List.of("config", "journal.jsonl", "land.sh", "integrator.lock", "install.lock",
            "landing.args", "landing.args.new", "config.new", "landing-task.log", "verify.log", "verify-history.json",
            "task.xml", "landing.jar", jar(1), jar(2), jar(3), jar(4) + ".new", "landing-abc.jar", "other.jar");

    private static Optional<String> of(String name) {
        return name.equals("-") ? Optional.empty() : Optional.of(name);
    }

    private static List<String> names(String spaced) {
        return spaced.isBlank() ? List.of() : Arrays.stream(spaced.trim().split(" ")).map(n -> switch (n) {
            case "1", "2", "3" -> jar(Integer.parseInt(n));
            case "4.new" -> jar(4) + ".new";
            default -> n;
        }).toList();
    }

    /** '-' no args file yet; '?' an args file not in form; else the jar it named. */
    private static Prune.Before before(String before) {
        return switch (before) {
            case "-" -> new Prune.Before.None();
            case "?" -> new Prune.Before.NotInForm();
            default -> new Prune.Before.Named(names(before).getFirst());
        };
    }

    @ParameterizedTest
    @CsvSource({
            // named now, before, own ('-' none), the task registered on the args -> the candidates
            "3, 2, -, true, landing.jar 1 4.new",
            "3, -, -, true, 1 2 4.new",
            "3, 2, 1, true, landing.jar 4.new",
            "3, 3, -, true, landing.jar 1 2 4.new",
            "3, landing.jar, -, true, 1 2 4.new",
            // the args file there but not in form: it may name the jar the launcher runs - nothing
            "3, ?, -, true, ''",
            "3, ?, -, false, ''",
            // the task not yet on the args: it, and land.sh, may still start landing.jar
            "3, 2, -, false, 1 4.new",
            "3, -, -, false, 1 2 4.new"})
    void theCandidates(String now, String before, String own, boolean taskOnArgs, String expected) {
        assertEquals(names(expected), Prune.candidates(HOME, names(now).getFirst(), before(before),
                of(own).map(o -> names(o).getFirst()), taskOnArgs));
    }

    @Test
    void nothingButTheQueuesJarsIsEverACandidate() {
        List<String> others = HOME.stream().filter(n -> !n.contains(".jar")).toList();
        assertEquals(List.of(), Prune.candidates(others, jar(3), new Prune.Before.None(), Optional.empty(), true));
        assertTrue(Prune.candidates(HOME, jar(3), new Prune.Before.None(), Optional.empty(), true).stream()
                .noneMatch(n -> n.equals("landing-abc.jar") || n.equals("other.jar")));
    }

    /** The names compared as Windows does: a case apart is the same file. */
    @Test
    void namesAreComparedWhateverTheirCase() {
        assertEquals(List.of(jar(1)), Prune.candidates(List.of(jar(1), jar(2), jar(3), "landing.jar"), jar(2).toUpperCase(),
                new Prune.Before.Named(jar(3).toUpperCase()), Optional.of("LANDING.JAR"), true));
    }

    @ParameterizedTest
    @CsvSource({
            "'', false",
            "1 2 3, false",
            "landing.jar 1 2, false",
            "landing.jar 1 2 3, true",
            "1 2 3 4.new, false"})
    void pastThreeJarsKeptTheAuditNotes(String kept, boolean noted) {
        List<String> names = new java.util.ArrayList<>(List.of("config", "landing.args"));
        names.addAll(names(kept));
        assertEquals(noted, Prune.keptNote(names).isPresent(), String.valueOf(Prune.keptNote(names)));
        Prune.keptNote(names).ifPresent(note -> assertEquals("4 landing jars kept, past 3: a process holds each one an install "
                + "could not prune", note));
    }
}
