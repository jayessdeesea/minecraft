package io.github.jayessdeesea.minecraft.protocol.packet;

import io.netty.buffer.ByteBuf;

/**
 * Clientbound Play-state "Acknowledge Block Change" ({@code minecraft:block_changed_ack}), 0x04 in the pinned server's
 * {@code packets.json}: a VarInt, the highest block act's sequence the server has processed. It goes out in the
 * connection's tick, after the Block Updates the acts caused, so a block act acknowledged and not there was refused.
 */
public record BlockChangedAckPacket(int sequence) implements Packet {

    public static final int PACKET_ID = 0x04;

    public static BlockChangedAckPacket decode(ByteBuf in) {
        return new BlockChangedAckPacket(ProtocolCodec.readVarInt(in));
    }

    @Override
    public int packetId() {
        return PACKET_ID;
    }

    @Override
    public void encode(ByteBuf out) {
        throw new UnsupportedOperationException("BlockChangedAckPacket is clientbound-only and never sent by this client");
    }
}
