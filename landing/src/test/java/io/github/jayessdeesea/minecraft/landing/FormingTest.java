package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.number;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which queued entries the next batch stacks (backlog/landing-batches.md, "Pure decisions"): none queued, idle; up to
 * the largest batch, oldest first; an entry that must go alone goes alone, and one further down ends the walk; a
 * leading run of exempt entries is a batch of its own, landed with no verify; a largest batch of 1 is no batching. A
 * queue reads as numbers oldest first, {@code e} for exempt and {@code !} for must go alone; a pick as its members, and
 * {@code alone} with the reason.
 */
class FormingTest {

    static Stream<Arguments> table() {
        return Stream.of(
                // queue, largest batch -> the batch
                Arguments.of("", 8, "idle"),
                Arguments.of("1 2 3", 8, "1,2,3"),
                Arguments.of("1 2 3 4 5 6 7 8 9 10", 8, "1,2,3,4,5,6,7,8"),
                Arguments.of("3 1 2", 8, "1,2,3"),
                // [a, b(alone), c] is [a], then [b], then [c...]
                Arguments.of("1 2! 3", 8, "1"),
                Arguments.of("2! 3", 8, "2 alone: the gate"),
                Arguments.of("3 4", 8, "3,4"),
                Arguments.of("1! 2", 8, "1 alone: the gate"),
                Arguments.of("1e! 2", 8, "1 alone: the gate"),
                // a leading run of exempt entries is its own batch; an exempt entry behind a verified one rides along
                Arguments.of("1e 2e 3 4e", 8, "1,2"),
                Arguments.of("3 4e", 8, "3,4"),
                Arguments.of("1e 2e 3e", 2, "1,2"),
                Arguments.of("1e 2! 3", 8, "1"),
                // a largest batch of 1 turns batching off
                Arguments.of("1 2 3", 1, "1"),
                Arguments.of("1e 2e", 1, "1"),
                Arguments.of("1! 2", 1, "1 alone: the gate"));
    }

    @ParameterizedTest
    @MethodSource("table")
    void theNextBatch(String queue, int max, String expected) {
        List<Forming.Queued> queued = new ArrayList<>();
        Map<EntryId, String> alone = new LinkedHashMap<>();
        for (String entry : queue.isEmpty() ? new String[0] : queue.split(" ")) {
            int n = Integer.parseInt(entry.replaceAll("[e!]", ""));
            queued.add(new Forming.Queued(id(n), entry.contains("e") ? Optional.of("no verify: docs") : Optional.empty()));
            if (entry.contains("!")) {
                alone.put(id(n), "the gate");
            }
        }
        alone.put(id(59),"not queued, so nothing");
        assertEquals(expected, line(Forming.pick(queued, alone, max)));
    }

    @Test
    void aLargestBatchBelowOneIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Forming.pick(List.of(), Map.of(), 0));
    }

    private static String line(Forming.Pick pick) {
        return switch (pick) {
            case Forming.Pick.Idle i -> "idle";
            case Forming.Pick.Stack s -> s.members().stream().map(m -> String.valueOf(number(m)))
                    .collect(Collectors.joining(",")) + s.alone().map(a -> " alone: " + a).orElse("");
        };
    }
}
