package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The pure answers to an act (backlog/confirmed-acts.md, "Decisions"): each table exactly the item's rows. */
class AnswersTest {

    private static final int STONE = 1, AIR = 0;
    /** A placement of stone, sent under sequence 5: wanted when the cell holds stone. */
    private static final BlockAct PLACE = new BlockAct("place", new BlockPos(0, 64, 0), 5, 100, state -> state == STONE);

    static Stream<Arguments> blocks() {
        return Stream.of(
                Arguments.of(4, STONE, "Confirmed"),                                        // no ack, wanted: the update came first
                Arguments.of(4, AIR, "Waiting"),                                            // no ack, not wanted
                Arguments.of(5, STONE, "Confirmed"),                                        // acked, wanted
                Arguments.of(5, AIR, "Refused processed, and the cell holds " + AIR));     // acked, not wanted
    }

    @ParameterizedTest
    @MethodSource("blocks")
    void aBlockAct(int ackedUpTo, int stateNow, String expected) {
        assertEquals(expected, line(BlockAnswer.of(PLACE, ackedUpTo, stateNow)));
    }

    /** Two in flight: each decided by its own sequence - the ack covering the first doesn't answer the second. */
    @Test
    void twoBlockActsInFlightEachByItsOwnSequence() {
        BlockAct second = new BlockAct("place", new BlockPos(1, 64, 0), 6, 100, state -> state == STONE);

        assertEquals("Refused processed, and the cell holds " + AIR, line(BlockAnswer.of(PLACE, 5, AIR)));
        assertEquals("Waiting", line(BlockAnswer.of(second, 5, AIR)));
    }

    /**
     * Decided by its own answer - the inventory as its own Contents left it, kept by its count - never by the inventory as
     * it is now: before its answer it waits; with its answer's snapshot gone, it was never known.
     */
    static Stream<Arguments> slots() {
        return Stream.of(
                Arguments.of(5, 4, Optional.of(true), "Waiting"),                                       // not yet answered, though it looks done
                Arguments.of(5, 5, Optional.of(true), "Confirmed"),                                     // its answer holds
                Arguments.of(5, 5, Optional.of(false), "Refused the server's inventory came back without it"),
                Arguments.of(5, 7, Optional.of(true), "Confirmed"),                                     // its own held, though a later click's since doesn't
                Arguments.of(5, 7, Optional.of(false), "Refused the server's inventory came back without it"), // its own didn't, though the inventory since does
                Arguments.of(5, 9, Optional.empty(), "Unanswered its answer was not kept"));             // its snapshot gone
    }

    @ParameterizedTest
    @MethodSource("slots")
    void aSlotAct(int answerAt, int counted, Optional<Boolean> snapshot, String expected) {
        assertEquals(expected, line(SlotAnswer.of(answerAt, counted, snapshot, holds -> holds)));
    }

    static Stream<Arguments> pickups() {
        return Stream.of(
                Arguments.of(2, 4, false, false, "Confirmed"),                                       // count up
                Arguments.of(2, 2, false, false, "Waiting"),                                         // quarry not removed
                Arguments.of(2, 2, true, true, "Waiting"),                                           // removed, drops near: walk to them
                Arguments.of(2, 2, true, false, "Confirmed none dropped, or another took it"));     // removed, none near
    }

    @ParameterizedTest
    @MethodSource("pickups")
    void aPickup(int before, int now, boolean quarryRemoved, boolean dropsNear, String expected) {
        assertEquals(expected, line(PickupAnswer.of(before, now, quarryRemoved, dropsNear)));
    }

    /** Expected and deadline ticks by kind (operator's decision 3). */
    @Test
    void theExpectedTicksAndDeadlinesByKind() {
        assertEquals("BLOCK 3/40 SLOT 3/40 WINDOW 3/40 PICKUP 25/100", String.join(" ", Stream.of(Answer.values())
                .map(a -> a + " " + a.expectedTicks() + "/" + a.deadlineTicks()).toList()));
    }

    private static String line(Answered answered) {
        return switch (answered) {
            case Answered.Waiting w -> "Waiting";
            case Answered.Confirmed c -> ("Confirmed " + c.note()).strip();
            case Answered.Refused r -> "Refused " + r.why();
            case Answered.Unanswered u -> "Unanswered " + u.why();
        };
    }

    /**
     * A placement's own connection was sent cobblestone for its cell and acknowledged it; the shared model says air - a
     * squadmate's connection a tick behind wrote it last. Confirmed: the answer reads its own connection, not the last writer.
     */
    @Test
    void aBlockActReadsWhatItsOwnConnectionSawNotTheSharedModel() {
        BlockPos cell = new BlockPos(0, 64, 0);
        int cobblestone = 14, air = 0;
        io.github.jayessdeesea.minecraft.protocol.PlaySession connection = (io.github.jayessdeesea.minecraft.protocol.PlaySession) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{io.github.jayessdeesea.minecraft.protocol.PlaySession.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "acknowledged" -> 5;
                    case "seen" -> java.util.OptionalInt.of(cobblestone);
                    case "unwatch" -> null;
                    default -> throw new AssertionError("unexpected " + method.getName());
                });
        io.github.jayessdeesea.minecraft.bot.world.WorldView shared = new Cell(cell, air, cobblestone) {
            @Override
            public io.github.jayessdeesea.minecraft.bot.world.WorldView seeing(int x, int y, int z, int stateId) {
                return new Cell(cell, stateId, cobblestone);
            }
        };

        Script.Expect placed = BlockAnswer.expect("cobblestone at " + cell, "place", 0, () -> 5, connection, cell, () -> shared,
                w -> w.isSolid(cell.x(), cell.y(), cell.z()));

        assertEquals(true, placed.met().getAsBoolean(), "confirmed by its own connection's cobblestone");
    }

    /** A world of one cell holding {@code state}, solid when it is {@code solid}; the rest air. */
    private static class Cell implements io.github.jayessdeesea.minecraft.bot.world.WorldView {
        private final BlockPos cell;
        private final int state, solid;

        Cell(BlockPos cell, int state, int solid) {
            this.cell = cell;
            this.state = state;
            this.solid = solid;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return new BlockPos(x, y, z).equals(cell) && state == solid;
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public java.util.OptionalInt stateIdAt(int x, int y, int z) {
            return new BlockPos(x, y, z).equals(cell) ? java.util.OptionalInt.of(state) : java.util.OptionalInt.empty();
        }

        @Override
        public java.util.List<io.github.jayessdeesea.minecraft.bot.world.TrackedEntity> nearbyHostiles(io.github.jayessdeesea.minecraft.command.Position center, double radius) {
            return java.util.List.of();
        }
    }
}
