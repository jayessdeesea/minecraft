package io.github.jayessdeesea.minecraft.app;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A test reads the lines it said, on its own thread - never another test's, run at once. */
class LogLinesTest {

    private static final Logger LOG = (Logger) LogManager.getLogger(LogLinesTest.class);

    /** L1: a line logged on another thread while it's open isn't caught. */
    @Test
    void aLineFromAnotherThreadIsNotCaught() throws InterruptedException {
        String line = "elsewhere " + UUID.randomUUID();
        try (LogLines lines = new LogLines(LogLinesTest.class)) {
            Thread other = new Thread(() -> LOG.info(line));
            other.start();
            other.join();
            assertEquals(List.of(), lines.containing(line));
        }
    }

    /** L3: opened and closed on a class, it leaves the class's lines going where the test config sends them. */
    @Test
    void closedItLeavesTheClassLoggingToTheTestLog() {
        new LogLines(Faults.class).close();
        Logger faults = (Logger) LogManager.getLogger(Faults.class);
        assertTrue(faults.getAppenders().containsKey("file"), "Faults' lines still reach log4j2-test.xml's appender: " + faults.getAppenders());
        String line = "[Fault] after " + UUID.randomUUID();
        try (LogLines lines = new LogLines(Faults.class)) {
            LogManager.getLogger(Faults.class).error(line);
            assertEquals(List.of(line), lines.containing(line), "and a second one opened on it hears them");
        }
    }

    /** L2: the opener's own line is. */
    @Test
    void theOpenersOwnLineIsCaught() {
        String line = "here " + UUID.randomUUID();
        try (LogLines lines = new LogLines(LogLinesTest.class)) {
            LOG.info(line);
            assertEquals(List.of(line), lines.containing(line));
        }
    }
}
