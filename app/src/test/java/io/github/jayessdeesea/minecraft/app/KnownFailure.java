package io.github.jayessdeesea.minecraft.app;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * A case not fixed yet, reported and held to its mark, by the rule in docs/architecture.md ("Squad simulation", the
 * registry of stuck soldiers). A case names its mark at the call (a constant or the case's file), never an inverted
 * condition, so fixing the bug is deleting the mark. Stateless: tests run in parallel.
 */
final class KnownFailure {

    private KnownFailure() {
    }

    /** {@link #eval(String, boolean, boolean, String, String)} with the detail also the reason a wrong, unmarked case fails. */
    static void eval(String name, boolean correct, boolean known, String detail) {
        eval(name, correct, known, detail, detail);
    }

    /** Prints {@code [Eval] <name>: PASS|FAIL[ (known)] - <detail>}, then {@link #check}. */
    static void eval(String name, boolean correct, boolean known, String detail, String whyWrong) {
        System.out.println("[Eval] " + name + ": " + (correct ? "PASS" : "FAIL") + (known ? " (known)" : "") + " - " + detail);
        check(name, correct, known, whyWrong);
    }

    /** Not known and wrong fails with {@code whyWrong}; known and right fails, saying to take the mark off; otherwise passes. */
    static void check(String name, boolean correct, boolean known, String whyWrong) {
        if (known && correct) {
            fail(name + " passes now: take its known mark off, so it holds the fix");
        }
        if (!known && !correct) {
            fail(name + ": " + whyWrong);
        }
    }
}
