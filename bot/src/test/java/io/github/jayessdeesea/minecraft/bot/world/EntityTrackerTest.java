package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Type IDs are real protocol-777 IDs - see {@link HostileMobRegistryTest}. */
class EntityTrackerTest {

    @Test
    void droppedItemsNearbyAreFoundNearestFirst() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, UUID.randomUUID(), EntityTracker.ITEM_TYPE_ID, 3, 64, 0, "Alice");
        tracker.spawn(2, UUID.randomUUID(), EntityTracker.ITEM_TYPE_ID, 1, 64, 0, "Alice");
        tracker.spawn(3, UUID.randomUUID(), EntityTracker.ITEM_TYPE_ID, 9, 64, 0, "Alice");
        tracker.spawn(4, UUID.randomUUID(), HostileMobRegistry.typeIdOf("zombie"), 1, 64, 0, "Alice");

        assertEquals(List.of(new Position(1, 64, 0), new Position(3, 64, 0)),
                tracker.nearbyItems(new Position(0, 64, 0), 4));
    }

    @Test
    void anArrowJustLoosedIsInFlightAndNeitherAnItemNorABody() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, UUID.randomUUID(), 6, 5, 64, 0, "Alice");

        assertEquals(List.of(new Position(5, 64, 0)), tracker.nearbyArrows(new Position(0, 64, 0), 16));
        assertEquals(List.of(), tracker.nearbyBodies(new Position(0, 64, 0), 16));
        assertEquals(List.of(), tracker.nearbyArrows(new Position(40, 64, 0), 16));
    }

    /**
     * Pins today's answer, which contradicts docs/military-doctrine.md "The shield": the shield is lowered "as soon as the
     * arrow is past", and here one that has flown behind the soldier, away from it, still counts as in flight - it counts
     * for a second from its spawn, whatever it has done since (a pillager's crossbow shoots every 1.25 s, so a shield
     * raised at one stays up). The rule would answer an empty list for the arrow at -10.
     */
    @Test
    void anArrowThatHasFlownPastIsStillInFlightForASecondFromItsSpawn() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, UUID.randomUUID(), 6, 5, 64, 0, "Alice");
        tracker.move(1, -10, 64, 0);

        assertEquals(List.of(new Position(-10, 64, 0)), tracker.nearbyArrows(new Position(0, 64, 0), 16));
    }

    private static final int ZOMBIE = 154;
    private static final int CREEPER = 32;
    private static final int COW = 30;

    private static final Object ALICE = "Alice";
    private static final Object BOB = "Bob";

    private static final Position ORIGIN = new Position(0, 64, 0);

    @Test
    void reportsHostilesWithinRadiusNearestFirst() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 5, 64, 0, ALICE);
        tracker.spawn(2, new UUID(0, 2), CREEPER, 2, 64, 0, ALICE);

        List<TrackedEntity> hostiles = tracker.nearbyHostiles(ORIGIN, 8);

        assertEquals(List.of(2, 1), hostiles.stream().map(TrackedEntity::entityId).toList());
    }

    /**
     * An enderman is fought only at hand, in self-defense: one coming at a soldier is in contact, one
     * across the tunnel isn't - sought, it's provoked. Live, endermen killed seven miners unanswered.
     */
    @Test
    void anEndermanIsHostileOnlyAtHand() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), HostileMobRegistry.typeIdOf("enderman"), 5, 64, 0, ALICE);
        assertTrue(tracker.nearbyHostiles(ORIGIN, 8).isEmpty(), "five off: left alone");
        tracker.spawn(2, new UUID(0, 2), HostileMobRegistry.typeIdOf("enderman"), 2, 64, 0, ALICE);
        assertEquals(List.of(2), tracker.nearbyHostiles(ORIGIN, 8).stream().map(TrackedEntity::entityId).toList(), "two off: fought");
    }

    @Test
    void ignoresNonHostileEntities() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), COW, 1, 64, 0, ALICE);

        assertTrue(tracker.nearbyHostiles(ORIGIN, 8).isEmpty());
    }

    @Test
    void ignoresHostilesOutsideRadius() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 9, 64, 0, ALICE);

        assertTrue(tracker.nearbyHostiles(ORIGIN, 8).isEmpty());
    }

    @Test
    void radiusIsThreeDimensional() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 0, 30, 0, ALICE); // directly below, deep underground

        assertTrue(tracker.nearbyHostiles(ORIGIN, 8).isEmpty());
    }

    @Test
    void removedEntitiesAreNoLongerReported() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 1, 64, 0, ALICE);
        tracker.spawn(2, new UUID(0, 2), ZOMBIE, 2, 64, 0, ALICE);

        tracker.remove(List.of(1), ALICE);

        assertEquals(List.of(2), tracker.nearbyHostiles(ORIGIN, 8).stream().map(TrackedEntity::entityId).toList());
        assertEquals(1, tracker.trackedEntityCount());
    }

    @Test
    void respawningTheSameIdReplacesItsPosition() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 100, 64, 0, ALICE);
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 1, 64, 0, ALICE);

        assertEquals(1, tracker.nearbyHostiles(ORIGIN, 8).size());
    }

    @Test
    void moveUpdatesATrackedEntitysPosition() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 100, 64, 0, ALICE);

        tracker.move(1, 3, 64, 0);

        assertEquals(new Position(3, 64, 0), tracker.nearbyHostiles(ORIGIN, 8).get(0).position());
    }

    @Test
    void moveOfAnUntrackedEntityIsIgnored() {
        EntityTracker tracker = new EntityTracker();

        tracker.move(1, 3, 64, 0);

        assertEquals(0, tracker.trackedEntityCount());
    }

    @Test
    void anEntityStaysTrackedUntilEveryOwnerHasRemovedIt() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 1, 64, 0, ALICE);
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 1, 64, 0, BOB);

        tracker.remove(List.of(1), ALICE);
        assertEquals(1, tracker.nearbyHostiles(ORIGIN, 8).size(), "Bob still sees it");

        tracker.remove(List.of(1), BOB);
        assertTrue(tracker.nearbyHostiles(ORIGIN, 8).isEmpty());
    }

    @Test
    void removeOwnerDropsOnlyThatOwnersView() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, new UUID(0, 1), ZOMBIE, 1, 64, 0, ALICE);
        tracker.spawn(2, new UUID(0, 2), ZOMBIE, 2, 64, 0, ALICE);
        tracker.spawn(2, new UUID(0, 2), ZOMBIE, 2, 64, 0, BOB);

        tracker.removeOwner(ALICE);

        assertEquals(List.of(2), tracker.nearbyHostiles(ORIGIN, 8).stream().map(TrackedEntity::entityId).toList());
    }

    /** What a blow struck is: a hostile by its name, a chicken or a sheep, any other kind by its type; nothing for one no connection sees. */
    @Test
    void anEntitysKindIsNamedByHostileChickenOrSheepElseItsType() {
        EntityTracker tracker = new EntityTracker();
        tracker.spawn(1, UUID.randomUUID(), HostileMobRegistry.typeIdOf("zombie"), 0, 64, 0, "Alice");
        tracker.spawn(2, UUID.randomUUID(), EntityTracker.CHICKEN_TYPE_ID, 0, 64, 0, "Alice");
        tracker.spawn(3, UUID.randomUUID(), EntityTracker.SHEEP_TYPE_ID, 0, 64, 0, "Alice");
        tracker.spawn(4, UUID.randomUUID(), 30, 0, 64, 0, "Alice"); // a cow

        assertEquals(List.of(java.util.Optional.of("zombie"), java.util.Optional.of("chicken"), java.util.Optional.of("sheep"),
                java.util.Optional.of("type 30"), java.util.Optional.empty()), java.util.stream.IntStream.rangeClosed(1, 5).mapToObj(tracker::typeOf).toList());
    }
}
