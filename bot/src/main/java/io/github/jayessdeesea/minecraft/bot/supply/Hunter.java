package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.BodyMeasures;
import io.github.jayessdeesea.minecraft.bot.script.Answer;
import io.github.jayessdeesea.minecraft.bot.script.Answered;
import io.github.jayessdeesea.minecraft.bot.script.PickupAnswer;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.IntPredicate;

/**
 * One hungry soldier with nothing to eat killing an animal for meat (docs/military-doctrine.md §11,
 * pre-combat checks): a cow, pig, sheep, chicken or rabbit within {@link #SEARCH_RADIUS} of its
 * hunting ground - its squad's objective, so one hunt after another doesn't carry it off.
 * It walks at it, strikes it from arm's length each time the weapon in hand is charged, and once it
 * dies waits where it fell, or on its drops, till the pickup is answered ({@link PickupAnswer}): the count of what game
 * drops risen, or nothing left there to pick up. Raw meat is a ration, eaten as any other.
 *
 * <p>An animal runs when hit, so this is chase, not a script: each tick it re-reads where the
 * animal is. One out of sight for {@link #LOST_TICKS} is let go. The swing goes out through the
 * soldier's connection; this only says when and at whom.
 */
public final class Hunter {

    private static final Logger LOG = LogManager.getLogger(Hunter.class);

    /** How far a soldier looks for game: the ground round a camp is soon hunted out close in. */
    public static final double SEARCH_RADIUS = 48;
    /**
     * How far a starving soldier - at the food it can no longer sprint at - looks: feeding comes
     * before staying close, and the ground round a camp is hunted out first.
     */
    public static final double STARVING_RADIUS = 96;
    /** At or below this food a soldier is starving: the server stops it sprinting. */
    public static final int STARVING_FOOD = 6;
    /** Ticks without sight of the quarry before it's given up. */
    static final int LOST_TICKS = 100;
    /** What game drops - meat, wool, a feather - whose count risen answers a kill's pickup. */
    static final List<ItemClass> DROPS = List.of(ItemClass.FOOD, ItemClass.WOOL, ItemClass.FEATHER);
    /** Ticks a hunt may take, all told, before the soldier stops chasing. */
    static final int HUNT_TICKS = 1200;
    /**
     * How far above or below its hunting ground game counts: an animal in a cave under the camp is
     * near as the crow flies and a long way on foot. Live, three soldiers stood two minutes over
     * one 35 blocks down; at eight, eight soldiers built steps toward one twelve below the site.
     */
    static final double VERTICAL_REACH = 4;
    /** Ticks an animal chased and given up on is left for others. */
    static final int GIVEN_UP_TICKS = 2400;
    private final Map<Integer, Long> givenUp = new HashMap<>();
    private long ticks;

    /**
     * A kill's pickup awaiting its answer: the count of {@link #DROPS} held at the last strike, before the server could
     * answer it; the animal killed; where it fell; and the tick it was seen gone.
     */
    record Pickup(int countBefore, int quarry, Position fell, long killTick) {
    }

    private final String name;
    private final Inventory inventory;
    private final Timings.Kept timings;
    private Integer quarry;
    private Position lastSeen;
    private int unseenTicks;
    private Optional<Pickup> pickup = Optional.empty();
    /** The drop nearest where the quarry fell, while its pickup waits: where to stand. */
    private Optional<Position> dropAt = Optional.empty();
    /** The count of {@link #DROPS} at this hunt's last strike; none struck yet, none. */
    private OptionalInt countAtStrike = OptionalInt.empty();
    private int huntTicks;
    private int chargeTicks;

    /**
     * Which hunter has which animal, by entity, shared by the force's hunters: one animal, one hunter
     * (docs/echelons/tenets.md, "work in parallel"). Live, eight soldiers chased one animal.
     */
    private final Map<Integer, String> claims;

    /**
     * A hunter sharing {@code claims} with the force's others, its kills' pickups read off {@code inventory} and timed
     * into {@code timings}, the HUNTER routine's.
     */
    public Hunter(String name, Map<Integer, String> claims, Inventory inventory, Timings.Kept timings) {
        this.name = name;
        this.claims = claims;
        this.inventory = inventory;
        this.timings = timings;
    }

    /** Whether there's game of the {@code kinds} wanted within {@link #radius} of {@code ground} to hunt: the force's stock isn't game. */
    public static boolean gameInSight(WorldView world, Position ground, int food, IntPredicate kinds) {
        return world.gameNear(ground, radius(food)).stream().anyMatch(e -> kinds.test(e.typeId()) && level(ground, e) && !world.stockAt(e.position()));
    }

    /** Whether {@code game} is on the hunting ground's level, not in a cave under it or a cliff over it. */
    private static boolean level(Position ground, TrackedEntity game) {
        return Math.abs(game.position().y() - ground.y()) <= VERTICAL_REACH;
    }

    /** How far from its hunting ground a soldier at {@code food} looks for game. */
    public static double radius(int food) {
        return food <= STARVING_FOOD ? STARVING_RADIUS : SEARCH_RADIUS;
    }

    public synchronized boolean active() {
        return quarry != null || pickup.isPresent();
    }

    /** Where the soldier should be: at the quarry, or on its drops, or where it fell. */
    public synchronized Optional<Position> standAt() {
        return pickup.isPresent() ? dropAt.or(() -> pickup.map(Pickup::fell)) : active() ? Optional.ofNullable(lastSeen) : Optional.empty();
    }

    /**
     * Each tick, while {@code wanted} (hungry, nothing to eat, and free to go): the entity to strike
     * this tick, if any - the caller sends it. {@code charge} is how many ticks the weapon in hand
     * takes to charge.
     */
    public synchronized OptionalInt tick(Position soldier, WorldView world, boolean wanted, int charge) {
        return tick(soldier, soldier, SEARCH_RADIUS, kind -> true, world, wanted, charge);
    }

    /**
     * As {@link #tick(Position, WorldView, boolean, int)}, game of the {@code kinds} wanted (by
     * entity type) looked for within {@code radius} of {@code ground}, not round the soldier.
     */
    public synchronized OptionalInt tick(Position soldier, Position ground, double radius, IntPredicate kinds,
                                         WorldView world, boolean wanted, int charge) {
        ticks++;
        if (chargeTicks > 0) {
            chargeTicks--;
        }
        // Answered before the wanting is: the meat picked up may be what ends the hunt.
        pickup.ifPresent(p -> answer(p, world));
        if (!wanted) {
            stop();
            return OptionalInt.empty();
        }
        if (pickup.isPresent()) {
            return OptionalInt.empty();
        }
        if (quarry == null) {
            givenUp.values().removeIf(until -> until <= ticks);
            Optional<TrackedEntity> nearest = world.gameNear(ground, radius).stream()
                    .filter(e -> kinds.test(e.typeId()) && level(ground, e) && !givenUp.containsKey(e.entityId()) && !world.stockAt(e.position())
                            && claims.getOrDefault(e.entityId(), name).equals(name))
                    .min(Comparator.comparingDouble(e -> distance(soldier, e.position())));
            if (nearest.isEmpty()) {
                return OptionalInt.empty();
            }
            if (!claims.computeIfAbsent(nearest.get().entityId(), id -> name).equals(name)) {
                return OptionalInt.empty(); // another took it first
            }
            quarry = nearest.get().entityId();
            countAtStrike = OptionalInt.empty();
            lastSeen = nearest.get().position();
            unseenTicks = 0;
            huntTicks = 0;
            LOG.info("{} hunts the animal at {}", name, lastSeen);
        }
        Optional<TrackedEntity> seen = world.gameNear(soldier, radius * 2).stream()
                .filter(e -> e.entityId() == quarry).findFirst();
        if (seen.isEmpty()) {
            // Gone from the tracker: killed, most likely, if it was within reach last we saw it - and struck this hunt;
            // unstruck, it died to something else or walked off, and the pack's count is no kill's to answer.
            boolean near = distance(soldier, lastSeen) <= BodyMeasures.ATTACK_REACH + 1;
            boolean killed = near && countAtStrike.isPresent();
            if (++unseenTicks > LOST_TICKS || near) {
                LOG.info("{} {} the animal it hunted at {}", name, killed ? "killed" : near ? "saw gone, not killed," : "lost", lastSeen);
                claims.remove(quarry, name);
                if (killed) { // a lost one left nothing here to pick up
                    pickup = Optional.of(new Pickup(countAtStrike.getAsInt(), quarry, lastSeen, ticks));
                    answer(pickup.get(), world);
                }
                quarry = null;
            }
            return OptionalInt.empty();
        }
        unseenTicks = 0;
        lastSeen = seen.get().position();
        if (world.stockAt(lastSeen)) {
            LOG.info("{} lets the animal at {} be: on the ground of the force's stock", name, lastSeen);
            claims.remove(quarry, name);
            quarry = null;
            return OptionalInt.empty();
        }
        if (++huntTicks > HUNT_TICKS) {
            LOG.info("{} gives up the chase at {}", name, lastSeen);
            givenUp.put(quarry, ticks + GIVEN_UP_TICKS);
            stop();
            return OptionalInt.empty();
        }
        if (distance(soldier, lastSeen) <= BodyMeasures.ATTACK_REACH && chargeTicks == 0) {
            chargeTicks = charge;
            countAtStrike = OptionalInt.of(dropsHeld()); // before the strike goes: its answer may be the kill, picked up before it's seen gone
            return OptionalInt.of(quarry);
        }
        return OptionalInt.empty();
    }

    private int dropsHeld() {
        return DROPS.stream().mapToInt(inventory::count).sum();
    }

    /** {@code p} answered this tick, or its deadline met. Confirmed or unanswered, it's timed and done; the hunter goes on. */
    private void answer(Pickup p, WorldView world) {
        Answered answered = answered(p, world, this::dropsHeld);
        // On the ground under a drop, not at its height: a drop bounces (Digger's stand).
        dropAt = world.itemsNear(p.fell(), Digger.DROP_RADIUS).stream().findFirst().map(d -> new Position(d.x(), Math.floor(d.y()), d.z()));
        int took = (int) (ticks - p.killTick());
        if (answered instanceof Answered.Confirmed confirmed) {
            LOG.info("{}: pickup confirmed {} ticks after the kill at {}{}", name, took, p.fell(),
                    confirmed.note().isEmpty() ? "" : " - " + confirmed.note());
            timings.timed("pickup", "pickup", Answer.PICKUP.expectedTicks(), took, Timed.Outcome.CONFIRMED);
            pickup = Optional.empty();
        } else if (took >= Answer.PICKUP.deadlineTicks()) {
            LOG.warn("{}: step 'pickup' failed - expected the drops of the animal killed at {} within {} ticks; they didn't come",
                    name, p.fell(), Answer.PICKUP.deadlineTicks());
            timings.timed("pickup", "pickup", Answer.PICKUP.expectedTicks(), took, Timed.Outcome.UNANSWERED);
            pickup = Optional.empty();
        }
        if (pickup.isEmpty()) {
            dropAt = Optional.empty();
        }
    }

    /**
     * {@code p}'s answer now, the count of what game drops read by {@code held}: the world read first, then the count. A
     * drop walked onto between the two reads is then seen near and its count risen - confirmed; read the other way, the
     * old count and no drop near would be taken for none dropped.
     */
    static Answered answered(Pickup p, WorldView world, java.util.function.IntSupplier held) {
        boolean removed = world.gameNear(p.fell(), Digger.DROP_RADIUS).stream().noneMatch(e -> e.entityId() == p.quarry());
        boolean dropsNear = !world.itemsNear(p.fell(), Digger.DROP_RADIUS).isEmpty();
        int now = held.getAsInt();
        return PickupAnswer.of(p.countBefore(), now, removed, dropsNear);
    }

    private static double distance(Position a, Position b) {
        return Math.sqrt(Math.pow(a.x() - b.x(), 2) + Math.pow(a.y() - b.y(), 2) + Math.pow(a.z() - b.z(), 2));
    }

    /** Stops the hunt under way. */
    public synchronized void stop() {
        if (quarry != null) {
            claims.remove(quarry, name);
        }
        // A pickup still waiting is left untimed, as a script's interrupted act is: no answer came, and none was due yet.
        pickup = Optional.empty();
        dropAt = Optional.empty();
        quarry = null;
        lastSeen = null;
    }
}
