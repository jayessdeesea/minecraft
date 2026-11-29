package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The installed jar's names and its one home, landing.args: what is written reads back, and nothing else does. */
class InstalledJarTest {

    private static final Sha A = Sha.parse(String.format("%040x", 10));

    @Test
    void aJarIsNamedByTheCommitItWasBuiltFrom() {
        assertEquals("landing-" + A.value() + ".jar", InstalledJar.name(A));
        assertEquals(Optional.of(A), InstalledJar.builtFrom(InstalledJar.name(A)));
    }

    /** Only the name {@link InstalledJar#name} writes has a commit: the jar from before the args file has none. */
    @ParameterizedTest
    @ValueSource(strings = {"landing.jar", "landing-.jar", "landing-abc.jar", "landing-000000000000000000000000000000000000000A.jar",
            "landing-000000000000000000000000000000000000000a.jar.new", "other-000000000000000000000000000000000000000a.jar",
            "config", "landing.args"})
    void anyOtherNameHasNoCommit(String name) {
        assertEquals(Optional.empty(), InstalledJar.builtFrom(name));
    }

    /** The args text: one line, the path quoted and in forward slashes, read back as written - a space in it kept. */
    @ParameterizedTest
    @CsvSource({
            "C:/mc-state/landing/landing-a.jar, C:/mc-state/landing/landing-a.jar",
            "C:\\mc-state\\landing\\landing-a.jar, C:/mc-state/landing/landing-a.jar",
            "C:/Program Files/landing/landing-a.jar, C:/Program Files/landing/landing-a.jar"})
    void theArgsTextReadsBackAsWritten(String jar, String read) {
        String text = InstalledJar.argsText(jar);
        assertEquals("-jar \"" + read + "\"\n", text);
        assertEquals(Optional.of(read), InstalledJar.named(text));
    }

    /** Strict: anything not in the written form names no jar. */
    @ParameterizedTest
    @ValueSource(strings = {"", "-jar \"C:/x/landing-a.jar\"", "-jar \"C:/x/landing-a.jar\"\r\n", "-jar C:/x/landing-a.jar\n",
            "-jar \"C:\\x\\landing-a.jar\"\n", "-jar \"\"\n", " -jar \"C:/x/landing-a.jar\"\n", "-jar \"C:/x/a.jar\"\n\n",
            "-jar \"C:/x/a.jar\" integrate\n", "-Xmx1g -jar \"C:/x/a.jar\"\n"})
    void anyOtherTextNamesNoJar(String text) {
        assertEquals(Optional.empty(), InstalledJar.named(text));
    }

    @Test
    void aPathWithAQuoteIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> InstalledJar.argsText("C:/x\"y/landing-a.jar"));
    }

    @Test
    void twoPathsAreOneFileWhateverTheirSlashesAndCase() {
        assertTrue(InstalledJar.same("C:\\mc-state\\landing\\landing-a.jar", "c:/MC-STATE/landing/LANDING-A.JAR"));
        assertFalse(InstalledJar.same("C:/mc-state/landing/landing-a.jar", "C:/mc-state/landing/landing-b.jar"));
        assertEquals("landing-a.jar", InstalledJar.fileName("C:\\mc-state/landing\\landing-a.jar"));
    }
}
