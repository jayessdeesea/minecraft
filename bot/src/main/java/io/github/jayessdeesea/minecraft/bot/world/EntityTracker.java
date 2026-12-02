package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared positions of every entity any soldier's connection can see, keyed by entity ID (IDs are
 * server-global). Like {@link ChunkCache}: written from multiple connections' event loops, read
 * from every soldier's tick loop, and reference-counted by owner - visibility is per-connection, so
 * an entity leaving Alice's view must not drop it while Bob still sees it.
 *
 * <p>Positions arrive already absolute ({@code protocol} resolves the server's relative movement
 * per connection), so a move from any owner can simply overwrite - every connection watching the
 * entity converges on the same server-sent position.
 *
 * <p>Decoupled from {@code protocol}'s types the same way {@code ChunkCache} is - {@code app}
 * bridges the listeners into these methods.
 */
public final class EntityTracker {

    private final ConcurrentHashMap<Integer, Entry> entities = new ConcurrentHashMap<>();
    /**
     * The hostile ones of {@link #entities}, the same entries: a soldier's every tick asks for the
     * hostiles near it, and live (commit 512's profile) streaming every item and animal tracked to
     * find them was an eighth of the garrison's CPU.
     */
    private final ConcurrentHashMap<Integer, Entry> hostiles = new ConcurrentHashMap<>();

    public void spawn(int entityId, UUID uuid, int typeId, double x, double y, double z, Object owner) {
        entities.compute(entityId, (id, existing) -> {
            Entry entry = existing != null ? existing : new Entry(uuid, typeId, System.nanoTime());
            entry.position = new Position(x, y, z);
            entry.owners.add(owner);
            if (HostileMobRegistry.isHostile(typeId)) {
                hostiles.put(id, entry);
            }
            return entry;
        });
    }

    /** No-op for an entity nobody is tracking - there's no type to classify it by. */
    public void move(int entityId, double x, double y, double z) {
        entities.computeIfPresent(entityId, (id, entry) -> {
            entry.position = new Position(x, y, z);
            return entry;
        });
    }

    public void remove(List<Integer> entityIds, Object owner) {
        for (int entityId : entityIds) {
            entities.computeIfPresent(entityId, (id, entry) -> {
                entry.owners.remove(owner);
                if (entry.owners.isEmpty()) {
                    hostiles.remove(id);
                    return null;
                }
                return entry;
            });
        }
    }

    /** Drops {@code owner}'s view entirely - for a connection that died without saying what it saw. */
    public void removeOwner(Object owner) {
        for (Integer entityId : entities.keySet()) {
            remove(List.of(entityId), owner);
        }
    }

    /** Hostile entities within {@code radius} (3D distance) of {@code center}, nearest first. */
    /** The endermen within {@code radius} of {@code center}, however far: what a soldier mustn't look in the eye. */
    public List<Position> endermenWithin(Position center, double radius) {
        double radiusSquared = radius * radius;
        return hostiles.values().stream()
                .filter(e -> HostileMobRegistry.fightsOnlyAtHand(e.typeId) && distanceSquared(center, e.position) <= radiusSquared)
                .map(e -> e.position).toList();
    }

    /** How near a mob fought only in self-defense (HostileMobRegistry#fightsOnlyAtHand) counts as hostile. */
    public static final double AT_HAND = 3;

    public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
        double radiusSquared = radius * radius;
        double atHandSquared = Math.min(radius, AT_HAND) * Math.min(radius, AT_HAND);
        // A loop with a cheap reject on each axis first, the few within sorted - not a stream over every hostile tracked
        // with a sort: commit 960's profile, that a tenth of the garrison's time.
        List<TrackedEntity> near = new ArrayList<>();
        for (Map.Entry<Integer, Entry> e : hostiles.entrySet()) {
            Position p = e.getValue().position;
            if (Math.abs(p.x() - center.x()) > radius || Math.abs(p.z() - center.z()) > radius || Math.abs(p.y() - center.y()) > radius) {
                continue;
            }
            if (distanceSquared(center, p) <= (HostileMobRegistry.fightsOnlyAtHand(e.getValue().typeId) ? atHandSquared : radiusSquared)) {
                near.add(new TrackedEntity(e.getKey(), e.getValue().typeId, p));
            }
        }
        near.sort(Comparator.comparingDouble(entity -> distanceSquared(center, entity.position())));
        return near;
    }

    /**
     * Dropped item stacks within {@code radius} of {@code center}, nearest first - what a soldier
     * walks onto to pick up what a squadmate threw it. What each stack holds isn't decoded.
     */
    public List<Position> nearbyItems(Position center, double radius) {
        double radiusSquared = radius * radius;
        return entities.values().stream()
                .filter(entry -> entry.typeId == ITEM_TYPE_ID)
                .map(entry -> entry.position)
                .filter(position -> distanceSquared(center, position) <= radiusSquared)
                .sorted(Comparator.comparingDouble(position -> distanceSquared(center, position)))
                .toList();
    }

    /**
     * Where every entity but a dropped item or an arrow is within {@code radius} of {@code center} -
     * squadmates, mobs: bodies the server won't place a block into.
     */
    public List<Position> nearbyBodies(Position center, double radius) {
        double radiusSquared = radius * radius;
        return entities.values().stream()
                .filter(entry -> entry.typeId != ITEM_TYPE_ID && !ARROW_TYPE_IDS.contains(entry.typeId))
                .map(entry -> entry.position)
                .filter(position -> distanceSquared(center, position) <= radiusSquared)
                .toList();
    }

    /**
     * Animals killed for meat, in protocol 777's registry: cow 30, pig 101, sheep 114, chicken 26,
     * rabbit 111, mooshroom 87. Each drops raw meat a soldier eats as a ration.
     */
    static final Set<Integer> GAME_TYPE_IDS = Set.of(30, 101, 114, 26, 111, 87);
    /** The chicken, in protocol 777's registry: game that also drops feathers, for arrows. */
    public static final int CHICKEN_TYPE_ID = 26;
    /** The sheep, in protocol 777's registry: game that also drops wool, for a bed. */
    public static final int SHEEP_TYPE_ID = 114;

    /** Game - animals killed for meat - within {@code radius} of {@code center}, nearest first. */
    public List<TrackedEntity> nearbyGame(Position center, double radius) {
        double radiusSquared = radius * radius;
        return entities.entrySet().stream()
                .filter(e -> GAME_TYPE_IDS.contains(e.getValue().typeId))
                .map(e -> new TrackedEntity(e.getKey(), e.getValue().typeId, e.getValue().position))
                .filter(entity -> distanceSquared(center, entity.position()) <= radiusSquared)
                .sorted(Comparator.comparingDouble(entity -> distanceSquared(center, entity.position())))
                .toList();
    }

    /** {@code minecraft:player}, in protocol 777's registry: squadmates, and any other player. */
    static final int PLAYER_TYPE_ID = 159;

    /** Where the players within {@code radius} of {@code center} are - each soldier's squadmates, and itself as the others' connections see it. */
    public List<Position> nearbyPlayers(Position center, double radius) {
        return nearbyPlayers(center, radius, Integer.MIN_VALUE);
    }

    /** As {@link #nearbyPlayers(Position, double)}, but not the player whose entity is {@code except}. */
    public List<Position> nearbyPlayers(Position center, double radius, int except) {
        double radiusSquared = radius * radius;
        return entities.entrySet().stream()
                .filter(e -> e.getKey() != except)
                .map(Map.Entry::getValue)
                .filter(entry -> entry.typeId == PLAYER_TYPE_ID)
                .map(entry -> entry.position)
                .filter(position -> distanceSquared(center, position) <= radiusSquared)
                .toList();
    }

    /** The entity type of a dropped item stack, {@code minecraft:item}, in protocol 777's registry. */
    public static final int ITEM_TYPE_ID = 72;
    /** {@code minecraft:arrow} and {@code minecraft:spectral_arrow}, in protocol 777's registry: what skeletons and strays loose. */
    static final Set<Integer> ARROW_TYPE_IDS = Set.of(6, 126);
    /**
     * How long after it appears an arrow counts as in flight. One loosed from a bow's 15 blocks
     * lands within half a second; one lying where it fell lies there a minute. An arrow already on
     * the ground that comes into view counts too, briefly - a shield raised for a moment.
     */
    static final long ARROW_FLIGHT_NANOS = 1_000_000_000L;

    /** Arrows that appeared within the last {@link #ARROW_FLIGHT_NANOS} within {@code radius} of {@code center}, nearest first. */
    public List<Position> nearbyArrows(Position center, double radius) {
        double radiusSquared = radius * radius;
        long now = System.nanoTime();
        return entities.values().stream()
                .filter(entry -> ARROW_TYPE_IDS.contains(entry.typeId) && now - entry.seenAt <= ARROW_FLIGHT_NANOS)
                .map(entry -> entry.position)
                .filter(position -> distanceSquared(center, position) <= radiusSquared)
                .sorted(Comparator.comparingDouble(position -> distanceSquared(center, position)))
                .toList();
    }

    /**
     * Where the entity with this UUID is, if any connection sees it - how the squad finds a player
     * it's escorting. A scan, not an index: called once per squad cycle, not per tick.
     */
    public Optional<Position> positionOf(UUID uuid) {
        return entities.values().stream().filter(entry -> entry.uuid.equals(uuid)).map(entry -> entry.position).findFirst();
    }

    /**
     * What kind the entity {@code entityId} is, if any connection sees it: a hostile by its registry name, a chicken, a
     * sheep, any other by its type ("type 30") - what a soldier strikes, named.
     */
    public Optional<String> typeOf(int entityId) {
        return Optional.ofNullable(entities.get(entityId)).map(e -> HostileMobRegistry.isHostile(e.typeId) ? HostileMobRegistry.nameOf(e.typeId)
                : e.typeId == CHICKEN_TYPE_ID ? "chicken" : e.typeId == SHEEP_TYPE_ID ? "sheep" : "type " + e.typeId);
    }

    /** Number of tracked entities - observability only. */
    public int trackedEntityCount() {
        return entities.size();
    }

    private static double distanceSquared(Position a, Position b) {
        double dx = a.x() - b.x();
        double dy = a.y() - b.y();
        double dz = a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }

    private static final class Entry {
        final UUID uuid;
        final int typeId;
        // Written only inside compute()/computeIfPresent() for this key; volatile so tick-loop
        // readers outside those functions see the latest position.
        volatile Position position;
        // Only touched inside compute()/computeIfPresent() for this key - exclusive access, like
        // ChunkCache's owner sets.
        final Set<Object> owners = new HashSet<>();
        /** When it first came into any connection's view, by {@link System#nanoTime}. */
        final long seenAt;

        Entry(UUID uuid, int typeId, long seenAt) {
            this.seenAt = seenAt;
            this.uuid = uuid;
            this.typeId = typeId;
        }
    }
}
