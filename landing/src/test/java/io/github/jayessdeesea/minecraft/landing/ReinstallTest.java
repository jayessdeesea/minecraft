package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A waiter's answer to a journal line it cannot read (the reinstall that never waits): 5, land again, only when it runs
 * from a jar and the args file names another; everything else is the fault it was, 6.
 */
class ReinstallTest {

    private static final EntryId ID = EntryId.parse("20261128T120000Z-0000abcd");

    private static Optional<String> of(String path) {
        return path.equals("-") ? Optional.empty() : Optional.of(path);
    }

    @ParameterizedTest
    @CsvSource({
            // the waiter's own jar, the jar landing.args names ('-' none: absent, unreadable or not in form) -> exit
            "C:\\mc-state\\landing\\landing-a.jar, C:/mc-state/landing/landing-b.jar, 5",
            "C:\\mc-state\\landing\\landing-a.jar, C:/mc-state/landing/landing-a.jar, 6",
            "C:\\mc-state\\landing\\landing-a.jar, c:/MC-STATE/landing/LANDING-A.JAR, 6",
            "C:\\mc-state\\landing\\landing-a.jar, -, 6",
            "-, C:/mc-state/landing/landing-b.jar, 6",
            "-, -, 6",
            // the jar named since deleted: still 5 - the next land then fails loud as 6, in land.sh
            "C:\\mc-state\\landing\\landing-a.jar, C:/mc-state/landing/landing-gone.jar, 5",
            // a process started before the args file, on the old jar
            "C:\\mc-state\\landing\\landing.jar, C:/mc-state/landing/landing-b.jar, 5"})
    void theWaitersAnswer(String own, String named, int exit) {
        Reinstall.Answer answer = Reinstall.answer(of(own), of(named), ID, "not a journal record: 'x'");
        assertEquals(exit, answer.exit());
        if (exit == ExitCode.LAND_AGAIN) {
            assertEquals("landing was reinstalled (" + InstalledJar.fileName(named) + ") since this wait began on "
                    + InstalledJar.fileName(own) + ": land again; " + ID + " is still queued", answer.said());
        } else {
            assertEquals("not a journal record: 'x'", answer.said());
        }
    }
}
