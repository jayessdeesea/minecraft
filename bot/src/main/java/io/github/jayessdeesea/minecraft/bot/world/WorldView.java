package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The narrow, read-only slice of world state a {@code DeterministicSoldier}'s tick depends on -
 * not the shared chunk cache or entity tracker themselves. See docs/architecture.md's \"Behavior modeling\"
 * section on why: passing this in as an argument, rather than the soldier holding a reference to
 * the shared structures, is what keeps the per-tick decision testable with a small fake.
 *
 * <p>Both methods are abstract on purpose. A default "no hostiles" would let an implementation that
 * only knows terrain compile and silently blind every soldier to threats; an implementation has to
 * answer both questions explicitly. {@link WorldModel} is the real one.
 */
public interface WorldView {

    /**
     * Block-height-only - checks the block at the given coordinate, not a full ~1.8-block entity
     * bounding box. Coarser than real client collision, deliberately: nothing yet needs the precision.
     */
    boolean isSolid(int x, int y, int z);

    /** Somewhere never to stand in or walk through: water, lava, fire, powder snow. Not solid either. */
    boolean isHazard(int x, int y, int z);

    /** Whether the block at (x, y, z) is a torch - a light a patrol base is lit by. */
    /**
     * Whether every block of the 16-high section holding ({@code x}, {@code y}, {@code z}) is known
     * and passable - air, plants, torches: nothing in it to dig or stand on. False when it isn't
     * known, or a model can't say - never a reason to skip a cell.
     */
    default boolean openSection(int x, int y, int z) {
        return false;
    }

    /**
     * Whether the block in ({@code x}, {@code y}, {@code z}) is itself solid - not the cell over a fence
     * or wall, which {@link #isSolid} reads solid for a body's sake. What a dig asks of the cell over
     * the block it would cut: live (field356), a fence on the hilltop never had an open top, and it and
     * the ground under it stood while the site round it was flattened.
     */
    default boolean solidHere(int x, int y, int z) {
        return isSolid(x, y, z);
    }

    /**
     * Whether (x, y, z) bars a walker: solid, but for a shut gate and the cell over one, which it opens and walks through.
     * One question, since a route asks it of every cell it looks at: a view over chunks answers it in two reads.
     */
    /** Whether (x, y, z) is a floor to stand on: it bars the way and is a block itself, not the cell over a fence. */
    default boolean floors(int x, int y, int z) {
        return barsWay(x, y, z) && solidHere(x, y, z);
    }

    default boolean barsWay(int x, int y, int z) {
        return isSolid(x, y, z) && !isShutGate(x, y, z) && !(isShutGate(x, y - 1, z) && !solidHere(x, y, z));
    }

    default boolean isTorch(int x, int y, int z) {
        return false;
    }

    /**
     * A stamp of the ground round (x, z), {@code chunks} chunks each way: the same while nothing in it changes, so a route
     * planned over it needn't be planned again. A world that can't say gives a new one each time.
     */
    default long stamp(int x, int z, int chunks) {
        return System.nanoTime();
    }

    /** Whether the block at (x, y, z) is a fence gate - solid shut, open to walk through open. */
    default boolean isGate(int x, int y, int z) {
        return false;
    }

    /** Whether the block at (x, y, z) is a fence gate that's shut: to be opened on the way through, and shut behind. */
    default boolean isShutGate(int x, int y, int z) {
        return false;
    }

    /** Whether the block at (x, y, z) is a chest (it's also {@link #isSolid}). */
    default boolean isChest(int x, int y, int z) {
        return false;
    }

    /** The crafting table or furnace at (x, y, z), if there is one (it's also {@link #isSolid}). */
    default Optional<Workstation> workstation(int x, int y, int z) {
        return Optional.empty();
    }

    /**
     * Whether the block is a log a soldier can chop (it's also {@link #isSolid}). A view that knows
     * no blocks' identity - a test's synthetic terrain - has no logs.
     */
    default boolean isLog(int x, int y, int z) {
        return false;
    }

    /** Whether the block is a pointed dripstone's upward tip: a fall onto it adds 2.5 blocks and doubles the damage. */
    default boolean isStalagmite(int x, int y, int z) {
        return false;
    }

    /** Whether the block is cobblestone, plain, mossy or cobbled deepslate - placed, as a rule: soldiers build with it (it's also {@link #isSolid}). */
    default boolean isCobblestone(int x, int y, int z) {
        return false;
    }

    /** Whether the block is plain stone a soldier can quarry (it's also {@link #isSolid}). */
    default boolean isStone(int x, int y, int z) {
        return false;
    }

    /** Whether the block is iron ore a soldier can mine with a stone pickaxe (it's also {@link #isSolid}). */
    default boolean isIronOre(int x, int y, int z) {
        return false;
    }

    /** Whether the block is a water source - what a farm is tilled beside (it's also {@link #isHazard}). */
    default boolean isWaterSource(int x, int y, int z) {
        return false;
    }

    /** The block's state as the world model holds it: empty for one it doesn't know - and from a view that keeps none. */
    default OptionalInt stateIdAt(int x, int y, int z) {
        return OptionalInt.empty();
    }

    /**
     * This world, but with the cell holding {@code stateId} - the state one connection's server sent for it - for a block
     * act's answer to read (bot.script.BlockAnswer): the shared model is every connection's, the last writer winning.
     * Only a view that keeps states has a cell to put one in; any other fails loud.
     */
    default WorldView seeing(int x, int y, int z, int stateId) {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " keeps no block states to see " + x + "," + y + "," + z + " as " + stateId);
    }

    /** What digging the block takes, if it's one a soldier digs: rock, grit, soil, stone, ore. */
    default Optional<Hardness> hardness(int x, int y, int z) {
        return Optional.empty();
    }

    /**
     * Whether farmland at column ({@code x}, {@code z}) is given up - its chunk a farm mission's to flatten and floor - so a
     * clear digs it as soil. Elsewhere farmland is a farm's, and no clear's (Clearing#diggable).
     */
    default boolean farmlandGivenUp(int x, int z) {
        return false;
    }

    /** The block's name and class - "chest C" - or "unknown": what's said of a block the force can't handle (ChunkCache#describeAt). */
    default String describeAt(int x, int y, int z) {
        return "unknown";
    }

    /** The tree whose leaves the block is ("spruce", "oak"), if it's leaves (it's also {@link #isSolid}). */
    default Optional<String> leaves(int x, int y, int z) {
        return Optional.empty();
    }

    /** The tree the block's sapling grows into, if it's a sapling. */
    default Optional<String> sapling(int x, int y, int z) {
        return Optional.empty();
    }

    /** What ore the block is - "copper", "iron", "diamond" - if it's ore. */
    default Optional<String> oreOf(int x, int y, int z) {
        return Optional.empty();
    }

    /**
     * Whether column ({@code x}, {@code z})'s chunk is loaded - its blocks known, not taken for
     * solid because nobody sees them. A view of a world all known says yes.
     */
    default boolean isLoaded(int x, int z) {
        return true;
    }

    /** Whether the block is gravel, which drops flint one time in ten. */
    default boolean isGravel(int x, int y, int z) {
        return false;
    }

    /** Whether the block falls into a hole dug under it: sand, gravel - what's never dug from under it. */
    default boolean falls(int x, int y, int z) {
        return isGravel(x, y, z);
    }

    /** Whether the block is ore of any kind: coal, iron, copper, gold, redstone, lapis, emerald, diamond. */
    default boolean isOre(int x, int y, int z) {
        return false;
    }

    /** Whether the block is water, source or flowing - what a soldier swims in (it's also {@link #isHazard}). */
    default boolean isWater(int x, int y, int z) {
        return false;
    }

    /**
     * Whether the block is a {@link #isHazard hazard} that holds no water - lava, fire, powder snow: one a soldier never
     * drops into. A waterlogged block or a bubble column is a hazard to walk through, but water to fall into. The default
     * is for a world with no waterlogged blocks; the world model's answer is the block registry's.
     */
    default boolean isDryHazard(int x, int y, int z) {
        return isHazard(x, y, z) && !isWater(x, y, z);
    }

    /** Whether a hoe tills the block into farmland: dirt, grass, a dirt path. */
    default boolean isTillable(int x, int y, int z) {
        return false;
    }

    /** Whether the block is short or tall grass, broken for wheat seeds. */
    default boolean isGrassPlant(int x, int y, int z) {
        return false;
    }

    /** Whether nothing is to be built in the cell: a way kept open, a staircase's (a route plans no step in it). */
    default boolean noBuild(int x, int y, int z) {
        return false;
    }

    /** Whether the block is farmland (it's also {@link #isSolid}). */
    default boolean isFarmland(int x, int y, int z) {
        return false;
    }

    /** The wheat's growth stage, 0 to 7 (ripe), if the block is wheat. */
    default OptionalInt wheatAge(int x, int y, int z) {
        return OptionalInt.empty();
    }

    /** Whether the block is soil - dirt, grass, clay - that a soldier digs by hand (it's also {@link #isSolid}). */
    default boolean isSoil(int x, int y, int z) {
        return false;
    }

    /**
     * Where the bodies within {@code radius} of {@code center} are - squadmates and mobs, which a
     * block can't be placed into. A view that tracks no entities sees none.
     */
    default List<Position> bodiesNear(Position center, double radius) {
        return List.of();
    }

    /** Where the players within {@code radius} of {@code center} are - squadmates, perhaps the asker itself. A view that tracks no entities sees none. */
    default List<Position> playersNear(Position center, double radius) {
        return List.of();
    }

    /** As {@link #playersNear(Position, double)}, leaving out the player whose entity is {@code except} - the asker itself. */
    default List<Position> playersNear(Position center, double radius, int except) {
        return playersNear(center, radius);
    }

    /**
     * Whether an animal at {@code at} is the force's stock - brought in and kept where it stands - not game: it is never
     * hunted, for food, wool or feathers. A view told of no stock has none.
     */
    default boolean stockAt(Position at) {
        return false;
    }

    /** Where the dropped items within {@code radius} of {@code center} are, nearest first. A view that tracks no entities sees none. */
    default List<TrackedEntity> gameNear(Position center, double radius) {
        return List.of();
    }

    default List<Position> itemsNear(Position center, double radius) {
        return List.of();
    }

    /** Hostile entities within {@code radius} of {@code center}, nearest first. */
    List<TrackedEntity> nearbyHostiles(Position center, double radius);

    /**
     * Arrows in flight within {@code radius} of {@code center}, nearest first - what a raised shield
     * is for. A view that tracks no entities sees none.
     */
    default List<Position> arrowsNear(Position center, double radius) {
        return List.of();
    }
}
