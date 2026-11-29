package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.InstalledJar;
import io.github.jayessdeesea.minecraft.landing.Sha;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.RandomAccessFile;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * landing install as the config's one writer and the one writer of which jar is installed (docs/conventions.md,
 * "Landing a change"): every key there kept, a seed set only where there is none, tool.path this install's and no jar.*
 * key, the file written through Properties with its header once; the jar beside the config as landing-<built-from>.jar
 * and landing.args naming it, under install.lock - never the integrator's - and a jar none holds pruned. Refused, with
 * nothing written, when what it would write names no repo, its arguments are bad, or another install runs.
 */
class InstallerTest {

    private static final Sha FROM = Sha.parse(String.format("%040x", 7));
    private static final List<String> DIRS = List.of("C:\\git\\bin", "C:\\git\\usr\\bin", "C:\\maven\\bin");

    @TempDir
    Path dir;

    private final ByteArrayOutputStream said = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(said, true, StandardCharsets.UTF_8);
    private final List<Duration> slept = new ArrayList<>();

    private static Map<String, String> seeds() {
        Map<String, String> seeds = new LinkedHashMap<>();
        seeds.put("repo", "C:/github/x");
        seeds.put("worktree", "C:/mc-worktrees/landing");
        seeds.put("poke", "schtasks /run /tn mc-landing");
        seeds.put("hook", "C:/github/x/.git/hooks/pre-push");
        return seeds;
    }

    private static Properties of(String... keyValues) {
        Properties p = new Properties();
        for (int i = 0; i < keyValues.length; i += 2) {
            p.setProperty(keyValues[i], keyValues[i + 1]);
        }
        return p;
    }

    private static Properties read(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        }
        return p;
    }

    private Path built(String text) throws IOException {
        Path built = dir.resolve("built.jar");
        Files.writeString(built, text);
        return built;
    }

    private List<String> args(Sha from, Map<String, String> seeds, List<String> dirs) throws IOException {
        List<String> args = new ArrayList<>(List.of(built("a jar from " + from).toString(), from.value()));
        args.addAll(dirs);
        seeds.forEach((k, v) -> args.add(k + "=" + v));
        return args;
    }

    private List<String> args(Map<String, String> seeds, List<String> dirs) throws IOException {
        return args(FROM, seeds, dirs);
    }

    private int install(Path config, List<String> args) {
        return Installer.install(config, args, out, Optional.empty(), slept::add, new Random(1));
    }

    private String printed() {
        return said.toString(StandardCharsets.UTF_8);
    }

    private List<String> comments(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream().filter(l -> l.startsWith("#")).toList();
    }

    private static List<String> headerLines() {
        return Installer.HEADER.lines().map(l -> "#" + l).toList();
    }

    private static Sha sha(int n) {
        return Sha.parse(String.format("%040x", n));
    }

    private Path state() {
        return dir.resolve("state");
    }

    private Path config() {
        return state().resolve("config");
    }

    private Path jar(Sha from) {
        return state().resolve(InstalledJar.name(from));
    }

    private Optional<String> named() {
        return Installer.named(state().resolve("landing.args"));
    }

    /** Row 1: from nothing, the four seeds and this install's tool.path; nothing else - no jar.* key. */
    @Test
    void anEmptyConfigTakesTheSeedsAndThisInstallsOwn() {
        Properties merged = Installer.merged(new Properties(), seeds(), DIRS);
        assertEquals(Set.of("repo", "worktree", "poke", "hook", "tool.path"), merged.stringPropertyNames());
        seeds().forEach((k, v) -> assertEquals(v, merged.getProperty(k), k));
        assertEquals(String.join(";", DIRS), merged.getProperty("tool.path"));
    }

    /** Row 2: a key there is kept over its seed. */
    @Test
    void aKeyThereWinsOverItsSeed() {
        assertEquals("X", Installer.merged(of("repo", "X"), Map.of("repo", "Y"), DIRS).getProperty("repo"));
    }

    /** Row 3: keys no seed names are kept, their values unchanged. */
    @Test
    void keysNoSeedNamesAreKept() {
        Properties merged = Installer.merged(of("run.budget.minutes", "240", "hook.hash", "abc", "remote", "deploy", "journal",
                "J"), seeds(), DIRS);
        assertEquals("240", merged.getProperty("run.budget.minutes"));
        assertEquals("abc", merged.getProperty("hook.hash"));
        assertEquals("deploy", merged.getProperty("remote"));
        assertEquals("J", merged.getProperty("journal"));
    }

    /** Row 4: an earlier install's tool.path is this install's; its jar.* keys go - landing.args says which jar. */
    @Test
    void anEarlierInstallsOwnKeysAreThisInstallsOrGone() {
        Properties merged = Installer.merged(of("jar.built-from", String.format("%040x", 1), "jar.landing-change",
                String.format("%040x", 2), "tool.path", "D:\\old"), seeds(), DIRS);
        assertEquals(null, merged.getProperty("jar.built-from"));
        assertEquals(null, merged.getProperty("jar.landing-change"));
        assertEquals(String.join(";", DIRS), merged.getProperty("tool.path"));
    }

    /** Row 5: no config: written, HEADER its comment, the seeds read back, the journal, lock and args beside it. */
    @Test
    void aFirstInstallWritesTheConfigTheJarAndTheArgs() throws IOException {
        assertEquals(0, install(config(), args(seeds(), DIRS)), printed());
        assertEquals("a jar from " + FROM, Files.readString(jar(FROM)));
        assertEquals(Optional.of(ScratchRepo.slash(jar(FROM))), named());
        List<String> comments = comments(config());
        assertEquals(headerLines(), comments.subList(0, comments.size() - 1), "HEADER, the date line aside");
        Config read = Config.load(config());
        assertEquals(Path.of("C:/github/x"), read.repo());
        assertEquals(Path.of("C:/mc-worktrees/landing"), read.worktree());
        assertEquals(List.of("schtasks", "/run", "/tn", "mc-landing"), read.poke());
        assertEquals(Optional.of(Path.of("C:/github/x/.git/hooks/pre-push")), read.hook());
        Path home = config().toAbsolutePath().getParent();
        assertEquals(home.resolve("journal.jsonl"), read.journal());
        assertEquals(home.resolve("integrator.lock"), read.lock());
        assertEquals(home.resolve("landing.args"), read.args());
        assertFalse(Files.exists(state().resolve("landing.args.new")), "no .new left");
        assertFalse(Files.exists(state().resolve(InstalledJar.name(FROM) + ".new")), "no .new left");
    }

    private Path handWritten() throws IOException {
        Files.createDirectories(state());
        Files.writeString(config(), "# note\nrepo=C:/x\nrun.budget.minutes=240\nhook.hash=abc\njar.built-from="
                + String.format("%040x", 1) + "\n");
        return config();
    }

    /** Row 6: over a hand-written file, HEADER once and every key kept, bar this install's own and the jar.* gone. */
    @Test
    void aReinstallKeepsEveryKey() throws IOException {
        Path config = handWritten();
        Properties before = read(config);
        assertEquals(0, install(config, args(seeds(), DIRS)), printed());
        Properties after = read(config);
        for (String key : before.stringPropertyNames()) {
            assertEquals(key.startsWith("jar.") ? null : before.getProperty(key), after.getProperty(key), key);
        }
        assertEquals(String.join(";", DIRS), after.getProperty("tool.path"));
        Map<String, String> seeded = seeds();
        seeded.remove("repo");
        seeded.forEach((k, v) -> assertEquals(v, after.getProperty(k), k));
        List<String> comments = comments(config);
        assertEquals(headerLines(), comments.subList(0, comments.size() - 1), "HEADER once, the hand-written note gone");
    }

    /** Row 7: installed twice more, HEADER still once and the keys as after the first. */
    @Test
    void installsOverInstallsKeepOneHeader() throws IOException {
        Path config = handWritten();
        assertEquals(0, install(config, args(seeds(), DIRS)));
        Properties first = read(config);
        assertEquals(0, install(config, args(seeds(), DIRS)));
        assertEquals(0, install(config, args(seeds(), DIRS)));
        assertEquals(headerLines().size() + 1, comments(config).size(), "HEADER's lines and the date line");
        assertEquals(first, read(config));
    }

    /** Row 8: tool.path's directories, a space and backslashes in them, read back as they were given. */
    @Test
    void theToolPathReadsBackAsGiven() throws IOException {
        List<String> dirs = List.of("C:\\Program Files\\Git\\mingw64\\bin", "C:\\git\\usr\\bin", "C:\\maven\\bin");
        assertEquals(0, install(config(), args(seeds(), dirs)));
        assertEquals(dirs.stream().map(Path::of).toList(), Config.load(config()).toolPath());
    }

    /** Row 9: no file and no repo seed: what it would write names no repo - 6, nothing written. */
    @Test
    void noRepoAnywhereIsLandingFailingWithNothingWritten() throws IOException {
        Map<String, String> seeds = seeds();
        seeds.remove("repo");
        List<String> command = new ArrayList<>(List.of("install"));
        command.addAll(args(seeds, DIRS));
        assertEquals(6, Landing.launch(command.toArray(String[]::new), Map.of("LANDING_CONFIG", config().toString()), dir, out,
                Optional.empty(), ProcessTree::new));
        assertTrue(printed().contains("names no repo"), printed());
        assertFalse(Files.exists(config()), "no config");
        assertFalse(Files.exists(jar(FROM)), "no jar");
    }

    /** Row 10: a seed with no '=', an empty key, or a key given twice is usage, nothing touched. */
    @ParameterizedTest
    @ValueSource(strings = {"repo", "=x", "repo=a|repo=b"})
    void aBadSeedIsUsage(String bad) throws IOException {
        List<String> args = args(Map.of(), DIRS);
        args.addAll(List.of(bad.split("\\|")));
        assertEquals(2, install(config(), args), printed());
        assertFalse(Files.exists(config()), "no config");
        assertFalse(Files.exists(jar(FROM)), "no jar");
    }

    /**
     * Row 11 (flipped from 4, nothing touched): the integrator's lock held - a run holds it for hours - the install
     * never waits for it: 0, the jar and the args written.
     */
    @Test
    void anIntegratorHoldingItsLockDoesNotHoldTheInstall() throws IOException {
        try (IntegratorLock.Held held = new IntegratorLock(state().resolve("integrator.lock")).tryAcquire().orElseThrow()) {
            assertEquals(0, install(config(), args(seeds(), DIRS)), printed());
        }
        assertEquals(Optional.of(ScratchRepo.slash(jar(FROM))), named());
    }

    /** Row 12: another install holding install.lock and no config yet: 4, no jar, no args and no config. */
    @Test
    void anotherInstallHoldingItsLockTouchesNothing() throws IOException {
        try (IntegratorLock.Held held = new IntegratorLock(state().resolve("install.lock")).tryAcquire().orElseThrow()) {
            assertEquals(4, install(config(), args(seeds(), DIRS)), printed());
        }
        assertTrue(printed().contains("another install runs"), printed());
        assertFalse(Files.exists(config()), "no config");
        assertFalse(Files.exists(jar(FROM)), "no jar");
        assertFalse(Files.exists(state().resolve("landing.args")), "no args");
    }

    /**
     * Row 13: two installs give two jars, the args naming the second and the first kept - a JVM may have read the args
     * that named it; a third prunes the first and keeps the second. With no args file yet, landing.jar is the one named
     * before, kept at the first install and pruned at the second - the task registered on the args by then (task.xml).
     */
    @Test
    void eachInstallKeepsTheJarItSupersedesAndPrunesTheOneBefore() throws IOException {
        Files.createDirectories(state());
        Files.writeString(state().resolve("landing.jar"), "the jar from before the args file");
        Files.writeString(state().resolve("task.xml"), "registered");
        assertEquals(0, install(config(), args(sha(1), seeds(), DIRS)), printed());
        assertTrue(Files.exists(state().resolve("landing.jar")), "landing.jar named before: kept");
        assertEquals(0, install(config(), args(sha(2), seeds(), DIRS)), printed());
        assertEquals(Optional.of(ScratchRepo.slash(jar(sha(2)))), named());
        assertTrue(Files.exists(jar(sha(1))), "the jar just superseded kept to the next install");
        assertFalse(Files.exists(state().resolve("landing.jar")), "landing.jar unheld: pruned");
        assertEquals(0, install(config(), args(sha(3), seeds(), DIRS)), printed());
        assertEquals(Optional.of(ScratchRepo.slash(jar(sha(3)))), named());
        assertFalse(Files.exists(jar(sha(1))), "pruned");
        assertTrue(Files.exists(jar(sha(2))), "named before: kept");
        assertTrue(printed().contains("pruned " + InstalledJar.name(sha(1))), printed());
        for (String other : List.of("config", "landing.args", "install.lock")) {
            assertTrue(Files.exists(state().resolve(other)), other + " never pruned");
        }
    }

    /**
     * Row 13a: an args file there but not in the form an install writes - a CRLF line, as an editor leaves it - may name
     * the jar the launcher runs: nothing is pruned, said in one line.
     */
    @Test
    void anArgsFileNotInFormPrunesNothing() throws IOException {
        Files.createDirectories(state());
        Files.writeString(config(), "");
        Files.writeString(state().resolve("task.xml"), "registered");
        assertEquals(0, install(config(), args(sha(1), seeds(), DIRS)), printed());
        Files.writeString(state().resolve("landing.args"), "-jar \"" + ScratchRepo.slash(jar(sha(1))) + "\"\r\n");
        Files.writeString(state().resolve("landing.jar"), "the jar from before the args file");
        assertEquals(0, install(config(), args(sha(2), seeds(), DIRS)), printed());
        assertTrue(Files.exists(jar(sha(1))), "the jar the launcher may run: kept");
        assertTrue(Files.exists(state().resolve("landing.jar")), "nothing pruned");
        assertTrue(printed().contains("landing.args not in form: nothing pruned"), printed());
    }

    /**
     * Row 13b: landing.jar is pruned only once the task is registered on the args file ($STATE/task.xml): an install whose
     * script failed after it leaves land.sh and the task on landing.jar, which the next install must not prune.
     */
    @Test
    void landingJarIsPrunedOnlyOnceTheTaskRunsOnTheArgs() throws IOException {
        Files.createDirectories(state());
        Files.writeString(state().resolve("landing.jar"), "the jar from before the args file");
        assertEquals(0, install(config(), args(sha(1), seeds(), DIRS)), printed());
        assertEquals(0, install(config(), args(sha(2), seeds(), DIRS)), printed());
        assertTrue(Files.exists(state().resolve("landing.jar")), "no task.xml: the task may still run landing.jar");
        Files.writeString(state().resolve("task.xml"), "registered");
        assertEquals(0, install(config(), args(sha(3), seeds(), DIRS)), printed());
        assertFalse(Files.exists(state().resolve("landing.jar")), "the task on the args: pruned");
    }

    /** Row 14: the same commit installed twice: its jar kept untouched, the args naming it again. */
    @Test
    void theSameCommitTwiceKeepsItsJarUntouched() throws IOException {
        assertEquals(0, install(config(), args(seeds(), DIRS)), printed());
        Files.writeString(jar(FROM), "as installed");
        assertEquals(0, install(config(), args(seeds(), DIRS)), printed());
        assertEquals("as installed", Files.readString(jar(FROM)));
        assertEquals(Optional.of(ScratchRepo.slash(jar(FROM))), named());
        assertTrue(printed().contains("there already, kept untouched"), printed());
    }

    /**
     * Row 15: a jar a process holds open - here a RandomAccessFile, which Windows opens with no share for delete - is
     * kept, said once, and pruned at a later install that finds it unheld.
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aJarAProcessHoldsIsKeptAndSaidOnce() throws IOException {
        assertEquals(0, install(config(), args(sha(1), seeds(), DIRS)), printed());
        assertEquals(0, install(config(), args(sha(2), seeds(), DIRS)), printed());
        try (RandomAccessFile held = new RandomAccessFile(jar(sha(1)).toFile(), "r")) {
            assertEquals(0, install(config(), args(sha(3), seeds(), DIRS)), printed());
        }
        assertTrue(Files.exists(jar(sha(1))), "held: kept");
        assertEquals(1, printed().split("kept, a process runs from it: " + InstalledJar.name(sha(1)), -1).length - 1, printed());
        assertEquals(0, install(config(), args(sha(4), seeds(), DIRS)), printed());
        assertFalse(Files.exists(jar(sha(1))), "unheld: pruned");
    }

    /**
     * Row 16: a move Windows refuses - the args file held open - is tried three times, waiting longer each time and out
     * of step, then 1 naming it; the args still name the jar before, and a later install goes through.
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aRefusedMoveIsTriedThreeTimesThenNamed() throws IOException {
        assertEquals(0, install(config(), args(sha(1), seeds(), DIRS)), printed());
        try (RandomAccessFile held = new RandomAccessFile(state().resolve("landing.args").toFile(), "r")) {
            assertEquals(1, install(config(), args(sha(2), seeds(), DIRS)), printed());
        }
        assertTrue(printed().contains("refused 3 times") && printed().contains("landing.args"), printed());
        assertEquals(2, slept.size(), "two waits between three tries");
        assertTrue(slept.get(1).compareTo(slept.get(0)) > 0, "longer each time: " + slept);
        assertEquals(Optional.of(ScratchRepo.slash(jar(sha(1)))), named(), "the args as before");
        assertEquals(0, install(config(), args(sha(2), seeds(), DIRS)), printed());
        assertEquals(Optional.of(ScratchRepo.slash(jar(sha(2)))), named());
    }

    /**
     * Row 17: the args file as a real JVM reads it - {@code java @<args>} - names the jar under a path with a space: a jar
     * not there is said by its exact path.
     */
    @Test
    void aRealJvmReadsTheArgsFileUnderAPathWithASpace() throws IOException, InterruptedException {
        Path missing = dir.resolve("a dir with a space").resolve(InstalledJar.name(FROM));
        Path args = dir.resolve("a dir with a space").resolve("landing.args");
        Files.createDirectories(args.getParent());
        Files.writeString(args, InstalledJar.argsText(missing.toAbsolutePath().toString()), StandardCharsets.UTF_8);
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Process p = new ProcessBuilder(java.toString(), "@" + args.toAbsolutePath()).redirectErrorStream(true).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        assertTrue(p.exitValue() != 0, said);
        assertTrue(said.contains(ScratchRepo.slash(missing)), said);
    }
}
