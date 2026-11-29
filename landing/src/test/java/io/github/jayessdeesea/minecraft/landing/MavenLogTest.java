package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What a red log hands a culprit search (backlog/landing-batches.md, "Pure decisions"): the failing test classes, fully
 * qualified as surefire's {@code -Dtest} takes them across the reactor, each once, from their own {@code -- in} lines;
 * and the modules the Reactor Summary marks SKIPPED. A red naming no failing class failed to build. The lines are
 * Maven 3.9's and surefire 3's shapes: a class's line, its method's line, the Results block, the Reactor Summary.
 */
class MavenLogTest {

    private static final String APP = "[INFO] Building app 0.1.0-SNAPSHOT                                        [6/7]";
    private static final String BOT = "[INFO] Building bot 0.1.0-SNAPSHOT                                        [7/7]";
    private static final String PASSING = "[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.013 s -- in "
            + "io.github.jayessdeesea.minecraft.protocol.netty.FrameDecoderTest";
    private static final String FAILING = "[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 2.1 s <<< FAILURE! "
            + "-- in io.github.jayessdeesea.minecraft.app.CampMineSitesTest";
    private static final String ERRORED = "[ERROR] Tests run: 2, Failures: 0, Errors: 2, Skipped: 0, Time elapsed: 0.5 s <<< ERROR! "
            + "-- in io.github.jayessdeesea.minecraft.bot.ChatTest";
    private static final String METHOD = "[ERROR] io.github.jayessdeesea.minecraft.app.CampMineSitesTest.aCampsSites -- "
            + "Time elapsed: 0.1 s <<< FAILURE!";
    private static final List<String> RESULTS = List.of("[INFO] Results:", "[INFO] ", "[ERROR] Failures: ",
            "[ERROR]   CampMineSitesTest.aCampsSites:42 expected: <1> but was: <2>",
            "[ERROR] Tests run: 97, Failures: 1, Errors: 0, Skipped: 0");
    private static final String SUMMARY = "[INFO] Reactor Summary for minecraft-parent 0.1.0-SNAPSHOT:";
    private static final String PARENT_OK = "[INFO] minecraft-parent ................................... SUCCESS [  0.297 s]";
    private static final String PROTOCOL_FAILED = "[INFO] protocol ........................................... FAILURE [  1.234 s]";
    private static final String APP_FAILED = "[INFO] app ................................................ FAILURE [25:31 min]";
    private static final String COMMAND_SKIPPED = "[INFO] command ............................................ SKIPPED";
    private static final String BOT_SKIPPED = "[INFO] bot ................................................ SKIPPED";
    private static final String FAILURE = "[INFO] BUILD FAILURE";

    static Stream<Arguments> table() {
        return Stream.of(
                // log -> failing classes, skipped modules
                Arguments.of(List.of(APP, PASSING, "[INFO] BUILD SUCCESS"), List.of(), List.of()),
                // a test failed: its class, from its own line, not the method's or the Results block's simple name
                Arguments.of(cat(List.of(APP, PASSING, FAILING, METHOD), RESULTS, List.of(SUMMARY, PARENT_OK, APP_FAILED,
                                BOT_SKIPPED, FAILURE)),
                        List.of("io.github.jayessdeesea.minecraft.app.CampMineSitesTest"), List.of("bot")),
                // failures and errors in two modules, in the order done; the same class in two modules once
                Arguments.of(List.of(APP, FAILING, BOT, ERRORED, FAILING, FAILURE),
                        List.of("io.github.jayessdeesea.minecraft.app.CampMineSitesTest",
                                "io.github.jayessdeesea.minecraft.bot.ChatTest"), List.of()),
                // failed to build: no class, the modules after it skipped in the summary's order
                Arguments.of(List.of("[ERROR] COMPILATION ERROR : ", "[ERROR] /C:/x/Foo.java:[12,5] cannot find symbol", SUMMARY,
                                PARENT_OK, PROTOCOL_FAILED, COMMAND_SKIPPED, BOT_SKIPPED, FAILURE),
                        List.of(), List.of("command", "bot")),
                // colour codes are stripped
                Arguments.of(List.of("[\u001b[1;31mERROR\u001b[m] \u001b[1;31mTests run: 3, Failures: 1, Errors: 0, Skipped: 0, "
                                        + "Time elapsed: 2.1 s <<< FAILURE! -- in x.RedTest\u001b[m",
                                "[\u001b[1;34mINFO\u001b[m] bot ................................................ "
                                        + "\u001b[1;33mSKIPPED\u001b[m"),
                        List.of("x.RedTest"), List.of("bot")),
                // a test printing a summary's or a class's words mid-line is neither
                Arguments.of(List.of("said: [INFO] bot ......... SKIPPED", "said: [ERROR] Tests run: 1, Failures: 1, Errors: 0, "
                                + "Skipped: 0, Time elapsed: 0.1 s -- in x.Said"),
                        List.of(), List.of()));
    }

    @ParameterizedTest
    @MethodSource("table")
    void aRedLogsFailingClassesAndSkippedModules(List<String> log, List<String> failed, List<String> skipped) {
        MavenLog read = MavenLog.of(log);
        assertEquals(List.of(failed, skipped), List.of(read.failed(), read.skipped()));
    }

    @SafeVarargs
    private static List<String> cat(List<String>... parts) {
        return Stream.of(parts).flatMap(List::stream).toList();
    }
}
