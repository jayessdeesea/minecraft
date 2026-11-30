package io.github.jayessdeesea.minecraft.landing.shell;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code land}'s arguments (backlog/objective-lifecycle.md, commit 3a): a message file, then {@code --timeout <minutes>}
 * or {@code --detach} in any order; both at once, a timeout with no or a bad value, no file, two files or a flag it does
 * not know are usage.
 */
class LandArgsTest {

    private static LandArgs parse(String... args) {
        return LandArgs.parse(List.of(args));
    }

    private static void usage(String... args) {
        assertThrows(IllegalArgumentException.class, () -> parse(args), String.join(" ", args));
    }

    @Test
    void aFileAlone() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.empty(), false), parse("m.txt"));
    }

    @Test
    void aFileAndATimeout() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.of(Duration.ofMinutes(30)), false),
                parse("m.txt", "--timeout", "30"));
    }

    @Test
    void aTimeoutBeforeTheFile() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.of(Duration.ofMinutes(30)), false),
                parse("--timeout", "30", "m.txt"));
    }

    @Test
    void aTimeoutOfNoneIsAQueueingOnly() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.of(Duration.ZERO), false),
                parse("m.txt", "--timeout", "0"));
    }

    @Test
    void aFileThenDetach() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.empty(), true), parse("m.txt", "--detach"));
    }

    @Test
    void detachThenAFile() {
        assertEquals(new LandArgs(Path.of("m.txt"), Optional.empty(), true), parse("--detach", "m.txt"));
    }

    @Test
    void detachWithATimeoutIsUsage() {
        usage("m.txt", "--detach", "--timeout", "30");
        usage("--timeout", "30", "--detach", "m.txt");
    }

    @Test
    void aTimeoutWithNoValueIsUsage() {
        usage("m.txt", "--timeout");
    }

    @Test
    void aTimeoutWithABadValueIsUsage() {
        usage("m.txt", "--timeout", "soon");
        usage("m.txt", "--timeout", "-1");
        usage("m.txt", "--timeout", "--detach");
    }

    @Test
    void twoTimeoutsIsUsage() {
        usage("m.txt", "--timeout", "3", "--timeout", "4");
    }

    @Test
    void twoDetachesIsUsage() {
        usage("m.txt", "--detach", "--detach");
    }

    @Test
    void noFileIsUsage() {
        usage();
        usage("--detach");
        usage("--timeout", "30");
    }

    @Test
    void twoFilesIsUsage() {
        usage("m.txt", "n.txt");
        usage("m.txt", "n.txt", "--detach");
    }

    @Test
    void anUnknownFlagIsUsage() {
        usage("m.txt", "--frob");
        usage("m.txt", "--frob", "3");
        usage("m.txt", "-d");
    }
}
