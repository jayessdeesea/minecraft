package io.github.jayessdeesea.minecraft.protocol.netty;

import io.github.jayessdeesea.minecraft.protocol.WatchedCells;
import io.github.jayessdeesea.minecraft.protocol.BlockChange;
import java.util.OptionalInt;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import io.github.jayessdeesea.minecraft.protocol.PlayState;
import io.github.jayessdeesea.minecraft.protocol.packet.AttackPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.ChatCommandPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.ChatPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.ClientCommandPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.ClientTickEndPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.ContainerPackets;
import io.github.jayessdeesea.minecraft.protocol.packet.MovePlayerPosRotPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.PlayerActionPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.PlayerCommandPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.PunchPacket;
import io.github.jayessdeesea.minecraft.protocol.packet.UseItemPacket;
import io.netty.channel.Channel;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The only {@link PlaySession} implementation - package-private because holding a {@link Channel}
 * is exactly the Netty detail {@link PlaySession}'s callers (outside {@code protocol}) must not
 * see or depend on.
 */
final class NettyPlaySession implements PlaySession {

    private final Channel channel;
    private final PlayState playState;
    /** Block-interaction sequence; the server acknowledges each. */
    private final AtomicInteger sequence = new AtomicInteger();
    /** The clicks in the inventory's own window sent: each answered by one full Contents, in order. */
    private final AtomicInteger clicksSent = new AtomicInteger();
    /** The window the server opened and nobody has closed since, or -1: written by the I/O thread and by a close sent. */
    private volatile int openWindow = -1;
    /** The highest sequence the server has acknowledged: written by the I/O thread, read by the soldier's tick. */
    private final AtomicInteger acknowledged = new AtomicInteger();
    /** The cells its block acts wait on, and what its own server sent for each: the I/O thread writes, the tick reads. */
    private final WatchedCells watched = new WatchedCells();

    NettyPlaySession(Channel channel, PlayState playState) {
        this.channel = channel;
        this.playState = playState;
    }

    @Override
    public PlayState playState() {
        return playState;
    }

    @Override
    public void reportPosition(double x, double y, double z, float yaw, float pitch, boolean onGround) {
        channel.writeAndFlush(new MovePlayerPosRotPacket(x, y, z, yaw, pitch, onGround));
    }

    @Override
    public void endTick() {
        channel.writeAndFlush(new ClientTickEndPacket());
    }

    @Override
    public void respawn() {
        openWindow = -1; // the new player starts on its own inventory, as the vanilla client's does: no close is sent
        channel.writeAndFlush(new ClientCommandPacket(ClientCommandPacket.PERFORM_RESPAWN));
    }

    @Override
    public void attack(int entityId) {
        channel.write(new AttackPacket(entityId));
        channel.writeAndFlush(new PunchPacket());
    }

    @Override
    public void swingArm() {
        channel.writeAndFlush(new PunchPacket());
    }

    @Override
    public void sendChatCommand(String command) {
        channel.writeAndFlush(new ChatCommandPacket(command));
    }

    @Override
    public void sendChat(String message) {
        channel.writeAndFlush(new ChatPacket(message, System.currentTimeMillis(), 0));
    }

    @Override
    public int useBlock(int x, int y, int z) {
        int sent = sequence.incrementAndGet();
        channel.writeAndFlush(new ContainerPackets.UseItemOn(x, y, z, BlockFace.UP, sent));
        return sent;
    }

    @Override
    public void setSprinting(boolean sprinting) {
        channel.writeAndFlush(new PlayerCommandPacket(playState.entityId(),
                sprinting ? PlayerCommandPacket.START_SPRINTING : PlayerCommandPacket.STOP_SPRINTING));
    }

    @Override
    public int useItem(float yaw, float pitch) {
        int sent = sequence.incrementAndGet();
        channel.writeAndFlush(new UseItemPacket(UseItemPacket.MAIN_HAND, sent, yaw, pitch));
        return sent;
    }

    @Override
    public void raiseShield(float yaw, float pitch) {
        channel.writeAndFlush(new UseItemPacket(UseItemPacket.OFF_HAND, sequence.incrementAndGet(), yaw, pitch));
    }

    @Override
    public void releaseUseItem() {
        channel.writeAndFlush(PlayerActionPacket.releaseUseItem());
    }

    @Override
    public int useBlockFace(int x, int y, int z, BlockFace face) {
        int sent = sequence.incrementAndGet();
        channel.writeAndFlush(new ContainerPackets.UseItemOn(x, y, z, face, sent));
        return sent;
    }

    @Override
    public void quickMove(int containerId, int stateId, int slot) {
        clicked(containerId, slot);
        channel.writeAndFlush(new ContainerPackets.ContainerClick(containerId, stateOf(containerId, stateId), slot, 0, ContainerPackets.ContainerClick.QUICK_MOVE));
    }

    @Override
    public void click(int containerId, int stateId, int slot, boolean rightButton) {
        clicked(containerId, slot);
        channel.writeAndFlush(new ContainerPackets.ContainerClick(containerId, stateOf(containerId, stateId), slot, rightButton ? 1 : 0,
                ContainerPackets.ContainerClick.PICKUP));
    }

    @Override
    public void swapWithHotbar(int containerId, int stateId, int slot, int hotbarSlot) {
        clicked(containerId, slot);
        channel.writeAndFlush(new ContainerPackets.ContainerClick(containerId, stateOf(containerId, stateId), slot, hotbarSlot, ContainerPackets.ContainerClick.SWAP));
    }

    @Override
    public void throwOne(int containerId, int stateId, int slot) {
        clicked(containerId, slot);
        channel.writeAndFlush(new ContainerPackets.ContainerClick(containerId, stateOf(containerId, stateId), slot, 0, ContainerPackets.ContainerClick.THROW));
    }

    @Override
    public void throwStack(int containerId, int stateId, int slot) {
        clicked(containerId, slot);
        channel.writeAndFlush(new ContainerPackets.ContainerClick(containerId, stateOf(containerId, stateId), slot, 1, ContainerPackets.ContainerClick.THROW));
    }

    @Override
    public int startDigging(int x, int y, int z) {
        int sent = sequence.incrementAndGet();
        channel.writeAndFlush(PlayerActionPacket.dig(PlayerActionPacket.START_DESTROY_BLOCK, x, y, z, sent));
        return sent;
    }

    @Override
    public int finishDigging(int x, int y, int z) {
        int sent = sequence.incrementAndGet();
        channel.writeAndFlush(PlayerActionPacket.dig(PlayerActionPacket.STOP_DESTROY_BLOCK, x, y, z, sent));
        return sent;
    }

    @Override
    public int clicksSent() {
        return clicksSent.get();
    }

    @Override
    public boolean inventoryClickable() {
        return openWindow < 0;
    }

    /** The server opened window {@code id}: the inventory's clicks wait till it is closed. Before any listener hears of it. */
    void opened(int id) {
        openWindow = id;
    }

    /** The server closed window {@code id}. */
    void closed(int id) {
        openWindow = -1;
    }

    /**
     * A click at {@code slot} of {@code containerId} about to go: in the inventory's own window, refused unless the slot is
     * one it has and no other window is open - the server would drop it unanswered - then counted, before it is written,
     * so its answer can't come first.
     */
    private void clicked(int containerId, int slot) {
        if (containerId != 0) {
            return;
        }
        if (slot != -999 && (slot < -1 || slot > 45)) {
            throw new IllegalArgumentException("slot " + slot + " isn't one of the inventory's");
        }
        if (!inventoryClickable()) {
            throw new IllegalStateException("window " + openWindow + " is open: a click in the inventory's would go unanswered");
        }
        clicksSent.incrementAndGet();
    }

    /** The stateId a click in {@code containerId} goes with: in the inventory's own, one the server's never is, so its answer is a full Contents. */
    private static int stateOf(int containerId, int stateId) {
        return containerId == 0 ? ContainerPackets.ContainerClick.NEVER_CURRENT : stateId;
    }

    @Override
    public int acknowledged() {
        return acknowledged.get();
    }

    @Override
    public void watch(int x, int y, int z) {
        watched.watch(x, y, z);
    }

    @Override
    public OptionalInt seen(int x, int y, int z) {
        return watched.seen(x, y, z);
    }

    @Override
    public void unwatch(int x, int y, int z) {
        watched.unwatch(x, y, z);
    }

    /** Block updates from its server, on the I/O thread before the ack that follows them: each for a watched cell is kept. */
    void saw(java.util.List<BlockChange> changes) {
        watched.saw(changes);
    }

    /** The server's Acknowledge Block Change: acts up to {@code upTo} processed. An older one arriving never lowers it. */
    void acknowledge(int upTo) {
        acknowledged.accumulateAndGet(upTo, Math::max);
    }

    @Override
    public void closeContainer(int containerId) {
        openWindow = -1; // the server closes whatever is open, whichever id is sent
        channel.writeAndFlush(new ContainerPackets.CloseContainer(containerId));
    }

    @Override
    public void selectHotbarSlot(int hotbarSlot) {
        channel.writeAndFlush(new ContainerPackets.SetCarriedItem(hotbarSlot));
    }

    @Override
    public boolean isOpen() {
        return channel.isOpen();
    }

    @Override
    public void close() {
        // Marked before closing so PlayClientHandler.channelInactive can tell this deliberate
        // close apart from an unexpected one (watchdog timeout, exception, server-initiated close)
        // and skip firing PlaySessionListeners.onDisconnect() for it - see that field's javadoc.
        channel.attr(PlayClientHandler.INTENTIONAL_CLOSE).set(true);
        channel.close();
    }
}
