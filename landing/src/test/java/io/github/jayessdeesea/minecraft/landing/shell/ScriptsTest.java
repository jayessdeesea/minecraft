package io.github.jayessdeesea.minecraft.landing.shell;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The C3 scripts' decisions, run as sh runs them against a fake {@code java} - never the installed tool, Task Scheduler,
 * C:/mc-state or a real hooks directory: the pre-push hook's source, land.sh's exits, install-landing.sh's dry run.
 */
class ScriptsTest {

    private static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();
    private static final String MAIN = "refs/heads/main";
    private static final String LOCAL = String.format("%040x", 7);
    private static final String REMOTE = String.format("%040x", 6);

    @TempDir
    Path dir;

    /** Where a message file lives: outside the repository, as commit.sh's usage asks. */
    @TempDir
    Path outside;

    private record Ran(int exit, String out) {
    }

    private Ran sh(Path script, Map<String, String> env, String stdin, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("sh", script.toString()));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true);
        // what names the tool is each row's own, never the machine's
        builder.environment().keySet().removeAll(List.of("LANDING_JAR", "LANDING_ARGS"));
        builder.environment().putAll(env);
        Process p = builder.start();
        try (OutputStream in = p.getOutputStream()) {
            in.write(stdin.getBytes(StandardCharsets.UTF_8));
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        return new Ran(p.exitValue(), out);
    }

    /**
     * A fake java, started on a jar ({@code -jar <jar>}) or an argument file ({@code @<file>}): may-push answers MAY_PUSH,
     * land answers 3, no arguments answers usage (PRE, default 2).
     */
    private Path fakeJava() throws IOException {
        Path fake = dir.resolve("java");
        Files.writeString(dir.resolve("javaw"), "#!/bin/sh\nexit 0\n");
        Files.writeString(fake, "#!/bin/sh\necho \"${LANDING_CONFIG-unset}\" > '" + ScratchRepo.slash(dir.resolve("config-env"))
                + "'\necho \"$*\" >> '" + ScratchRepo.slash(dir.resolve("calls")) + "'\n"
                + "case \"$1\" in\n  -jar) shift 2;;\n  @*) shift;;\nesac\n"
                + "case \"$1\" in\n  may-push) exit \"${MAY_PUSH:-1}\";;\n  land) exit 3;;\n  '') exit \"${PRE:-2}\";;\nesac\nexit 9\n");
        return fake;
    }

    private List<String> calls() throws IOException {
        Path calls = dir.resolve("calls");
        return Files.exists(calls) ? Files.readAllLines(calls) : List.of();
    }

    /**
     * The hook refuses an update of main unless may-push says 0, lets every other ref by, and is closed with no tool:
     * started as the installed tool is, on the argument file that names its jar.
     */
    @ParameterizedTest
    @CsvSource({
            // the remote ref pushed, may-push's answer, the args file there -> the hook's exit, may-push asked
            "refs/heads/main, 0, true, 0, true",
            "refs/heads/main, 1, true, 1, true",
            "refs/heads/main, 6, true, 1, true",
            "refs/heads/feature, 1, true, 0, false",
            "refs/queue/20261126T120000Z-0000abcd, 1, true, 0, false",
            "refs/heads/main, 0, false, 1, false",
            "refs/heads/feature, 0, false, 0, false"})
    void thePrePushHookGuardsMainOnly(String ref, String mayPush, boolean args, int exit, boolean asked)
            throws IOException, InterruptedException {
        Path argsFile = dir.resolve("landing.args");
        if (args) {
            Files.writeString(argsFile, "-jar \"C:/x/landing.jar\"\n");
        }
        Ran ran = sh(OPS.resolve("landing-pre-push"), Map.of("LANDING_ARGS", argsFile.toString(), "LANDING_JAVA",
                fakeJava().toString(), "MAY_PUSH", mayPush), "refs/heads/x " + LOCAL + " " + ref + " " + REMOTE + "\n", "origin",
                "url");
        assertEquals(exit, ran.exit(), ran.out());
        assertEquals(asked ? List.of("@" + argsFile + " may-push " + LOCAL + " " + REMOTE) : List.of(), calls());
        if (exit != 0) {
            assertTrue(ran.out().contains("sh C:/mc-state/landing/land.sh <message file>"), ran.out());
        }
    }

    /**
     * LANDING_JAR, which the integrator sets on its push to the jar it runs from, wins over the args file: may-push is the
     * pushing jar's own version, whatever was installed since.
     */
    @ParameterizedTest
    @CsvSource({"0, 0", "1, 1"})
    void theHooksLandingJarFromThePushWins(String mayPush, int exit) throws IOException, InterruptedException {
        Path jarFile = dir.resolve("landing-pushing.jar");
        Files.writeString(jarFile, "a jar");
        Path argsFile = dir.resolve("landing.args");
        Files.writeString(argsFile, "-jar \"C:/x/landing-other.jar\"\n");
        Ran ran = sh(OPS.resolve("landing-pre-push"), Map.of("LANDING_JAR", jarFile.toString(), "LANDING_ARGS",
                argsFile.toString(), "LANDING_JAVA", fakeJava().toString(), "MAY_PUSH", mayPush), "refs/heads/x " + LOCAL + " "
                + MAIN + " " + REMOTE + "\n", "origin", "url");
        assertEquals(exit, ran.exit(), ran.out());
        assertEquals(List.of("-jar " + jarFile + " may-push " + LOCAL + " " + REMOTE), calls());
    }

    /** Several refs in one push: one of them main and refused refuses the push. */
    @Test
    void aPushWithMainAmongOtherRefsIsGuarded() throws IOException, InterruptedException {
        Path argsFile = dir.resolve("landing.args");
        Files.writeString(argsFile, "-jar \"C:/x/landing.jar\"\n");
        String lines = "refs/heads/x " + LOCAL + " refs/heads/feature " + REMOTE + "\nrefs/heads/y " + LOCAL + " " + MAIN + " "
                + REMOTE + "\n";
        assertEquals(1, sh(OPS.resolve("landing-pre-push"), Map.of("LANDING_ARGS", argsFile.toString(), "LANDING_JAVA",
                fakeJava().toString(), "MAY_PUSH", "1"), lines, "origin", "url").exit());
    }

    /**
     * land.sh: no args file, or a java that does not start, is 6 - never 1; started, the tool's own exit, run on the args
     * file - which names the installed jar - with land and land.sh's arguments.
     */
    @ParameterizedTest
    @CsvSource({
            // the args file there, the tool's no-argument answer -> land.sh's exit
            "false, 2, 6",
            "true, 1, 6",
            "true, 6, 6",
            "true, 2, 3"})
    void landShExitsAsTheTableSays(boolean args, String started, int exit) throws IOException, InterruptedException {
        Path argsFile = dir.resolve("landing.args");
        if (args) {
            Files.writeString(argsFile, "-jar \"C:/x/landing.jar\"\n");
        }
        Ran ran = sh(OPS.resolve("land.sh"), Map.of("LANDING_ARGS", argsFile.toString(), "LANDING_JAVA", fakeJava().toString(),
                "PRE", started), "", "message.txt", "--timeout", "1");
        assertEquals(exit, ran.exit(), ran.out());
        if (exit == 3) {
            // the tool finds its config beside its jar (amendment 3, R10): land.sh names neither
            assertEquals(List.of("@" + argsFile, "@" + argsFile + " land message.txt --timeout 1"), calls());
            assertEquals("unset", Files.readString(dir.resolve("config-env")).strip());
        }
        if (!args) {
            assertTrue(ran.out().contains("landing is not installed: no " + argsFile), ran.out());
            assertEquals(List.of(), calls());
        }
    }

    /** A fake schtasks: /query answers TASK_XML if set (the task there), else none; anything else is noted, never run. */
    private Path fakeSchtasks() throws IOException {
        Path fake = dir.resolve("schtasks");
        Files.writeString(fake, "#!/bin/sh\necho \"schtasks $*\" >> '" + ScratchRepo.slash(dir.resolve("calls")) + "'\n"
                + "if [ \"$1\" = /query ]; then [ -n \"$TASK_XML\" ] && { printf '%s\\n' \"$TASK_XML\"; exit 0; }; exit 1; fi\nexit 0\n");
        return fake;
    }

    private Map<String, String> dryRun(Path state, String taskXml) throws IOException {
        Map<String, String> env = new java.util.HashMap<>(Map.of("LANDING_STATE", ScratchRepo.slash(state), "LANDING_WORKTREE",
                ScratchRepo.slash(dir.resolve("landing-worktree")), "LANDING_REF", "HEAD", "LANDING_TASK", "mc-landing-dry-run",
                "LANDING_JAVA", fakeJava().toString(), "LANDING_SCHTASKS", fakeSchtasks().toString()));
        if (taskXml != null) {
            env.put("TASK_XML", taskXml);
        }
        return env;
    }

    /**
     * install-landing.sh --dry-run says every step and makes nothing - no state, worktree, build dir or temp dir - and of
     * Task Scheduler only asks; the build dir it would use is named. Run from this linked worktree, its repo is the main
     * checkout: the common git dir's parent. The task is javaw on the args file that names the installed jar, nothing
     * between (amendment 3, R11; the reinstall that never waits), registered again only when its filled template differs
     * from the last one registered, a running integrator's survival checked; the five questions are said, and the exit 1
     * if any is not yes (R13).
     */
    @Test
    void theInstallsDryRunSaysEveryStepAndMakesNothing() throws IOException, InterruptedException {
        Path state = dir.resolve("state");
        Ran ran = sh(OPS.resolve("install-landing.sh"), dryRun(state, null), "", "--dry-run");
        assertEquals(0, ran.exit(), ran.out());
        String common = new String(new ProcessBuilder("git", "rev-parse", "--path-format=absolute", "--git-common-dir")
                .directory(OPS.toFile()).start().getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        String mainCheckout = ScratchRepo.slash(Path.of(common).getParent());
        for (String said : List.of("in <a new temp dir, made at install>", "would: git worktree add -q --detach",
                "mvn' -o -q -pl landing package -DskipTests", " repo=" + mainCheckout + " ",
                "poke=schtasks /run /tn mc-landing-dry-run", "hook=", " install ",
                ScratchRepo.slash(state) + "/landing.args", "/land.sh", "javaw", "-jar ", "@\"", "landing.args\" integrate",
                "time limit PT210M", "/create /tn mc-landing-dry-run", "/f", "disabled",
                ScratchRepo.slash(state) + "/task.xml", "not registered again", "still running after",
                "whoami /groups", "job-check", "schtasks /run without elevation", "enters its job",
                "git, sh, mvn and java", "exit 1 if any is not yes", "audit")) {
            assertTrue(ran.out().contains(said), "said " + said + ":\n" + ran.out());
        }
        assertFalse(ran.out().contains("landing.jar"), "no jar named landing.jar: " + ran.out());
        assertFalse(ran.out().contains("conhost"), ran.out());
        assertFalse(ran.out().contains("landing-task.cmd"), ran.out());
        assertFalse(Files.exists(state), "no state written");
        assertFalse(Files.exists(dir.resolve("landing-worktree")), "no worktree made");
        assertEquals(List.of("schtasks /query /tn mc-landing-dry-run /xml"), calls(), "Task Scheduler only asked");
    }

    /**
     * An install registers the task again from the template (amendment 3, R12; this row flipped from "never runs, no
     * /create") when the filled template differs from the last registered, or the task is absent: /create /f, enabled
     * if it was there and enabled, else disabled - never /run.
     */
    @ParameterizedTest
    @CsvSource({
            "there-enabled, enabled",
            "there-disabled, disabled",
            "absent, disabled"})
    void everyInstallRegistersTheTaskAgainItsEnabledStateKept(String was, String kept) throws IOException, InterruptedException {
        String xml = switch (was) {
            case "there-enabled" -> "<Task><Settings></Settings></Task>";
            case "there-disabled" -> "<Task><Settings><Enabled>false</Enabled></Settings></Task>";
            default -> null;
        };
        Ran ran = sh(OPS.resolve("install-landing.sh"), dryRun(dir.resolve("state"), xml), "", "--dry-run");
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().contains("would: register mc-landing-dry-run again, " + kept), ran.out());
        assertTrue(ran.out().contains("/create /tn mc-landing-dry-run /xml") && ran.out().contains(" /f"), ran.out());
        assertFalse(ran.out().contains("would: run mc-landing-dry-run"), "the task itself never /run: " + ran.out());
    }

    /** The template's Settings in the order this machine's exports write them (amendment 3, R12). */
    @Test
    void theTemplatesSettingsAreInTheExportsOrder() throws Exception {
        var doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(OPS.resolve("mc-landing.xml").toFile());
        var settings = doc.getElementsByTagName("Settings").item(0).getChildNodes();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < settings.getLength(); i++) {
            if (settings.item(i) instanceof org.w3c.dom.Element e) {
                names.add(e.getTagName());
            }
        }
        assertEquals(List.of("DisallowStartIfOnBatteries", "StopIfGoingOnBatteries", "Enabled", "ExecutionTimeLimit",
                "MultipleInstancesPolicy", "Priority", "StartWhenAvailable"), names);
        // normal priority (operator's decision 1): 4, not the default 7, below normal with low I/O and memory priority
        assertEquals("4", doc.getElementsByTagName("Priority").item(0).getTextContent());
        // one template for the task and its check: the action's arguments filled in at install
        assertEquals("__ARGUMENTS__", doc.getElementsByTagName("Arguments").item(0).getTextContent());
    }

    /**
     * The check task is the task (design section 1): registered /xml from the same template, priority and all, with
     * job-check for integrate, its start a day ahead so only its /run starts it; and five questions, the fifth the
     * priority.
     */
    @Test
    void theCheckTaskIsMadeFromTheTemplateAndAsksTheFifthQuestion() throws IOException, InterruptedException {
        Ran ran = sh(OPS.resolve("install-landing.sh"), dryRun(dir.resolve("state"), null), "", "--dry-run");
        assertEquals(0, ran.exit(), ran.out());
        // the template the commit built holds, not this tree's
        for (String said : List.of("the five questions", "/src/tools/ops/mc-landing.xml again for the check task",
                "job-check", "a day ahead", "/create /tn mc-landing-dry-run-check /xml",
                "5. the task runs at normal priority: asked by the file's priority line")) {
            assertTrue(ran.out().contains(said), "said " + said + ":\n" + ran.out());
        }
        assertFalse(ran.out().contains("/sc once"), "no schtasks /tr task: " + ran.out());
    }

    /** A program the task will need and this machine has not - here mvn - is exit 1 naming it, before anything is made. */
    @Test
    void aMissingProgramIsRefusedBeforeAnythingIsMade() throws IOException, InterruptedException {
        Map<String, String> env = new java.util.HashMap<>(dryRun(dir.resolve("state"), null));
        env.put("LANDING_MVN", "no-such-mvn");
        Ran ran = sh(OPS.resolve("install-landing.sh"), env, "", "--dry-run");
        assertEquals(1, ran.exit(), ran.out());
        assertTrue(ran.out().contains("no-such-mvn"), ran.out());
        assertEquals(List.of(), calls(), "no call made");
    }

    /** LANDING_BUILD holds the build worktree only: the filled XML goes to a temp dir of its own (amendment 3, R12). */
    @Test
    void theFilledXmlGoesToATempDirOfItsOwn() throws IOException, InterruptedException {
        Path build = dir.resolve("build");
        Map<String, String> env = new java.util.HashMap<>(dryRun(dir.resolve("state"), null));
        env.put("LANDING_BUILD", ScratchRepo.slash(build));
        Ran ran = sh(OPS.resolve("install-landing.sh"), env, "", "--dry-run");
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().contains("<a temp dir of its own>/mc-landing.xml"), ran.out());
        assertFalse(ran.out().contains(ScratchRepo.slash(build) + "/mc-landing.xml"), ran.out());
    }

    /** A build dir given must be new or empty - a jar left there is never installed - and an unknown argument is usage. */
    @Test
    void theInstallRefusesAFullBuildDirAndUnknownArguments() throws IOException, InterruptedException {
        Path build = dir.resolve("build");
        Files.createDirectories(build.resolve("src/landing/target"));
        Files.writeString(build.resolve("src/landing/target/landing-0-app.jar"), "a stale jar");
        Map<String, String> env = new java.util.HashMap<>(dryRun(dir.resolve("state"), null));
        env.put("LANDING_BUILD", ScratchRepo.slash(build));
        Ran full = sh(OPS.resolve("install-landing.sh"), env, "");
        assertEquals(1, full.exit(), full.out());
        assertTrue(full.out().contains("is not empty: refused"), full.out());
        assertEquals(List.of(), calls(), "refused before anything ran");
        assertEquals(2, sh(OPS.resolve("install-landing.sh"), env, "", "--dryrun").exit());
        assertEquals(2, sh(OPS.resolve("install-landing.sh"), env, "", "--dry-run", "more").exit());
    }

    /** The hook reads a last line with no newline: a push of main given so is guarded all the same. */
    @Test
    void theHookReadsALastLineWithNoNewline() throws IOException, InterruptedException {
        Path argsFile = dir.resolve("landing.args");
        Files.writeString(argsFile, "-jar \"C:/x/landing.jar\"\n");
        Ran ran = sh(OPS.resolve("landing-pre-push"), Map.of("LANDING_ARGS", argsFile.toString(), "LANDING_JAVA",
                fakeJava().toString(), "MAY_PUSH", "1"), "refs/heads/x " + LOCAL + " " + MAIN + " " + REMOTE, "origin", "url");
        assertEquals(1, ran.exit(), ran.out());
        assertEquals(List.of("@" + argsFile + " may-push " + LOCAL + " " + REMOTE), calls());
    }

    /** A fake land.sh: notes its arguments, exits LAND_EXIT. */
    private Path fakeLand() throws IOException {
        Path fake = dir.resolve("land.sh");
        Files.writeString(fake, "#!/bin/sh\necho \"$*\" >> '" + ScratchRepo.slash(dir.resolve("calls")) + "'\nexit \"$LAND_EXIT\"\n");
        return fake;
    }

    /** This test's dir a git repository of {@code commits} empty commits, as commit.sh's cwd. */
    private void repoOf(int commits) throws IOException, InterruptedException {
        Path script = dir.resolve("make-repo.sh");
        Files.writeString(script, "git init -q . && i=0; while [ $i -lt " + commits + " ]; do i=$((i + 1)); "
                + "git -c user.name=t -c user.email=t@t commit -q --allow-empty -m c$i || exit 1; done\n");
        assertEquals(0, sh(script, Map.of(), "").exit());
    }

    /** commit.sh with a fake land.sh exiting {@code exit}, the reports read from an empty dir unless one is given. */
    private Ran commitSh(String exit, Map<String, String> more, String... args) throws IOException, InterruptedException {
        Path reports = dir.resolve("reports");
        Files.createDirectories(reports);
        Map<String, String> env = new java.util.HashMap<>(Map.of("LANDING_LAND", ScratchRepo.slash(fakeLand()), "LAND_EXIT", exit,
                "REPORTS_WORKTREE", ScratchRepo.slash(reports)));
        env.putAll(more);
        return sh(OPS.resolve("commit.sh"), env, "", args);
    }

    /** commit.sh with no landing installed: 6, naming where land.sh would be; nothing called. */
    @Test
    void commitShWithNoLandingInstalledIsSix() throws IOException, InterruptedException {
        String none = ScratchRepo.slash(dir.resolve("no-such/land.sh"));
        Ran ran = sh(OPS.resolve("commit.sh"), Map.of("LANDING_LAND", none), "", "m.txt");
        assertEquals(6, ran.exit(), ran.out());
        assertTrue(ran.out().contains(none), ran.out());
        assertEquals(List.of(), calls());
    }

    /** Every exit of land.sh but 0 is commit.sh's own, and no count follows it. */
    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4", "5", "6"})
    void commitShExitsAsLandDoes(int exit) throws IOException, InterruptedException {
        repoOf(8);
        Ran ran = commitSh(String.valueOf(exit), Map.of(), "m.txt");
        assertEquals(exit, ran.exit(), ran.out());
        assertFalse(ran.out().lines().anyMatch(l -> l.strip().equals("8")), ran.out());
        assertFalse(ran.out().contains("is due"), ran.out());
        assertFalse(ran.out().contains("the slowest tests"), ran.out());
    }

    /** commit.sh passes its arguments to land.sh untouched. */
    @Test
    void commitShPassesItsArgumentsThrough() throws IOException, InterruptedException {
        assertEquals(3, commitSh("3", Map.of(), "m.txt", "--timeout", "1").exit());
        assertEquals(List.of("m.txt --timeout 1"), calls());
    }

    /** VERIFY_WORKTREE is said to be unread, and the landing goes on. */
    @Test
    void commitShSaysVerifyWorktreeIsNotRead() throws IOException, InterruptedException {
        Ran ran = commitSh("3", Map.of("VERIFY_WORKTREE", ScratchRepo.slash(dir.resolve("verify"))), "m.txt");
        assertEquals(3, ran.exit(), ran.out());
        assertTrue(ran.out().contains("VERIFY_WORKTREE is not read"), ran.out());
        assertEquals(List.of("m.txt"), calls());
    }

    /** This test's dir a repository holding the items committed, and a message file outside it naming {@code named}. */
    private String itemsAndMessage(Map<String, String> items, String body, String... named) throws IOException, InterruptedException {
        repoOf(1);
        for (Map.Entry<String, String> item : items.entrySet()) {
            Files.createDirectories(dir.resolve(item.getKey()).getParent());
            Files.writeString(dir.resolve(item.getKey()), item.getValue());
        }
        Path script = dir.resolve("add-items.sh");
        Files.writeString(script, "git add -A . ':!add-items.sh' ':!make-repo.sh' && git -c user.name=t -c user.email=t@t commit -q -m items\n");
        assertEquals(0, sh(script, Map.of(), "").exit());
        StringBuilder message = new StringBuilder("A change\n\n").append(body);
        for (String item : named) {
            message.append("Backlog-Item: ").append(item).append('\n');
        }
        Path file = outside.resolve("m.txt");
        Files.writeString(file, message.toString());
        return ScratchRepo.slash(file);
    }

    private static String item(String front) {
        return "---\n" + front + "priority: P1\n---\n\n# An item\n";
    }

    /**
     * A message naming items is checked before land.sh is called: each names a tracked item under backlog/, or one this
     * change deletes, whose front matter has a lifecycle status and, in-progress, a stream. Otherwise 7, land never called.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "status: in-progress\\nstream: claude/x\\n | backlog/a.md | 3 | ''",
            "status: \"landed\"\\n                    | backlog/a.md | 3 | ''",
            "status: ready  # a comment\\n            | backlog/a.md | 3 | ''",
            "status: in-progress\\n                   | backlog/a.md | 7 | no stream",
            "status: in-progress\\nstream: \\n        | backlog/a.md | 7 | no stream",
            "status: doing\\n                         | backlog/a.md | 7 | none of the lifecycle's",
            "priority: P2\\n                          | backlog/a.md | 7 | no status",
            "status: ready\\n                         | backlog/b.md | 7 | not tracked",
            "status: ready\\n                         | docs/a.md    | 7 | not a backlog item",
            "status: ready\\n                         | backlog/README.md | 7 | not a backlog item",
            "status: ready2\\n | backlog/a.md | 7 | none of the lifecycle's",
            "status: ready or blocked\\n | backlog/a.md | 7 | no status",
            "status: in-progress\\nstream: ~\\n | backlog/a.md | 7 | no stream",
            "status: ready\\n | backlog/*.md | 7 | not a backlog item",
            "status: ready\\n | backlog/a.md (step 2) | 7 | not a backlog item"})
    void commitShChecksTheItemsItsMessageNames(String front, String named, int exit, String said)
            throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item(front.replace("\\n", "\n")),
                "backlog/README.md", "# backlog\n"), "", named);
        Files.writeString(dir.resolve("backlog/b.md"), item("status: ready\n"));
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(exit, ran.exit(), ran.out());
        assertTrue(ran.out().contains(said), ran.out());
        assertEquals(exit == 7 ? List.of() : List.of(message), calls());
        if (exit == 7) {
            assertTrue(ran.out().contains("nothing committed, nothing queued"), ran.out());
        }
    }

    /** An item this change deletes is at the commit as a deletion: no front matter to read, and land is called. */
    @Test
    void commitShTakesAnItemTheChangeDeletes() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: landed\n")), "", "backlog/a.md");
        Files.delete(dir.resolve("backlog/a.md"));
        assertEquals(3, commitSh("3", Map.of(), message).exit());
        assertEquals(List.of(message), calls());
    }

    /** An item this change deletes with git rm - gone from the index, still at HEAD - is a deletion too. */
    @Test
    void commitShTakesAnItemTheChangeRemovesFromTheIndex() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: landed\n")), "", "backlog/a.md");
        Path rm = dir.resolve("rm.sh");
        Files.writeString(rm, "git rm -q backlog/a.md\n");
        assertEquals(0, sh(rm, Map.of(), "").exit());
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(3, ran.exit(), ran.out());
        assertEquals(List.of(message), calls());
    }

    /** Front matter never closed by a second --- is none, whatever its lines say. */
    @Test
    void commitShRefusesFrontMatterNeverClosed() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", "---\npriority: P1\n\n# never closed\nstatus: ready\n"), "",
                "backlog/a.md");
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(7, ran.exit(), ran.out());
        assertTrue(ran.out().contains("no front matter"), ran.out());
        assertEquals(List.of(), calls());
    }

    /** An empty Backlog-Item: trailer names nothing: 7, said as that. */
    @Test
    void commitShRefusesAnEmptyBacklogItem() throws IOException, InterruptedException {
        Path file = outside.resolve("m.txt");
        Files.writeString(file, "A change\n\nBacklog-Item:\n");
        repoOf(1);
        Ran ran = commitSh("3", Map.of(), ScratchRepo.slash(file));
        assertEquals(7, ran.exit(), ran.out());
        assertTrue(ran.out().contains("names nothing"), ran.out());
        assertEquals(List.of(), calls());
    }

    /** A directory given as the message is no message: passed to land as before, with nothing said first. */
    @Test
    void commitShTakesADirectoryAsNoMessage() throws IOException, InterruptedException {
        Ran ran = commitSh("3", Map.of(), ScratchRepo.slash(outside));
        assertEquals(3, ran.exit(), ran.out());
        assertEquals("", ran.out().strip());
        assertEquals(List.of(ScratchRepo.slash(outside)), calls());
    }

    /** Two items, one fit and one not: 7, the unfit one named. */
    @Test
    void commitShChecksEachItemNamed() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: ready\n"),
                "backlog/c.md", item("status: in-progress\n")), "", "backlog/a.md", "backlog/c.md");
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(7, ran.exit(), ran.out());
        assertTrue(ran.out().contains("backlog/c.md: in-progress with no stream"), ran.out());
        assertFalse(ran.out().contains("backlog/a.md:"), ran.out());
        assertEquals(List.of(), calls());
    }

    /** A Backlog-Item: line git doesn't read as a trailer - a paragraph follows it - is 7, not a message with no item. */
    @Test
    void commitShRefusesABacklogItemLineThatIsNoTrailer() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: ready\n")),
                "Backlog-Item: backlog/a.md\n\nA last paragraph.\n");
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(7, ran.exit(), ran.out());
        assertTrue(ran.out().contains("does not read as a trailer"), ran.out());
        assertEquals(List.of(), calls());
    }

    /** A misplaced Backlog-Item: line is 7 though a real trailer follows: every such line is read, not only the last. */
    @Test
    void commitShRefusesAMisplacedLineBesideARealTrailer() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: ready\n")),
                "Backlog-Item: backlog/bad.md\n\nA paragraph.\n\n", "backlog/a.md");
        Ran ran = commitSh("3", Map.of(), message);
        assertEquals(7, ran.exit(), ran.out());
        assertTrue(ran.out().contains("does not read as a trailer"), ran.out());
        assertEquals(List.of(), calls());
    }

    /** --detach with no item is usage (2), land never called; with a fit item it is passed through, and 0 says no count. */
    @Test
    void commitShDetachesOnlyAMessageNamingItsItem() throws IOException, InterruptedException {
        String none = itemsAndMessage(Map.of("backlog/a.md", item("status: ready\n")), "");
        Ran refused = commitSh("0", Map.of(), none, "--detach");
        assertEquals(2, refused.exit(), refused.out());
        assertTrue(refused.out().contains("--detach lands only a message that names its item"), refused.out());
        assertEquals(List.of(), calls());

        Path named = outside.resolve("m.txt");
        Files.writeString(named, "A change\n\nBacklog-Item: backlog/a.md\n");
        String message = ScratchRepo.slash(named);
        Ran ran = commitSh("0", Map.of(), "--detach", message);
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(List.of("--detach " + message), calls());
        assertFalse(ran.out().lines().anyMatch(l -> l.strip().equals("2")), ran.out());
        assertFalse(ran.out().contains("is due"), ran.out());
        assertFalse(ran.out().contains("the slowest tests"), ran.out());
    }

    /** --detach after the message file, as land takes it too: passed through, and nothing follows its 0. */
    @Test
    void commitShDetachesWithTheFlagAfterTheMessage() throws IOException, InterruptedException {
        String message = itemsAndMessage(Map.of("backlog/a.md", item("status: ready\n")), "", "backlog/a.md");
        Ran ran = commitSh("0", Map.of(), message, "--detach");
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(List.of(message + " --detach"), calls());
        assertFalse(ran.out().contains("is due"), ran.out());
        assertFalse(ran.out().contains("the slowest tests"), ran.out());
    }

    /** Landed (0): the count on main, and what due.sh says is due there - a refactor at 8, a profile at 16, none at 7. */
    @ParameterizedTest
    @CsvSource({
            "7, ''",
            "8, a refactor pass is due",
            "16, a profile is due"})
    void commitShLandedSaysTheCountAndWhatIsDue(int commits, String due) throws IOException, InterruptedException {
        repoOf(commits);
        Ran ran = commitSh("0", Map.of(), "m.txt");
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().lines().anyMatch(l -> l.strip().equals(String.valueOf(commits))), ran.out());
        if (due.isEmpty()) {
            assertFalse(ran.out().contains("is due"), ran.out());
        } else {
            assertTrue(ran.out().contains("commit " + commits + ": " + due), ran.out());
        }
    }

    /**
     * This test's dir a git repository of {@code commits} empty commits, those {@code marks} names - {@code <count>:<kinds>},
     * {@code ;} between them, the kinds {@code +} between them - with a last paragraph of a {@code Schedule:} trailer a
     * kind; {@code <count>:<kind>/} puts a later paragraph under it, so it is no trailer.
     */
    private void repoMarked(int commits, String marks) throws IOException, InterruptedException {
        Map<Integer, String> marked = new java.util.HashMap<>();
        for (String mark : marks.split(";")) {
            if (!mark.isBlank()) {
                String[] at = mark.strip().split(":");
                marked.put(Integer.parseInt(at[0]), at[1]);
            }
        }
        StringBuilder script = new StringBuilder("git init -q . || exit 1\n");
        for (int i = 1; i <= commits; i++) {
            StringBuilder message = new StringBuilder(" -m c" + i);
            String kinds = marked.get(i);
            if (kinds != null) {
                boolean above = kinds.endsWith("/");
                List<String> trailers = new ArrayList<>();
                for (String kind : kinds.replace("/", "").split("[+]")) {
                    trailers.add("Schedule: " + kind);
                }
                message.append(" -m '").append(String.join("\n", trailers)).append("\nCo-Authored-By: t <t@t>'");
                if (above) {
                    message.append(" -m later");
                }
            }
            script.append("git -c user.name=t -c user.email=t@t commit -q --allow-empty").append(message).append(" || exit 1\n");
        }
        Path make = dir.resolve("make-repo.sh");
        Files.writeString(make, script.toString());
        assertEquals(0, sh(make, Map.of(), "").exit());
    }

    /**
     * due.sh: a profile due from a multiple of 16 reached, a pass from 8 past one, each until a commit at or past it is
     * marked taken by its trailer - in the message's last paragraph - and each said once, with the latest count due.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "7  | ''                     | ''",
            "8  | ''                     | commit 8: a refactor pass is due, since commit 8",
            "9  | 8:refactor-pass        | ''",
            "9  | 9:refactor-pass        | ''",
            "15 | 7:refactor-pass        | commit 15: a refactor pass is due, since commit 8",
            "9  | 8:refactor-pass/       | commit 9: a refactor pass is due, since commit 8",
            "16 | 8:refactor-pass        | commit 16: a profile is due, since commit 16",
            "17 | 16:profile+refactor-pass | ''",
            "40 | 17:profile;25:refactor-pass | commit 40: a profile is due, since commit 32;commit 40: a refactor pass is due, since commit 40",
            "40 | 33:profile;40:refactor-pass | ''",
            "40 | 33:refactor-pass;34:profile | commit 40: a refactor pass is due, since commit 40"})
    void dueShSaysWhatIsDueAndSinceWhichCount(int commits, String marks, String due) throws IOException, InterruptedException {
        repoMarked(commits, marks);
        Ran ran = sh(OPS.resolve("due.sh"), Map.of(), "", "HEAD");
        assertEquals(0, ran.exit(), ran.out());
        List<String> said = ran.out().lines().map(l -> l.replaceFirst(" [(]docs/.*", "")).toList();
        assertEquals(due.isEmpty() ? List.of() : List.of(due.split(";")), said, ran.out());
    }

    /** due.sh with no commit given reads origin/main, not the worktree's HEAD: a mark not yet on main takes nothing. */
    @Test
    void dueShReadsMainByDefault() throws IOException, InterruptedException {
        repoMarked(17, "17:profile");
        Path ref = dir.resolve("ref.sh");
        Files.writeString(ref, "git update-ref refs/remotes/origin/main HEAD~1\n");
        assertEquals(0, sh(ref, Map.of(), "").exit());
        Ran ran = sh(OPS.resolve("due.sh"), Map.of(), "");
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(List.of("commit 16: a profile is due, since commit 16", "commit 16: a refactor pass is due, since commit 8"),
                ran.out().lines().map(l -> l.replaceFirst(" [(]docs/.*", "")).toList(), ran.out());
    }

    /**
     * due.sh reads a trailer whole, as git does: one folded onto a second line is that value unfolded, not its first line;
     * and only main's own line of commits, not a side branch merged into it, whatever their dates.
     */
    @Test
    void dueShReadsFoldedTrailersWholeAndTheFirstParentsOnly() throws IOException, InterruptedException {
        Path make = dir.resolve("make-repo.sh");
        Files.writeString(make, String.join("\n",
                "git init -q . || exit 1",
                "c() { git -c user.name=t -c user.email=t@t commit -q --allow-empty \"$@\" || exit 1; }",
                "i=0; while [ $i -lt 7 ]; do i=$((i + 1)); c -m c$i; done",
                "c -m c8 -m 'Schedule: refactor-pass",
                "  extra'",
                "i=8; while [ $i -lt 15 ]; do i=$((i + 1)); c -m c$i; done",
                "c -m c16 -m 'Schedule: profile'",
                "git checkout -q -b side HEAD~15",
                "GIT_COMMITTER_DATE='2099-01-01T00:00:00Z' c -m side -m 'Schedule: profile'",
                "git checkout -q -",
                "git -c user.name=t -c user.email=t@t merge -q --no-ff --no-edit side || exit 1",
                ""));
        assertEquals(0, sh(make, Map.of(), "").exit());
        Ran ran = sh(OPS.resolve("due.sh"), Map.of(), "", "HEAD");
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(List.of("commit 18: a refactor pass is due, since commit 8"),
                ran.out().lines().map(l -> l.replaceFirst(" [(]docs/.*", "")).toList(), ran.out());
    }

    /** due.sh at a commit given reads that commit's count and history, not the branch's tip. */
    @Test
    void dueShReadsTheCommitGiven() throws IOException, InterruptedException {
        repoMarked(20, "18:refactor-pass");
        Ran ran = sh(OPS.resolve("due.sh"), Map.of(), "", "HEAD~4");
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(List.of("commit 16: a profile is due, since commit 16", "commit 16: a refactor pass is due, since commit 8"),
                ran.out().lines().map(l -> l.replaceFirst(" [(]docs/.*", "")).toList(), ran.out());
    }

    /** Landed (0): the last verify's slowest tests, and none of hotspots.sh's other sections. */
    @Test
    void commitShLandedSaysTheSlowestTestsAlone() throws IOException, InterruptedException {
        repoOf(1);
        Path surefire = dir.resolve("reports/m/target/surefire-reports");
        Files.createDirectories(surefire);
        Files.writeString(surefire.resolve("TEST-a.xml"), "<testsuite><testcase name=\"t\" classname=\"p.C\" time=\"1.5\"/>"
                + "</testsuite>\n");
        Ran ran = commitSh("0", Map.of(), "m.txt");
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().contains("the slowest tests") && ran.out().contains("1.5 C.t"), ran.out());
        for (String other : List.of("churn x size", "returned to", "changed together", "lines over 200")) {
            assertFalse(ran.out().contains(other), other + ":\n" + ran.out());
        }
    }

    /** hotspots.sh --slowest with no reports says so, and is 0. */
    @Test
    void theSlowestWithNoReportsSaysSo() throws IOException, InterruptedException {
        Path reports = dir.resolve("reports");
        Files.createDirectories(reports);
        Ran ran = sh(OPS.resolve("hotspots.sh"), Map.of("REPORTS_WORKTREE", ScratchRepo.slash(reports)), "", "--slowest");
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().contains("no surefire reports under " + ScratchRepo.slash(reports)), ran.out());
        assertFalse(ran.out().contains("churn x size"), "the slowest alone: " + ran.out());
    }

    /** verify.sh's run: its exit, its stderr, whether the module's classes were cleaned, and Maven's arguments. */
    private record Verified(int exit, String err, boolean cleaned, String mvn) {
    }

    /**
     * verify.sh in a scratch repo of its own, a fake {@code mvn} first on the PATH writing its arguments to mvn-args and
     * exiting MVN_EXIT, and a module's classes there to be cleaned; no VERIFY_ variable but those given.
     */
    private Verified verifySh(Map<String, String> more) throws IOException, InterruptedException {
        Path repo = dir.resolve("repo");
        Files.createDirectories(repo.resolve("tools/ops"));
        Files.copy(OPS.resolve("verify.sh"), repo.resolve("tools/ops/verify.sh"));
        Path classes = Files.createDirectories(repo.resolve("m/target/classes"));
        Files.writeString(classes.resolve("A.class"), "");
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Files.writeString(bin.resolve("mvn"), "#!/bin/sh\necho \"$*\" > '" + ScratchRepo.slash(dir.resolve("mvn-args"))
                + "'\nexit \"${MVN_EXIT:-0}\"\n");
        Path init = dir.resolve("init.sh");
        Files.writeString(init, "cd '" + ScratchRepo.slash(repo) + "' && git init -q .\n");
        assertEquals(0, sh(init, Map.of(), "").exit());
        ProcessBuilder builder = new ProcessBuilder("sh", repo.resolve("tools/ops/verify.sh").toString())
                .directory(repo.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Map<String, String> env = builder.environment();
        env.keySet().removeIf(k -> k.toUpperCase(java.util.Locale.ROOT).startsWith("VERIFY_"));
        String path = env.keySet().stream().filter(k -> k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        env.put(path, bin + java.io.File.pathSeparator + env.getOrDefault(path, ""));
        env.putAll(more);
        Process p = builder.start();
        p.getOutputStream().close();
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        Path args = dir.resolve("mvn-args");
        return new Verified(p.exitValue(), err, !Files.exists(classes),
                Files.exists(args) ? Files.readString(args).strip() : "not run");
    }

    /** verify.sh's scope is Maven's arguments: unset or whole the whole suite, build no tests, tests the ones named. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // VERIFY_SCOPE, VERIFY_TESTS ('-' unset) -> Maven's arguments
            "-     | -       | -o verify -fae",
            "whole | -       | -o verify -fae",
            "whole | A       | -o verify -fae",
            "build | -       | -o verify -fae -DskipTests",
            "tests | A,p.q.B | -o verify -fae -Dtest=A,p.q.B -Dsurefire.failIfNoSpecifiedTests=false"})
    void verifyShRunsTheScopesCommand(String scope, String tests, String mvn) throws IOException, InterruptedException {
        Map<String, String> env = new java.util.HashMap<>();
        if (!scope.equals("-")) {
            env.put("VERIFY_SCOPE", scope);
        }
        if (!tests.equals("-")) {
            env.put("VERIFY_TESTS", tests);
        }
        assertEquals(new Verified(0, "", true, mvn), verifySh(env));
    }

    /** verify.sh's exit is Maven's. */
    @Test
    void verifyShExitsAsMavenDoes() throws IOException, InterruptedException {
        assertEquals(1, verifySh(Map.of("MVN_EXIT", "1")).exit());
    }

    /** A scope verify.sh does not know, or tests naming none, is a misuse: 2, said on stderr, nothing cleaned or run. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // VERIFY_SCOPE, VERIFY_TESTS ('-' unset)
            "bogus | -",
            "WHOLE | -",
            "tests | -",
            "tests | ''",
            "tests | ' '",
            "tests | ','",
            "tests | ', ,'"})
    void verifyShRefusesAMisusedScope(String scope, String tests) throws IOException, InterruptedException {
        Map<String, String> env = new java.util.HashMap<>(Map.of("VERIFY_SCOPE", scope));
        if (!tests.equals("-")) {
            env.put("VERIFY_TESTS", tests);
        }
        Verified v = verifySh(env);
        assertEquals(2, v.exit(), v.toString());
        assertTrue(v.err().contains("VERIFY_"), v.err());
        assertFalse(v.cleaned(), "classes kept");
        assertEquals("not run", v.mvn());
    }

    /** A misuse is also said in VERIFY_LOG, the one output the queue's verifier reads. */
    @Test
    void verifyShSaysAMisuseInTheLog() throws IOException, InterruptedException {
        Path log = dir.resolve("state/verify.log");
        Files.createDirectories(log.getParent());
        Verified v = verifySh(Map.of("VERIFY_SCOPE", "bogus", "VERIFY_LOG", ScratchRepo.slash(log)));
        assertEquals(2, v.exit(), v.toString());
        assertTrue(Files.exists(log) && Files.readString(log).strip().equals(v.err().strip()),
                (Files.exists(log) ? Files.readString(log) : "no log") + " / " + v.err());
    }
}
