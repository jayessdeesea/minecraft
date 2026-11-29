package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.number;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An entry placed as a batch forms (backlog/landing-batches.md, "Pure decisions"), from its merge onto main and onto
 * the stack's tip: what is its own against main bounces as today; what arises only against the members ahead holds it,
 * naming the files and the members ahead whose paths meet them; a fault on either merge is the integrator's, about the
 * entry. The entry changes {@code x.txt} and {@code y.txt}; member 1 ahead changed {@code x.txt}, member 2
 * {@code y.txt} and {@code z.txt}.
 */
class StackingTest {

    private static final Set<String> OWN = Set.of("x.txt", "y.txt");
    private static final List<Stacking.Ahead> AHEAD = List.of(new Stacking.Ahead(id(1), Set.of("x.txt")),
            new Stacking.Ahead(id(2), Set.of("y.txt", "z.txt")));

    private static final MergeOutcome CLEAN_MAIN = new MergeOutcome.Candidate(sha(7));
    private static final MergeOutcome CLEAN_STACK = new MergeOutcome.Candidate(sha(8));
    private static final Faulted FAULT = new Faulted(FaultKind.MERGE_TREE, "git merge-tree exited 128");

    private static Bounce bounce(BounceReason reason, String... named) {
        return new Bounce(reason, List.of(named));
    }

    static Stream<Arguments> table() {
        return Stream.of(
                // against main, against the stack -> placed
                Arguments.of(CLEAN_MAIN, CLEAN_STACK, "stacked 8"),
                // its own against main bounces as today, whatever the stack said
                Arguments.of(bounce(BounceReason.CONFLICT, "x.txt"), CLEAN_STACK, "bounce CONFLICT x.txt"),
                Arguments.of(bounce(BounceReason.CONFLICT, "x.txt"), bounce(BounceReason.CONFLICT, "x.txt"),
                        "bounce CONFLICT x.txt"),
                Arguments.of(bounce(BounceReason.NOTHING_TO_LAND), CLEAN_STACK, "bounce NOTHING_TO_LAND"),
                Arguments.of(bounce(BounceReason.CARRIES_LANDED, sha(3).value()), CLEAN_STACK,
                        "bounce CARRIES_LANDED " + sha(3).value()),
                Arguments.of(bounce(BounceReason.MALFORMED, "not a commit"), CLEAN_STACK, "bounce MALFORMED not a commit"),
                // arising only against the members ahead: held, naming the files and the members whose paths meet them
                Arguments.of(CLEAN_MAIN, bounce(BounceReason.CONFLICT, "x.txt"), "held x.txt by 1"),
                Arguments.of(CLEAN_MAIN, bounce(BounceReason.CONFLICT, "y.txt"), "held y.txt by 2"),
                Arguments.of(CLEAN_MAIN, bounce(BounceReason.CONFLICT, "y.txt", "x.txt"), "held y.txt,x.txt by 1,2"),
                // its change already made by the members ahead: held on its own paths that they changed
                Arguments.of(CLEAN_MAIN, bounce(BounceReason.NOTHING_TO_LAND), "held x.txt,y.txt by 1,2"),
                // a fault on either merge is the integrator's, before any bounce
                Arguments.of(FAULT, CLEAN_STACK, "fault MERGE_TREE"),
                Arguments.of(CLEAN_MAIN, FAULT, "fault MERGE_TREE"),
                Arguments.of(bounce(BounceReason.CONFLICT, "x.txt"), FAULT, "fault MERGE_TREE"),
                // a conflict on the stack that no member ahead could have made: git said what is not understood
                Arguments.of(CLEAN_MAIN, bounce(BounceReason.CONFLICT, "w.txt"), "fault MERGE_TREE"));
    }

    @ParameterizedTest
    @MethodSource("table")
    void thePlacement(MergeOutcome againstMain, MergeOutcome againstStack, String expected) {
        assertEquals(expected, line(Stacking.place(againstMain, againstStack, OWN, AHEAD)));
    }

    /** The first member has no one ahead: a bounce on the stack, which is main, is not one it could be held for. */
    @Test
    void theFirstMemberIsNeverHeld() {
        assertEquals("fault MERGE_TREE", line(Stacking.place(CLEAN_MAIN, bounce(BounceReason.CONFLICT, "x.txt"), OWN,
                List.of())));
        assertEquals("stacked 7", line(Stacking.place(CLEAN_MAIN, CLEAN_MAIN, OWN, List.of())));
    }

    /** Against the stack only the merge answers; any other bounce there is the shell's mistake. */
    @Test
    void aStackBounceNotTheMergesIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Stacking.place(CLEAN_MAIN,
                bounce(BounceReason.CARRIES_LANDED, sha(3).value()), OWN, AHEAD));
    }

    private static String line(Placement placement) {
        return switch (placement) {
            case Placement.Stacked s -> "stacked " + Integer.parseInt(s.tree().value(), 16);
            case Placement.Held h -> "held " + String.join(",", h.named()) + " by "
                    + h.ahead().stream().map(a -> String.valueOf(number(a))).collect(Collectors.joining(","));
            case Bounce b -> ("bounce " + b.reason() + " " + String.join(",", b.named())).strip();
            case Faulted f -> "fault " + f.kind();
        };
    }
}
