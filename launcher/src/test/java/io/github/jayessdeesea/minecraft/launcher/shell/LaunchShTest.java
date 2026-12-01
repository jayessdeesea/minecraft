package io.github.jayessdeesea.minecraft.launcher.shell;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * tools/ops/launch.sh as sh runs it, in a repository of the test's own with a fake Maven and a fake java - never the
 * launcher's worktree or its jar: its refusals, its move to origin/main, the jar built only when what it's built from
 * changed, a failed build, and {@code done}. Slow: a dozen git repositories and launches, about 10 s in all.
 */
@Tag("slow")
class LaunchShTest {

    private static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();

    @TempDir
    Path dir;

    private record Ran(int exit, String out, String err) {
    }

    private static String slash(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private Ran sh(Map<String, String> env, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile());
        builder.environment().keySet().removeIf(k -> k.startsWith("LAUNCH_") || k.startsWith("FAKE_"));
        builder.environment().putAll(env);
        Path err = dir.resolve("stderr");
        builder.redirectError(err.toFile());
        Process p = builder.start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        return new Ran(p.exitValue(), out, Files.readString(err));
    }

    /**
     * A repository {@code origin} of two commits - each a tools/ops/launch.sh, a pom.xml and a launcher/version that says
     * which it is - and its clone {@code launcher} detached at the first; a fake mvn that "builds" the jar as a copy of
     * launcher/version, failing when FAKE_MVN_FAIL is set, and a fake java that prints the jar and its arguments.
     */
    private Path launcher() throws IOException, InterruptedException {
        return launcher(false);
    }

    /** The same, with an objectives/version beside launcher/'s when {@code objectives}: the dispatcher's jar built too. */
    private Path launcher(boolean objectives) throws IOException, InterruptedException {
        Path calls = dir.resolve("calls");
        Files.writeString(dir.resolve("mvn"), "#!/bin/sh\necho \"mvn $*\" >> '" + slash(calls) + "'\n"
                + "if [ -n \"${FAKE_MVN_FAIL:-}\" ]; then echo '[INFO] Scanning'; echo '[ERROR] COMPILATION ERROR : one'; echo '[ERROR] two'; exit 1; fi\n"
                + "if [ \"$4\" = objectives ] && [ -n \"${FAKE_MVN_FAIL_OBJECTIVES:-}\" ]; then echo '[ERROR] objectives broke'; exit 1; fi\n"
                + "m=$4; mkdir -p $m/target && cp $m/version $m/target/$m-0.1.0-SNAPSHOT-app.jar\n");
        Files.writeString(dir.resolve("java"), "#!/bin/sh\necho \"java $*\" >> '" + slash(calls) + "'\ncat \"$2\"\n"
                + "if [ \"$3\" = dispatch ] && [ -n \"${FAKE_DISPATCH_FAIL:-}\" ]; then echo 'dispatch: broke' >&2; exit 1; fi\n"
                + "if [ \"$3\" = dispatch ] && [ -n \"${FAKE_DISPATCH_SLEEP:-}\" ]; then sleep \"$FAKE_DISPATCH_SLEEP\"; fi\nshift 2\n"
                + "echo \"$# $*\"\necho \"stale=${LAUNCH_STALE:-}\"\n");
        Path script = dir.resolve("make.sh");
        Files.writeString(script, "set -e\ng() { git -c user.name=t -c user.email=t@t -c init.defaultBranch=main \"$@\"; }\n"
                + "g init -q origin && cd origin && mkdir -p tools/ops launcher docs && cp '" + slash(OPS.resolve("launch.sh")) + "' tools/ops/\n"
                + "printf 'target/\\n' > .gitignore && printf '* -text\\n' > .gitattributes && echo '<project/>' > pom.xml && echo first > launcher/version && echo a > docs/a.md\n"
                + (objectives ? "mkdir objectives && echo dispatcher > objectives/version\n" : "")
                + "g add . && g commit -q -m first\n"
                + "echo second > launcher/version && g commit -q -am second\n"
                + "cd .. && g clone -q origin launcher && cd launcher && g checkout -q --detach HEAD~1\n");
        assertEquals(0, sh(Map.of(), "sh", slash(script)).exit());
        return dir.resolve("launcher");
    }

    private Map<String, String> fakes() {
        return Map.of("LAUNCH_MVN", slash(dir.resolve("mvn")), "LAUNCH_JAVA", slash(dir.resolve("java")), "OBJECTIVES_STATE",
                slash(dir.resolve("objectives")));
    }

    private String dispatchErr() throws IOException {
        Path err = dir.resolve("objectives").resolve("dispatch.err");
        return Files.exists(err) ? Files.readString(err) : "";
    }

    private Ran launch(Path launcher, Map<String, String> env, String... args) throws IOException, InterruptedException {
        Map<String, String> all = new HashMap<>(fakes());
        all.putAll(env);
        List<String> command = new ArrayList<>(List.of("sh", slash(launcher.resolve("tools/ops/launch.sh"))));
        command.addAll(List.of(args));
        return sh(all, command.toArray(String[]::new));
    }

    private Ran launch(Path launcher) throws IOException, InterruptedException {
        return launch(launcher, Map.of());
    }

    private List<String> calls() throws IOException {
        Path calls = dir.resolve("calls");
        return Files.exists(calls) ? Files.readAllLines(calls) : List.of();
    }

    private void commitToOrigin(String file, String text) throws IOException, InterruptedException {
        Path script = dir.resolve("commit.sh");
        Files.writeString(script, "set -e\ncd origin\necho '" + text + "' > " + file + "\n"
                + "git -c user.name=t -c user.email=t@t commit -q -am '" + file + "'\n");
        assertEquals(0, sh(Map.of(), "sh", slash(script)).exit());
    }

    private void git(Path launcher, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("git", "-C", launcher.toString()));
        command.addAll(List.of(args));
        assertEquals(0, new ProcessBuilder(command).start().waitFor());
    }

    /** Behind origin/main, the launcher moves to it, builds the jar there and runs its pass. */
    @Test
    void itMovesToOriginMainBuildsTheJarAndRunsAPass() throws IOException, InterruptedException {
        Ran ran = launch(launcher());
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), ran);
        assertEquals(List.of("mvn -o -q -pl launcher clean package -DskipTests",
                "java -jar launcher/target/launcher-0.1.0-SNAPSHOT-app.jar pass"), calls());
    }

    /** A tree with changes, or one on a branch, is refused: 1, said, and nothing built or run. */
    @Test
    void itRefusesADirtyTreeOrABranch() throws IOException, InterruptedException {
        Path launcher = launcher();
        Files.writeString(launcher.resolve("stray.txt"), "x");
        Ran dirty = launch(launcher);
        assertEquals(1, dirty.exit(), dirty.toString());
        assertTrue(dirty.err().contains("has changes") && dirty.err().contains("stray.txt"), dirty.toString());
        assertEquals("", dirty.out());
        Files.delete(launcher.resolve("stray.txt"));
        git(launcher, "checkout", "-q", "-b", "work");
        Ran onBranch = launch(launcher);
        assertEquals(1, onBranch.exit(), onBranch.toString());
        assertTrue(onBranch.err().contains("on branch work"), onBranch.toString());
        assertEquals(List.of(), calls());
    }

    @Test
    void itRefusesWhenGitStatusFails() throws IOException, InterruptedException {
        Path launcher = launcher();
        Files.writeString(launcher.resolve(".git/index"), "not an index");
        Ran ran = launch(launcher);
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("git status failed"), ran.toString());
        assertEquals("", ran.out());
    }

    /** A fetch that fails goes on with the tree it has, and says so to the pass. */
    @Test
    void itGoesOnWhenTheFetchFails() throws IOException, InterruptedException {
        Path launcher = launcher();
        git(launcher, "remote", "set-url", "origin", slash(dir.resolve("gone")));
        Ran ran = launch(launcher);
        assertEquals(0, ran.exit(), ran.toString());
        assertEquals("first\n1 pass\nstale=fetch failed\n", ran.out());
    }

    /** The jar is built again only when launcher/ or the root pom.xml differs from what it was built from. */
    @Test
    void itBuildsOnlyWhenTheLauncherOrThePomChanged() throws IOException, InterruptedException {
        Path launcher = launcher();
        launch(launcher);
        assertEquals("second\n1 pass\nstale=\n", launch(launcher).out());
        commitToOrigin("docs/a.md", "b");
        launch(launcher);
        assertEquals(1, calls().stream().filter(c -> c.startsWith("mvn")).count(), "built once: " + calls());
        commitToOrigin("pom.xml", "<project></project>");
        launch(launcher);
        assertEquals(2, calls().stream().filter(c -> c.startsWith("mvn")).count(), "the pom changed: " + calls());
        commitToOrigin("launcher/version", "third");
        assertEquals("third\n1 pass\nstale=\n", launch(launcher).out());
        assertEquals(3, calls().stream().filter(c -> c.startsWith("mvn")).count(), calls().toString());
        assertEquals("", sh(Map.of(), "git", "-C", slash(launcher), "status", "--porcelain").out(), "the build's record is outside git's files");
    }

    /** A build that fails is exit 1 with its first ERROR line, and nothing run; the next launch builds again. */
    @Test
    void aFailedBuildIsExitOneWithItsFirstErrorLine() throws IOException, InterruptedException {
        Path launcher = launcher();
        Ran ran = launch(launcher, Map.of("FAKE_MVN_FAIL", "1"));
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("[ERROR] COMPILATION ERROR : one") && !ran.err().contains("two"), ran.err());
        assertEquals("", ran.out());
        assertFalse(calls().stream().anyMatch(c -> c.startsWith("java")), calls().toString());
        assertEquals("second\n1 pass\nstale=\n", launch(launcher).out());
    }

    /** A tree with no launcher/ at HEAD builds nothing and runs nothing: 1, said. */
    @Test
    void aTreeWithNoLauncherIsRefused() throws IOException, InterruptedException {
        Path launcher = launcher();
        Path script = dir.resolve("drop.sh");
        Files.writeString(script, "set -e\ncd origin\ngit rm -r -q launcher\ngit -c user.name=t -c user.email=t@t commit -q -m drop\n");
        assertEquals(0, sh(Map.of(), "sh", slash(script)).exit());
        Ran ran = launch(launcher);
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("no launcher/ or pom.xml at HEAD"), ran.err());
        assertEquals(List.of(), calls());
    }

    /** {@code done} runs the jar's done with its line as one argument: no fetch, and no refusal of the tree. */
    @Test
    void doneEndsTheSessionWithoutFetchingOrRefusing() throws IOException, InterruptedException {
        Path launcher = launcher();
        launch(launcher);
        git(launcher, "remote", "set-url", "origin", slash(dir.resolve("gone")));
        Files.writeString(launcher.resolve("stray.txt"), "x");
        Ran ran = launch(launcher, Map.of(), "done", "w-20261129T100000Z", "a skeleton at the wall");
        assertEquals(new Ran(0, "second\n3 done w-20261129T100000Z a skeleton at the wall\nstale=\n", ""), ran);
    }

    /**
     * {@code spend} and {@code done} run the jar that is there, built only when there is none: the pass builds, so a
     * session's question never cleans the jar from under a pass that has it open.
     */
    @Test
    void spendAndDoneUseTheJarThereAndBuildOnlyWhenThereIsNone() throws IOException, InterruptedException {
        Path launcher = launcher();
        assertEquals(new Ran(0, "first\n2 spend w-1\nstale=\n", ""), launch(launcher, Map.of(), "spend", "w-1"));
        assertEquals(1, calls().stream().filter(c -> c.startsWith("mvn")).count(), "none there: built once " + calls());
        Files.writeString(launcher.resolve("launcher/target/built-from"), "something else\n");
        assertEquals(new Ran(0, "first\n2 spend w-1\nstale=\n", ""), launch(launcher, Map.of(), "spend", "w-1"));
        assertEquals(new Ran(0, "first\n3 done w-1 found\nstale=\n", ""), launch(launcher, Map.of(), "done", "w-1", "found"));
        assertEquals(1, calls().stream().filter(c -> c.startsWith("mvn")).count(), "the jar there is used: " + calls());
    }

    /** {@code spend} runs the jar's spend as {@code done} does: no fetch, and no refusal of the tree. */
    @Test
    void spendAsksTheJarWithoutFetchingOrRefusing() throws IOException, InterruptedException {
        Path launcher = launcher();
        launch(launcher);
        git(launcher, "remote", "set-url", "origin", slash(dir.resolve("gone")));
        Files.writeString(launcher.resolve("stray.txt"), "x");
        Ran ran = launch(launcher, Map.of(), "spend", "w-20261129T100000Z");
        assertEquals(new Ran(0, "second\n2 spend w-20261129T100000Z\nstale=\n", ""), ran);
    }

    /**
     * Before the pass, the dispatcher's jar is built beside the launcher's and run in shadow: nothing of it reaches
     * stdout, which is the brief's.
     */
    @Test
    void theShadowDispatchRunsBeforeThePassAndNothingOfItReachesStdout() throws IOException, InterruptedException {
        Ran ran = launch(launcher(true));
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), ran);
        assertEquals(List.of("mvn -o -q -pl launcher clean package -DskipTests",
                "mvn -o -q -pl objectives clean package -DskipTests",
                "java -jar objectives/target/objectives-0.1.0-SNAPSHOT-app.jar dispatch --shadow",
                "java -jar launcher/target/launcher-0.1.0-SNAPSHOT-app.jar pass"), calls());
        assertEquals("", dispatchErr());
    }

    /** A shadow that fails leaves the pass to run, what it said in dispatch.err. */
    @Test
    void aShadowThatFailsLeavesThePassToRun() throws IOException, InterruptedException {
        Ran ran = launch(launcher(true), Map.of("FAKE_DISPATCH_FAIL", "1"));
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), ran);
        assertTrue(dispatchErr().contains("dispatch: broke"), dispatchErr());
    }

    /**
     * A dispatcher whose build failed is not built again at the same tree - a failed offline build costs every pass its
     * time - but is once the tree changes.
     */
    @Test
    void aFailedDispatcherBuildIsNotRetriedAtTheSameTree() throws IOException, InterruptedException {
        Path launcher = launcher(true);
        Ran first = launch(launcher, Map.of("FAKE_MVN_FAIL_OBJECTIVES", "1"));
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), first);
        assertTrue(dispatchErr().contains("objectives broke"), dispatchErr());
        Ran second = launch(launcher, Map.of("FAKE_MVN_FAIL_OBJECTIVES", "1"));
        assertEquals(0, second.exit(), second.toString());
        assertEquals(1, calls().stream().filter(c -> c.contains("-pl objectives")).count(), calls().toString());
        assertTrue(dispatchErr().contains("not built again"), dispatchErr());
        commitToOrigin("objectives/version", "fixed");
        launch(launcher);
        assertEquals(2, calls().stream().filter(c -> c.contains("-pl objectives")).count(), calls().toString());
        assertTrue(calls().stream().anyMatch(c -> c.endsWith("dispatch --shadow")), calls().toString());
    }

    /** A shadow that outlives its bound is ended, and the pass runs. */
    @Test
    void aShadowPastItsBoundIsEndedAndThePassRuns() throws IOException, InterruptedException {
        long start = System.nanoTime();
        Ran ran = launch(launcher(true), Map.of("FAKE_DISPATCH_SLEEP", "30", "OBJECTIVES_TIMEOUT", "2"));
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), ran);
        assertTrue(System.nanoTime() - start < java.util.concurrent.TimeUnit.SECONDS.toNanos(25), "the shadow was not ended");
    }

    /** A dispatcher that can't be built - here no objectives/ at HEAD - leaves the pass to run, said in dispatch.err. */
    @Test
    void aDispatcherNotBuiltLeavesThePassToRun() throws IOException, InterruptedException {
        Ran ran = launch(launcher(false));
        assertEquals(new Ran(0, "second\n1 pass\nstale=\n", ""), ran);
        assertTrue(dispatchErr().contains("no objectives/"), dispatchErr());
        assertFalse(calls().stream().anyMatch(c -> c.contains("dispatch")), calls().toString());
    }
}
