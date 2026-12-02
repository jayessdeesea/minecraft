package io.github.jayessdeesea.minecraft.protocol.packet;

import io.github.jayessdeesea.minecraft.protocol.netty.PlayMarshaller;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The server's Acknowledge Block Change: one VarInt, the highest block act's sequence it has processed. */
class BlockChangedAckPacketTest {

    @Test
    void decodesTheSequenceAsAVarInt() {
        ByteBuf buf = Unpooled.wrappedBuffer(ByteBufUtil.decodeHexDump("ac02"));

        assertEquals(new BlockChangedAckPacket(300), BlockChangedAckPacket.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    /** 0x04 in the pinned server's packets.json: Play's catalog decodes it, not an unknown packet. */
    @Test
    void playsCatalogDecodesIt() {
        assertEquals(new BlockChangedAckPacket(7), new PlayMarshaller().decode(0x04, Unpooled.wrappedBuffer(new byte[]{7})));
    }
}
