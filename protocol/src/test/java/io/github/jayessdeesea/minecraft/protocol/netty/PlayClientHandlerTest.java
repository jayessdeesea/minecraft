package io.github.jayessdeesea.minecraft.protocol.netty;

import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import io.github.jayessdeesea.minecraft.protocol.PlaySessionListeners;
import io.github.jayessdeesea.minecraft.protocol.packet.BlockChangedAckPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.PlayLoginPacket;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@link PlayClientHandler#channelInactive}'s {@code onDisconnect} signal without a live
 * server: {@code SessionStateManager} forwards every packet regardless of current state (it only
 * reacts to its own three state-implying packet types, per its own javadoc), so feeding a bare
 * {@link PlayLoginPacket} straight in is enough to reach "Play reached" without replaying the full
 * Login/Configuration handshake first. {@link MarshallingDecoder} is only in the test pipeline
 * because {@code channelActive}'s {@code beginHandshake(LOGIN)} call reaches for it - it never
 * actually decodes anything here, since every packet in this test is already a decoded object.
 */
class PlayClientHandlerTest {

    private static final PlayLoginPacket PLAY_LOGIN = new PlayLoginPacket(
            1, false, List.of("minecraft:overworld"), 20, 10, 10,
            false, true, false, 0, "minecraft:overworld", 0L, 0, -1, false, false, false);

    @Test
    void firesOnDisconnectWhenTheChannelClosesUnexpectedlyAfterPlay() {
        AtomicReference<Throwable> disconnectCause = new AtomicReference<>();
        EmbeddedChannel channel = newChannel(disconnectCause);

        channel.writeInbound(PLAY_LOGIN);
        channel.close();

        assertNotNull(disconnectCause.get(), "onDisconnect should fire for an unannounced channel close");
    }

    @Test
    void doesNotFireOnDisconnectForADeliberateClose() {
        AtomicReference<Throwable> disconnectCause = new AtomicReference<>();
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(disconnectCause, result);

        channel.writeInbound(PLAY_LOGIN);
        result.getNow(null).close();

        assertNull(disconnectCause.get(), "onDisconnect should not fire for PlaySession.close()");
    }

    @Test
    void doesNotFireOnDisconnectBeforePlayIsReached() {
        AtomicReference<Throwable> disconnectCause = new AtomicReference<>();
        EmbeddedChannel channel = newChannel(disconnectCause);

        channel.close();

        assertNull(disconnectCause.get(), "onDisconnect should not fire if Play was never reached");
    }

    /** Closed mid-login - a server restarting - the join fails, rather than waits for ever. */
    @Test
    void failsTheJoinWhenTheChannelClosesBeforePlayIsReached() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);

        channel.close();

        assertTrue(result.isCompletedExceptionally(), "the join should fail when the connection closes before Play");
    }

    /** The highest sequence the server has acknowledged rises with each ack, and an older one arriving late never lowers it. */
    @Test
    void theAcknowledgedSequenceRisesAndNeverFalls() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);
        channel.writeInbound(PLAY_LOGIN);
        PlaySession session = result.getNow(null);
        assertEquals(0, session.acknowledged(), "a new connection has had nothing acknowledged");

        channel.writeInbound(new BlockChangedAckPacket(5));
        assertEquals(5, session.acknowledged());
        channel.writeInbound(new BlockChangedAckPacket(3));
        assertEquals(5, session.acknowledged(), "an older ack doesn't lower it");
        channel.writeInbound(new BlockChangedAckPacket(7));
        assertEquals(7, session.acknowledged());
    }

    /** A window the server opens gates the inventory's clicks, before any listener hears of it; its closing lifts the gate. */
    @Test
    void aWindowOpenedGatesTheInventorysClicksTillItCloses() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);
        channel.writeInbound(PLAY_LOGIN);
        PlaySession session = result.getNow(null);

        channel.writeInbound(new io.github.jayessdeesea.minecraft.protocol.packet.ContainerPackets.OpenScreen(3, 2));
        assertEquals(false, session.inventoryClickable());
        channel.writeInbound(new io.github.jayessdeesea.minecraft.protocol.packet.ContainerPackets.ContainerClosed(3));
        assertEquals(true, session.inventoryClickable());
    }

    /** An ack before Play has no session to raise: the connection fails, saying so. */
    @Test
    void anAckBeforePlayFailsTheJoinSayingSo() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);

        channel.writeInbound(new BlockChangedAckPacket(1));

        Throwable cause = assertThrows(java.util.concurrent.CompletionException.class, result::join).getCause();
        assertInstanceOf(IllegalStateException.class, cause);
        assertEquals("block ack before Play", cause.getMessage());
    }

    /** Each block act returns the sequence it was sent under, one counter across them; a new connection starts it again. */
    @Test
    void eachBlockActReturnsItsSequence() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);
        channel.writeInbound(PLAY_LOGIN);
        PlaySession session = result.getNow(null);

        assertEquals(List.of(1, 2, 3, 4, 5), List.of(session.useBlock(0, 64, 0), session.useBlockFace(0, 64, 0, BlockFace.UP),
                session.useItem(0, 0), session.startDigging(1, 64, 0), session.finishDigging(1, 64, 0)));

        CompletableFuture<PlaySession> again = new CompletableFuture<>();
        newChannel(new AtomicReference<>(), again).writeInbound(PLAY_LOGIN);
        assertEquals(1, again.getNow(null).useBlockFace(0, 64, 0, BlockFace.UP), "a reconnect starts at 1 again");
        assertEquals(0, again.getNow(null).acknowledged());
    }

    private static EmbeddedChannel newChannel(AtomicReference<Throwable> disconnectCause) {
        return newChannel(disconnectCause, new CompletableFuture<>());
    }

    private static EmbeddedChannel newChannel(AtomicReference<Throwable> disconnectCause, CompletableFuture<PlaySession> result) {
        PlaySessionListeners listeners = new PlaySessionListeners(update -> { }, unload -> { }, position -> { }, entity -> { }, move -> { }, ids -> { }, health -> { }, inventory -> { }, chat -> { }, container -> { }, (registry, entries) -> { }, blocks -> { }, time -> { }, death -> { }, disconnectCause::set);
        return new EmbeddedChannel(
                new MarshallingDecoder(),
                new SessionStateManager(),
                new PlayClientHandler(777, "localhost", 25565, "TestBot", result, listeners));
    }

    /**
     * A block update for a cell the connection watches is kept as its own server sent it, on the I/O thread before the ack
     * that follows; one for a cell it doesn't watch isn't (WatchedCells).
     */
    @Test
    void aBlockUpdateForAWatchedCellIsSeenAndOneForAnUnwatchedCellIsNot() {
        CompletableFuture<PlaySession> result = new CompletableFuture<>();
        EmbeddedChannel channel = newChannel(new AtomicReference<>(), result);
        channel.writeInbound(PLAY_LOGIN);
        PlaySession session = result.getNow(null);
        session.watch(1, 64, 0);

        channel.writeInbound(new io.github.jayessdeesea.minecraft.protocol.packet.BlockUpdatePackets(0x08, List.of(
                new io.github.jayessdeesea.minecraft.protocol.BlockChange(1, 64, 0, 14), new io.github.jayessdeesea.minecraft.protocol.BlockChange(2, 64, 0, 15))));

        assertEquals(java.util.OptionalInt.of(14), session.seen(1, 64, 0), "the watched cell");
        assertEquals(java.util.OptionalInt.empty(), session.seen(2, 64, 0), "not watched");
        session.unwatch(1, 64, 0);
        assertEquals(java.util.OptionalInt.empty(), session.seen(1, 64, 0), "unwatched once its answer is decided");
    }
}
