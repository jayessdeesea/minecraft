package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.protocol.BlockChange;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import io.github.jayessdeesea.minecraft.protocol.InventoryUpdate;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import io.github.jayessdeesea.minecraft.protocol.PlaySessionListeners;
import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The simulated server acknowledges each block act as vanilla does: after the block's update, in the same order on the
 * wire, and a refused or no-op act too.
 */
class SimServerAcksTest {

    /** One soldier joined on flat ground at the camp, cobblestone in hand, oak logs beside it, a stack of dirt in its main inventory: what it is sent, as it arrives. */
    static final class OneSoldier {
        final SimClock clock = new SimClock();
        final SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        final AtomicReference<PlaySession> session = new AtomicReference<>();
        /** Each block update for a cell above the ground, with the sequence acknowledged as it arrived. */
        final List<String> updates = new ArrayList<>();
        final List<InventoryUpdate> inventory = new ArrayList<>();
        final List<ContainerUpdate> containers = new ArrayList<>();

        OneSoldier() {
            PlaySessionListeners none = PlaySessionListeners.none();
            PlaySessionListeners listeners = new PlaySessionListeners(none.onChunkUpdate(), none.onChunkUnload(), none.onPlayerPosition(),
                    none.onEntitySpawn(), none.onEntityMove(), none.onEntitiesRemoved(), none.onHealth(), inventory::add, none.onChat(),
                    containers::add, none.onRegistry(), this::updated, none.onTime(), none.onDeath(), none.onDisconnect());
            session.set(server.connector(new PlayerPosition(0.5, GROUND + 1, 0.5),
                    List.of(new int[]{36, SimServer.ITEM_COBBLESTONE, 64}, new int[]{37, SimServer.ITEM_OAK_LOG, 64},
                            new int[]{9, SimServer.ITEM_DIRT, 64})).join("Alice", listeners).join());
            clock.advance(100); // joined
            inventory.clear();
        }

        private void updated(List<BlockChange> changes) {
            changes.stream().filter(c -> c.y() > GROUND)
                    .forEach(c -> updates.add(c.x() + "," + c.y() + "," + c.z() + "=" + c.stateId() + " acked " + session.get().acknowledged()));
        }

        PlaySession session() {
            return session.get();
        }

        /** One server tick. */
        void tick() {
            clock.advance(50);
        }
    }

    @Test
    void aPlacementIsAcknowledgedAfterItsBlocksUpdate() {
        OneSoldier alice = new OneSoldier();

        int seq = alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);

        assertEquals(1, seq);
        assertEquals(List.of("2," + (GROUND + 1) + ",0=" + SimServer.COBBLESTONE + " acked 0"), alice.updates, "the update first, the ack not yet");
        assertEquals(1, alice.session().acknowledged(), "then the ack");
    }

    /** A placement against air, one out of reach, and a dig of air: none changes a block, each is acknowledged. */
    @Test
    void aRefusedOrNoOpActIsAcknowledgedToo() {
        OneSoldier alice = new OneSoldier();

        int against = alice.session().useBlockFace(2, GROUND + 5, 0, BlockFace.UP);
        assertEquals(against, alice.session().acknowledged(), "nothing to place against");
        int outOfReach = alice.session().useBlockFace(20, GROUND, 0, BlockFace.UP);
        assertEquals(outOfReach, alice.session().acknowledged(), "out of reach");
        int digAir = alice.session().finishDigging(1, GROUND + 1, 0);
        assertEquals(digAir, alice.session().acknowledged(), "a dig of air");

        assertEquals(List.of(1, 2, 3), List.of(against, outOfReach, digAir));
        assertEquals(List.of(), alice.updates, "no block changed");
    }

    /** A placement into a cell a player's body is in is refused, as vanilla refuses it, and acknowledged: the cell unchanged. */
    @Test
    void aPlacementIntoAPlayersBodyIsRefusedAndAcknowledged() {
        OneSoldier alice = new OneSoldier();
        alice.server.connector(new PlayerPosition(2.5, GROUND + 1, 0.5), List.of()).join("Bob", PlaySessionListeners.none()).join();
        alice.clock.advance(100); // joined

        int seq = alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);

        assertEquals(seq, alice.session().acknowledged(), "acknowledged");
        assertEquals(List.of(), alice.updates, "no block changed");
        assertEquals(SimServer.AIR, alice.server.block(2, GROUND + 1, 0), "the cell Bob stands in");
    }

    /** A shield raised is a Use Item, under a sequence as live: the placement after it is the second. */
    @Test
    void aRaisedShieldTakesASequenceAsLive() {
        OneSoldier alice = new OneSoldier();

        alice.session().raiseShield(0, 0);

        assertEquals(1, alice.session().acknowledged());
        assertEquals(2, alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP));
    }

    /** A dig's break goes out before its ack, as a placement's does. */
    @Test
    void aDigIsAcknowledgedAfterItsBlocksUpdate() {
        OneSoldier alice = new OneSoldier();
        alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);
        alice.updates.clear();

        alice.session().startDigging(2, GROUND + 1, 0);
        alice.clock.advance(10_000); // long enough for any tool
        int finish = alice.session().finishDigging(2, GROUND + 1, 0);

        assertEquals(List.of("2," + (GROUND + 1) + ",0=" + SimServer.AIR + " acked 2"), alice.updates);
        assertEquals(finish, alice.session().acknowledged());
        assertTrue(finish > 2);
    }
}
