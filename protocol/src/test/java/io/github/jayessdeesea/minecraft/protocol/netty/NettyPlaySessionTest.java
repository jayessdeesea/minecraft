package io.github.jayessdeesea.minecraft.protocol.netty;

import io.github.jayessdeesea.minecraft.protocol.PlayState;
import io.github.jayessdeesea.minecraft.protocol.packet.ContainerPackets.ContainerClick;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NettyPlaySessionTest {

    private final EmbeddedChannel channel = new EmbeddedChannel();
    private final NettyPlaySession session = new NettyPlaySession(channel, new PlayState(1, "minecraft:overworld", 0));

    private List<ContainerClick> written() {
        List<ContainerClick> clicks = new ArrayList<>();
        for (Object out = channel.readOutbound(); out != null; out = channel.readOutbound()) {
            if (out instanceof ContainerClick click) {
                clicks.add(click);
            }
        }
        return clicks;
    }

    /**
     * The inventory's own clicks (window 0) are counted as they are sent: each goes with stateId -1, which the server's
     * never is, so the server answers each with one full Contents, in order, and the count says which Contents answers
     * which click. A click in another
     * window is answered in that window, and isn't counted.
     */
    @Test
    void countsTheInventorysOwnClicksSent() {
        session.opened(3);
        session.click(3, 0, 1, false);
        session.quickMove(3, 0, 2);
        session.closeContainer(3);
        session.click(0, 0, 9, false);
        session.swapWithHotbar(0, 0, 10, 2);
        session.throwOne(0, 0, 11);
        session.throwStack(0, 0, 12);
        session.quickMove(0, 0, 13);

        assertEquals(5, session.clicksSent());
    }

    /**
     * Every click in the inventory's own window goes with stateId -1, which the server's never is, so each is answered by
     * a full Contents; a click in another window keeps the stateId its caller gave.
     */
    @Test
    void anInventoryClickGoesWithAStateIdTheServerNeverHas() {
        session.click(0, 7, 9, false);
        session.opened(3);
        session.click(3, 7, 1, false);

        assertEquals(List.of(ContainerClick.NEVER_CURRENT, 7), written().stream().map(ContainerClick::stateId).toList());
    }

    /** A slot the inventory's window hasn't is refused before it is counted or sent - the server would drop it unanswered; -999 and -1 go. */
    @Test
    void aSlotTheInventoryHasntIsRefusedUncounted() {
        assertThrows(IllegalArgumentException.class, () -> session.click(0, 0, 46, false));
        assertEquals(0, session.clicksSent());
        assertEquals(List.of(), written());

        session.click(0, 0, -999, false);
        session.click(0, 0, -1, false);

        assertEquals(2, session.clicksSent());
        assertEquals(List.of(-999, -1), written().stream().map(ContainerClick::slot).toList());
    }

    /** With a window open the server drops the inventory's clicks unanswered: refused before they are counted or sent. */
    @Test
    void anInventoryClickWithAWindowOpenIsRefusedUncounted() {
        session.opened(3);

        assertFalse(session.inventoryClickable());
        assertThrows(IllegalStateException.class, () -> session.swapWithHotbar(0, 0, 9, 1));
        assertEquals(0, session.clicksSent());
        session.click(3, 0, 1, false);
        assertEquals(List.of(3), written().stream().map(ContainerClick::containerId).toList());
    }

    /** The window closed - by the server, or by the soldier - and the inventory is clickable again. */
    @Test
    void aWindowClosedEitherWayMakesTheInventoryClickable() {
        session.opened(3);
        session.closed(3);
        assertTrue(session.inventoryClickable(), "closed by the server");

        session.opened(4);
        session.closeContainer(4);
        assertTrue(session.inventoryClickable(), "closed by the soldier");
        session.click(0, 0, 9, false);
        assertEquals(1, session.clicksSent());
    }

    /** A respawn starts the player on its own inventory, no close sent: the window it had open no longer gates its clicks. */
    @Test
    void aRespawnLeavesTheInventoryClickable() {
        session.opened(3);
        session.respawn();

        assertTrue(session.inventoryClickable());
    }
}
