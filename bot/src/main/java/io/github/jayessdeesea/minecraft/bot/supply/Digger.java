package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.script.BlockAnswer;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.engineer.Clearing;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.script.Script;
import io.github.jayessdeesea.minecraft.bot.script.Script.Expect;
import io.github.jayessdeesea.minecraft.bot.script.Script.Step;
import io.github.jayessdeesea.minecraft.bot.world.Hardness;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Digging out one block of a material: walk to a cell beside it, take the right thing in hand, dig
 * it for its break time, and pick up what drops. The step {@link Armourer} and {@link Gatherer}
 * repeat; neither owns its timing. Ticked from the owning routine, which is synchronized - this
 * holds no lock of its own.
 *
 * <p>An expect script (docs/architecture.md § Behavior modeling), one per block: the tool is in hand when the
 * server's resent inventory says so; the dig's start when the server acknowledges it; the block is broken when the
 * server's answer to the finish says so - the block's update, or acknowledged with the block still there, refused at
 * once - the break time being the finish's precondition, never its confirmation; and the drop is in when the
 * inventory's count of it rises. Soldiers working the same ground share
 * a set of {@code claims} - blocks and stand cells in use - so each picks a different one; a dig
 * releases its claims when it ends.
 */
final class Digger {

    /** How far a soldier looks for something to dig. */
    static final int SEARCH_RADIUS = 16;
    static final int WALK_TIMEOUT_TICKS = 400;
    /** Ticks a walk is given per block of the way, past {@link #WALK_TIMEOUT_TICKS}: a block a second, round what's in the way. */
    static final int WALK_TICKS_PER_BLOCK = 20;

    /**
     * How long a walk from {@code from} to {@code to} is given before it's a failure: at least
     * {@link #WALK_TIMEOUT_TICKS}, and a second a block of the way. Live, farmers 45 blocks from the
     * camp's farm failed every walk to it, given 20 seconds for each.
     */
    static int walkTicks(Position from, BlockPos to) {
        double blocks = Math.sqrt(Math.pow(to.x() + 0.5 - from.x(), 2) + Math.pow(to.y() - from.y(), 2) + Math.pow(to.z() + 0.5 - from.z(), 2));
        return Math.max(WALK_TIMEOUT_TICKS, (int) Math.ceil(blocks * WALK_TICKS_PER_BLOCK));
    }
    /** For the server to answer: the inventory resent, a block update. */
    static final int ANSWER_TICKS = 40;
    /**
     * A dropped block's pickup delay (10 ticks), with a margin for it to fall, for the soldier to walk
     * onto it where it landed, and for the update to arrive.
     */
    static final int PICKUP_TICKS = 100;
    /** How far from the dug block a drop is looked for: one knocked off a trunk lands a block or two out. */
    static final double DROP_RADIUS = 4;

    /**
     * What to dig, and how. Break times are the server's: hardness 2 for a log, 1.5 for stone, 3
     * for iron ore and 4.5 in deepslate; progress per tick is tool speed / hardness / 30 when the
     * tool is right for the block, so a log by hand (speed 1) takes 60 ticks, stone with a wooden
     * pickaxe (speed 2) 22.5 and deepslate iron ore with a stone one (speed 4) 34 - each given a
     * margin, since the server times every dig and refuses an early finish.
     */
    enum Target {
        /**
         * A log, with the best axe carried - or bare-handed, since a sword wears and digs no faster.
         * Reached up to 3 blocks above the feet.
         */
        LOG(70, 5, null, 0, ItemClass.LOG), // a body's reach up a trunk: 4.5 from the eyes
        /**
         * A log with a block over it, in a clear's way: dug as {@link #LOG} is, but no gatherer's wood ({@link #underTheSky}).
         * Not {@link #OTHER}, whose break time is the hardness table's, which holds none for a log: live (field677), each
         * walk to one was given up a tick in as "the OTHER is gone".
         */
        ROOFED_LOG(70, 5, null, 0, ItemClass.LOG),
        /** A fence gate, shut or open, in a clear's way: wood, hardness 2, with the best axe carried or by hand, as a log. */
        GATE(70, 1, null, 0, null, false),
        /** Plain stone, with a pickaxe - by hand it drops nothing. At feet or head height. */
        STONE(35, 1, ItemClass.PICKAXE, 0, ItemClass.COBBLESTONE),
        /** Cobblestone put down over the camp's floor, with a pickaxe: hardness 2, a third longer than stone. At feet or head height. */
        COBBLESTONE(45, 1, ItemClass.PICKAXE, 0, ItemClass.COBBLESTONE),
        /** Iron ore, with a stone pickaxe or better - a wooden one breaks it for nothing. At feet or head height. */
        IRON_ORE(45, 1, ItemClass.PICKAXE, 1, ItemClass.RAW_IRON),
        /** Copper ore, with a stone pickaxe or better: raw copper - armour where there's no iron. At feet or head height. */
        COPPER_ORE(45, 1, ItemClass.PICKAXE, 1, ItemClass.RAW_COPPER),
        /**
         * Coal ore, with any pickaxe: coal - the smelter's fuel and the torches'. Live, the keep's
         * flattening broke it as any other block and left the coal lying on the floor. At feet or head height.
         */
        COAL_ORE(45, 1, ItemClass.PICKAXE, 0, ItemClass.COAL),
        /**
         * Any other ore - redstone, lapis, gold, emerald, diamond, quartz - with the best pickaxe
         * carried, for what it drops, worth more than any dirt or cobblestone (operator, 2026-11-15).
         * In its own break time from its hardness, as {@link #OTHER}. At feet or head height.
         */
        ORE(Clearing.MAX_DIG_TICKS, 1, ItemClass.PICKAXE, 0, ItemClass.MINERAL),
        /** Short or tall grass, by hand at a touch: wheat seeds, one time in eight. */
        GRASS(3, 1, null, 0, ItemClass.SEEDS, false),
        /** Ripe wheat, by hand at a touch: wheat, and seeds to plant again. */
        WHEAT(3, 1, null, 0, ItemClass.WHEAT),
        /** Gravel, by hand in about a second (hardness 0.6): flint one time in ten, for arrows. At feet or head height. */
        GRAVEL(25, 1, null, 0, ItemClass.FLINT, false),
        /** Dirt or grass at the feet or the ground beside them, by hand in about a second: dirt, for a patrol base's walls. */
        SOIL(25, 0, null, 0, ItemClass.DIRT),
        /** Birch leaves - the tree farm's first choice - by hand: a birch sapling, one time in twenty. */
        BIRCH_LEAVES(10, 3, null, 0, ItemClass.SAPLING, false),
        /** Spruce leaves - the pine, its second - by hand: a spruce sapling, one time in twenty. */
        SPRUCE_LEAVES(10, 3, null, 0, ItemClass.SAPLING, false),
        /** Any tree's leaves, by hand: its sapling, one time in twenty (oak, one in twenty too, and an apple). */
        LEAVES(10, 3, null, 0, ItemClass.SAPLING, false),
        /**
         * Any other block that breaks - glass, sand, planks, andesite - dug to clear it, not for what it
         * drops, which is left: in its own break time from its hardness, with the best pickaxe where a
         * pickaxe is the block's tool and one is carried, otherwise by hand. Up to
         * {@link Clearing#MAX_DIG_TICKS}. At feet or head height.
         */
        OTHER(Clearing.MAX_DIG_TICKS, 1, null, 0, null, false);

        final int digTicks;
        final int reachUp;
        /** What must be in hand, or null for an empty hand. */
        final ItemClass tool;
        /** The pickaxe's least mining tier (ItemClassRegistry.miningTier) that gets the drop. */
        final int tier;
        /** What it drops. */
        final ItemClass drop;
        /** Whether it always drops something - grass mostly drops nothing, and that's a dig done, not a fault. */
        final boolean dropsAlways;

        Target(int digTicks, int reachUp, ItemClass tool, int tier, ItemClass drop) {
            this(digTicks, reachUp, tool, tier, drop, true);
        }

        Target(int digTicks, int reachUp, ItemClass tool, int tier, ItemClass drop, boolean dropsAlways) {
            this.digTicks = digTicks;
            this.reachUp = reachUp;
            this.tool = tool;
            this.tier = tier;
            this.drop = drop;
            this.dropsAlways = dropsAlways;
        }

        /** How far over a log the column is looked up for ground that would put it underground. */
        static final int SKY_LOOK = 48;

        /**
         * Whether nothing but a tree's own logs and leaves stands over {@code log}: a tree's, not a structure's
         * deep underground. Live (field432, field442), an ancient city's dark oak at y=-52 was wood the gatherers
         * of two squads were sent 115 blocks down for.
         */
        static boolean underTheSky(WorldView world, BlockPos log) {
            for (int y = log.y() + 1; y <= log.y() + SKY_LOOK; y++) {
                if (world.isSolid(log.x(), y, log.z()) && !world.isLog(log.x(), y, log.z()) && world.leaves(log.x(), y, log.z()).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        boolean at(WorldView world, BlockPos block) {
            return switch (this) {
                case LOG -> world.isLog(block.x(), block.y(), block.z()) && underTheSky(world, block);
                case ROOFED_LOG -> world.isLog(block.x(), block.y(), block.z());
                case GATE -> world.isGate(block.x(), block.y(), block.z());
                case STONE -> world.isStone(block.x(), block.y(), block.z());
                case COBBLESTONE -> world.isCobblestone(block.x(), block.y(), block.z());
                case IRON_ORE -> world.isIronOre(block.x(), block.y(), block.z());
                case GRAVEL -> world.isGravel(block.x(), block.y(), block.z());
                case COPPER_ORE -> world.oreOf(block.x(), block.y(), block.z()).filter("copper"::equals).isPresent();
                case COAL_ORE -> world.oreOf(block.x(), block.y(), block.z()).filter("coal"::equals).isPresent();
                case ORE -> world.isOre(block.x(), block.y(), block.z());
                case GRASS -> world.isGrassPlant(block.x(), block.y(), block.z());
                case WHEAT -> world.wheatAge(block.x(), block.y(), block.z()).orElse(-1) == RIPE;
                case SOIL -> world.isSoil(block.x(), block.y(), block.z())
                        && (!world.isFarmland(block.x(), block.y(), block.z()) || world.farmlandGivenUp(block.x(), block.z()))
                        && !world.isSolid(block.x(), block.y() + 1, block.z());
                case BIRCH_LEAVES -> world.leaves(block.x(), block.y(), block.z()).filter("birch"::equals).isPresent();
                case SPRUCE_LEAVES -> world.leaves(block.x(), block.y(), block.z()).filter("spruce"::equals).isPresent();
                case LEAVES -> world.leaves(block.x(), block.y(), block.z()).isPresent();
                case OTHER -> world.isSolid(block.x(), block.y(), block.z()) && world.hardness(block.x(), block.y(), block.z()).isPresent();
            };
        }

        /** What digs this for its drop, if the soldier's tools can: its best pickaxe meets the tier. */
        boolean canDig(Inventory inventory) {
            return tool == null || bestTool(inventory) >= 0 && ItemClassRegistry.miningTier(inventory.itemAt(bestTool(inventory)))
                    .orElse(-1) >= tier;
        }

        /** The inventory slot of the fastest axe, or -1. */
        static int bestAxe(Inventory inventory) {
            return fastest(inventory, ItemClassRegistry::axeSpeed);
        }

        /**
         * The slot of the tool {@code block} is dug fastest with, from what's carried, or -1 for none or
         * for a block dug by hand (operator, 2026-11-13: the right tool for the block): the best
         * pickaxe for rock, the fastest axe for wood and chests, the fastest shovel for soil and grit.
         */
        static int toolFor(Hardness block, Inventory inventory) {
            return switch (block.tool()) {
                case PICKAXE -> bestTool(inventory);
                case AXE -> bestAxe(inventory);
                case SHOVEL -> fastest(inventory, ItemClassRegistry::shovelSpeed);
                case HAND -> -1;
            };
        }

        /** Ticks to break {@code block} holding {@code item}, as the server times it, and its margin: a stone pickaxe on cobblestone, 15 and the margin. */
        static int ticksFor(Hardness block, int item) {
            return block.ticks(ItemClassRegistry.miningTier(item).orElse(Hardness.HAND), speedFor(block, item)) + Breacher.MARGIN_TICKS;
        }

        /** The speed of {@code item} as the tool {@code block} wants, or 1 for a hand or the wrong tool. */
        static double speedFor(Hardness block, int item) {
            return switch (block.tool()) {
                case AXE -> ItemClassRegistry.axeSpeed(item).orElse(1);
                case SHOVEL -> ItemClassRegistry.shovelSpeed(item).orElse(1);
                case PICKAXE, HAND -> 1;
            };
        }

        /**
         * The slot of the fastest tool for this, or -1 for none: an axe for a log, a shovel for
         * soil or gravel. Live, the squads dug the camp's ground by hand, four times as slow.
         */
        int speedTool(Inventory inventory) {
            return switch (this) {
                case LOG, ROOFED_LOG, GATE -> bestAxe(inventory);
                case SOIL, GRAVEL -> fastest(inventory, ItemClassRegistry::shovelSpeed);
                default -> -1;
            };
        }

        private double speedOf(int item) {
            return (this == LOG || this == ROOFED_LOG || this == GATE ? ItemClassRegistry.axeSpeed(item) : ItemClassRegistry.shovelSpeed(item)).getAsDouble();
        }

        private static int fastest(Inventory inventory, java.util.function.IntFunction<java.util.OptionalDouble> speedOf) {
            int best = -1;
            double bestSpeed = 0;
            for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
                double speed = speedOf.apply(inventory.itemAt(slot)).orElse(0);
                if (speed > bestSpeed) {
                    best = slot;
                    bestSpeed = speed;
                }
            }
            return best;
        }

        /**
         * Ticks to dig this with what's carried: a log by hand is 60 ticks, with an axe 60 / its
         * speed, and soil or gravel likewise with a shovel - given the same margin as the bare-hand
         * time, since the server refuses an early finish.
         */
        int digTicks(Inventory inventory) {
            int tool = speedTool(inventory);
            if (tool < 0) {
                return digTicks;
            }
            return (int) Math.ceil(digTicks / speedOf(inventory.itemAt(tool)));
        }

        /** The inventory slot of the best pickaxe, or -1. */
        /**
         * The slot of the pickaxe for a job that wants tier {@code needed} (operator, 2026-11-22: not the best pickaxe, the
         * best pickaxe for the job): the lowest tier carried that does it, so the better ones are kept for what only they
         * can take - but stone before wood, rock being the work and wood half its pace. -1 when nothing carried does it:
         * the block is left, never dug for no drop.
         */
        static int pickaxeFor(Inventory inventory, int needed) {
            int chosen = -1, chosenTier = Integer.MAX_VALUE, least = -1, leastTier = Integer.MAX_VALUE;
            for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
                int tier = ItemClassRegistry.miningTier(inventory.itemAt(slot)).orElse(-1);
                if (tier < Math.max(needed, 0)) {
                    continue;
                }
                if (tier >= Hardness.STONE_TIER && tier < chosenTier) {
                    chosen = slot;
                    chosenTier = tier;
                }
                if (tier < leastTier) {
                    least = slot;
                    leastTier = tier;
                }
            }
            return chosen >= 0 ? chosen : least;
        }

        static int bestTool(Inventory inventory) {
            int best = -1;
            int bestTier = -1;
            for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
                int tier = ItemClassRegistry.miningTier(inventory.itemAt(slot)).orElse(-1);
                if (tier > bestTier) {
                    best = slot;
                    bestTier = tier;
                }
            }
            return best;
        }
    }

    /** Wheat's last growth stage. */
    static final int RIPE = 7;
    /** For a drop that may not come: a broken block's drop shows within a few ticks if there is one. */
    static final int MAYBE_DROP_TICKS = 15;

    /** Where to stand, and the block to dig from there. */
    record Spot(Target target, BlockPos stand, BlockPos block) {
    }

    /** How a dig is going. */
    sealed interface Progress {
        record Working() implements Progress {
        }

        record Done() implements Progress {
        }

        record Failed(String why) implements Progress {
        }
    }

    private final PlaySession session;
    private final Inventory inventory;
    private final Set<BlockPos> claims;
    private final Spot spot;
    private final Script script;
    private Position soldierAt;
    private WorldView world;
    private int ticks;
    private int digStarted;
    /** The break time of the dig under way, for what's in hand. */
    private int digTicks;
    private int dropsBefore;
    private boolean pickingUp;
    private int pickupStarted;
    /** Whether the drop has been seen on the ground since the block broke. */
    private boolean dropSeen;
    /** Where the soldier stood when the dig began, for its best walk. */
    private Position startedAt;
    /** The ticks each part of the dig has taken: walk, hand, break, the server's word, pickup. */
    private final int[] phases = new int[5];
    /** The block's break time with the best tool carried, as vanilla gives it, without a margin. */
    private int bestBreak;

    /** Walking speed, blocks a tick: 4.317 a second, no sprint on a routine walk. */
    static final double WALK_PER_TICK = 4.317 / 20;

    /**
     * Where a finished dig's ticks went, against its best (command.LevelPace): {@code bestBreak} is
     * the block's break time with the best tool carried, {@code bestWalk} the straight walk to its
     * stand at walking speed.
     */
    public record Time(int bestBreak, int bestWalk, int walk, int hand, int breaking, int ack, int pickup) {
    }

    /** The dig's time, once it's done. */
    public Time time() {
        int bestWalk = startedAt == null ? 0 : (int) Math.ceil((Math.hypot(spot.stand().x() + 0.5 - startedAt.x(), spot.stand().z() + 0.5 - startedAt.z())
                + Math.abs(spot.stand().y() - startedAt.y())) / WALK_PER_TICK);
        return new Time(bestBreak, bestWalk, phases[0], phases[1], phases[2], phases[3], phases[4]);
    }

    /** The block's break time with the best tool carried for it, vanilla's, with no margin. */
    private int bestBreakTicks() {
        BlockPos b = spot.block();
        return world == null ? 0 : world.hardness(b.x(), b.y(), b.z()).map(h -> {
            int slot = Target.toolFor(h, inventory);
            int item = slot < 0 ? 0 : inventory.itemAt(slot);
            return h.ticks(ItemClassRegistry.miningTier(item).orElse(Hardness.HAND), Target.speedFor(h, item));
        }).orElse(0);
    }

    /**
     * Starts a dig at {@code spot}, claiming its block and stand cell until {@link #release}, its timed acts recorded into
     * {@code timings}, the routine's that digs.
     */
    Digger(String name, PlaySession session, Inventory inventory, Set<BlockPos> claims, Spot spot, Timings.Kept timings) {
        this(name, session, inventory, claims, spot, WALK_TIMEOUT_TICKS, timings);
    }

    /** As {@link #Digger(String, PlaySession, Inventory, Set, Spot, Timings.Kept)}, given {@code walkTicks} to reach the spot. */
    Digger(String name, PlaySession session, Inventory inventory, Set<BlockPos> claims, Spot spot, int walkTicks, Timings.Kept timings) {
        this.session = session;
        this.inventory = inventory;
        this.claims = claims;
        this.spot = spot;
        claims.add(spot.block());
        claims.add(spot.stand());
        Target target = spot.target();
        BlockPos block = spot.block();
        int[] sent = new int[2]; // the start's sequence and the finish's
        List<Step> steps = new ArrayList<>(List.of(
                new Step("walk to " + spot.stand(), () -> {
                }, new Expect("standing beside the " + target, () -> {
                    if (!target.at(world, block)) {
                        throw new IllegalStateException("the " + target + " at " + block + " is gone");
                    }
                    // A block in the stand itself - a step put there since it was chosen, or one the
                    // world model showed as air for a moment: no walk ends in it. Live, builders stood
                    // six minutes on a step of their own, sent to stand inside it.
                    if (world.isSolid(spot.stand().x(), spot.stand().y(), spot.stand().z())) {
                        throw new IllegalStateException("the stand at " + spot.stand() + " has a block in it");
                    }
                    return at(soldierAt, spot.stand());
                }), walkTicks),
                new Step("take " + (target.tool == null ? "an empty hand" : target.tool) + " in hand", this::inHand, this::takeInHand,
                        new Expect((target.tool == null ? "an empty hand" : target.tool) + " in hand", this::inHand), ANSWER_TICKS),
                // The server times the dig itself and refuses a finish before its break time: the break time is the finish's
                // precondition - a wait the protocol imposes, which no answer ends - and the tick after it the finish goes.
                new Step("dig the " + target + " at " + block, () -> {
                    digStarted = ticks;
                    // Rock is timed by its own hardness and the pickaxe in hand, as the server times it - not a time fixed for
                    // the slowest pickaxe, which had a stone one swinging three times as long as the block took.
                    digTicks = target == Target.OTHER || target == Target.ORE || target.tool == ItemClass.PICKAXE && hardnessKnown()
                            ? otherTicks() : target.digTicks(inventory);
                    dropsBefore = target.drop == null ? 0 : dropCount();
                    sent[0] = session.startDigging(block.x(), block.y(), block.z());
                }, BlockAnswer.begun("the dig at " + block + " begun", ANSWER_TICKS, () -> sent[0], session::acknowledged), ANSWER_TICKS),
                new Step("break the " + target, () -> {
                    session.watch(block.x(), block.y(), block.z());
                    sent[1] = session.finishDigging(block.x(), block.y(), block.z());
                }, BlockAnswer.expect("the " + target + " at " + block + " broken", "dig", ANSWER_TICKS, () -> sent[1], session, block,
                        () -> world, w -> !target.at(w, block)),
                        Math.max(target.digTicks, target.tool == ItemClass.PICKAXE ? Clearing.MAX_DIG_TICKS : 0) + Breacher.MARGIN_TICKS + 1)
                        .whenReady(() -> ticks - digStarted > digTicks)));
        if (target.drop != null) {
            // Done once the drop is off the ground: in the pack, or in a squadmate's, which
            // working the same trees often gets there first. Never seen at all is the fault.
            steps.add(new Step("pick up the " + target.drop, () -> {
                    pickingUp = true;
                    pickupStarted = ticks;
                }, new Expect("the " + target.drop + " picked up", () -> {
                    if (dropCount() > dropsBefore) {
                        return true;
                    }
                    boolean onGround = !dropsNear().isEmpty();
                    dropSeen |= onGround;
                    // Lying only where no body can stand: lost, and the dig is done - not waited out.
                    if (!onGround && !dropsAnywhere().isEmpty() && ticks - pickupStarted > MAYBE_DROP_TICKS) {
                        return true;
                    }
                    return dropSeen && !onGround || !target.dropsAlways && !dropSeen && ticks - pickupStarted > MAYBE_DROP_TICKS;
                }), PICKUP_TICKS));
        }
        this.script = new Script(name, steps, List.of(), timings);
    }

    /** For {@link Target#OTHER}: whether the block is a pickaxe's and one is carried - then it's dug with the best. */
    /** For {@link Target#OTHER}: the slot of the tool the block is dug fastest with, from what's carried, or -1 ({@link Target#toolFor}). */
    private int toolForOther() {
        BlockPos b = spot.block();
        return world == null ? -1 : world.hardness(b.x(), b.y(), b.z()).map(h -> Target.toolFor(h, inventory)).orElse(-1);
    }

    /** For {@link Target#OTHER}: its break time, from its hardness and what's in hand, with the server's margin. */
    private int otherTicks() {
        BlockPos b = spot.block();
        int item = inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot());
        int held = ItemClassRegistry.miningTier(item).orElse(Hardness.HAND);
        Hardness hardness = world.hardness(b.x(), b.y(), b.z())
                .orElseThrow(() -> new IllegalStateException("no hardness for the block at " + b + " - it can't be broken"));
        return Target.ticksFor(hardness, item);
    }

    /** Whether the world says how hard its block is: rock's break time is taken from that. */
    private boolean hardnessKnown() {
        BlockPos b = spot.block();
        return world != null && world.hardness(b.x(), b.y(), b.z()).isPresent();
    }

    /** What of its drop it carries: for {@link Target#ORE}, any mineral or diamond - which one an ore drops is its own. */
    private int dropCount() {
        return spot.target() == Target.ORE ? inventory.count(ItemClass.MINERAL) + inventory.count(ItemClass.DIAMOND)
                : inventory.count(spot.target().drop);
    }

    /** Gives up this dig's claims - call once it's done, failed, or abandoned. */
    void release() {
        claims.remove(spot.block());
        claims.remove(spot.stand());
    }

    Spot spot() {
        return spot;
    }

    /** Where the soldier should stand: beside the block while digging, then on the drop wherever it landed. */
    Position standAt() {
        Position stand = new Position(spot.stand().x() + 0.5, spot.stand().y(), spot.stand().z() + 0.5);
        if (!pickingUp) {
            return stand;
        }
        // On the ground under the drop, not at its height: a drop bounces, and a walk held to half a
        // block of it built a step to reach it - live, ninety steps in an hour on the second ground.
        return dropsNear().stream().findFirst().map(d -> new Position(d.x(), Math.floor(d.y()), d.z())).orElse(stand);
    }

    /** Dropped items around the dug block, nearest first. */
    private List<Position> dropsAnywhere() {
        BlockPos block = spot.block();
        return world.itemsNear(new Position(block.x() + 0.5, block.y() + 0.5, block.z() + 0.5), DROP_RADIUS);
    }

    /** Dropped items around the dug block a soldier can stand at, nearest first. */
    private List<Position> dropsNear() {
        BlockPos block = spot.block();
        // Only where a body can stand: one fallen into a gap a block high is lost, not walked to.
        // Live, three builders in turn stood a minute and more over a drop under a dirt block.
        return world.itemsNear(new Position(block.x() + 0.5, block.y() + 0.5, block.z() + 0.5), DROP_RADIUS).stream()
                .filter(at -> standable(world, BlockPos.containing(at.x(), at.y() + 0.01, at.z()))
                        || standable(world, BlockPos.containing(at.x(), at.y() + 0.01, at.z()).offset(0, -1, 0)))
                .toList();
    }

    Progress tick(Position soldier, WorldView world) {
        this.soldierAt = soldier;
        this.world = world;
        ticks++;
        if (startedAt == null) {
            startedAt = soldier;
            bestBreak = bestBreakTicks();
        }
        String now = script.currentStep();
        // The break time is the break step's wait to act, so its own phase; the finish's answer after it, the server's word.
        phases[now.startsWith("walk") ? 0 : now.startsWith("take") ? 1 : now.startsWith("dig") ? 2 : now.startsWith("break") ? (script.waiting() ? 3 : 2) : 4]++;
        return switch (script.tick()) {
            case Script.Status.Running _ -> new Progress.Working();
            case Script.Status.Done _ -> new Progress.Done();
            case Script.Status.Failed(String step, String reason) -> new Progress.Failed(step + ": " + reason);
            case Script.Status.Interrupted(String step, String guard) -> new Progress.Failed(step + ": " + guard);
        };
    }

    private boolean inHand() {
        int item = inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot());
        Optional<ItemClass> held = ItemClassRegistry.classOf(item);
        ItemClass tool = spot.target().tool;
        if (spot.target() == Target.OTHER && toolForOther() >= 0) {
            return item == inventory.itemAt(toolForOther());
        }
        int axe = spot.target().speedTool(inventory);
        if (axe >= 0) {
            return item == inventory.itemAt(axe);
        }
        return tool == null ? held.filter(c -> c == ItemClass.WEAPON).isEmpty()
                : held.equals(Optional.of(tool)) && ItemClassRegistry.miningTier(item).orElse(-1) >= spot.target().tier;
    }

    /**
     * Holds the target's tool from the hotbar (bringing one up from the main inventory if need be),
     * or for no tool an empty hand - an empty hotbar slot, or failing that anything but a weapon.
     */
    private void takeInHand() {
        ItemClass tool = spot.target().tool;
        int forOther = spot.target() == Target.OTHER ? toolForOther() : -1;
        if (forOther >= 0) {
            if (forOther >= Inventory.HOTBAR_FIRST) {
                hold(forOther - Inventory.HOTBAR_FIRST);
            } else {
                session.swapWithHotbar(0, 0, forOther, inventory.heldHotbarSlot()); // stale state: the server resends the inventory
            }
            return;
        }
        int axe = spot.target().speedTool(inventory);
        if (axe >= 0) {
            if (axe >= Inventory.HOTBAR_FIRST) {
                hold(axe - Inventory.HOTBAR_FIRST);
            } else {
                session.swapWithHotbar(0, 0, axe, inventory.heldHotbarSlot());
            }
            return;
        }
        if (tool == null) {
            int choice = -1;
            for (int slot = 0; slot < 9; slot++) {
                int item = inventory.itemAt(Inventory.HOTBAR_FIRST + slot);
                if (item < 0) {
                    choice = slot;
                    break;
                }
                if (choice < 0 && ItemClassRegistry.classOf(item).filter(c -> c == ItemClass.WEAPON).isEmpty()) {
                    choice = slot;
                }
            }
            if (choice < 0) {
                throw new IllegalStateException("every hotbar slot holds a weapon");
            }
            hold(choice);
            return;
        }
        int slot = Target.bestTool(inventory);
        if (!spot.target().canDig(inventory)) {
            throw new IllegalStateException("no " + tool + " good enough to dig " + spot.target() + " with - " + inventory.summary());
        }
        if (slot >= Inventory.HOTBAR_FIRST) {
            hold(slot - Inventory.HOTBAR_FIRST);
        } else {
            session.swapWithHotbar(0, 0, slot, inventory.heldHotbarSlot()); // stale state: the server resends the inventory
        }
    }

    private void hold(int hotbarSlot) {
        session.selectHotbarSlot(hotbarSlot);
        inventory.selectHotbar(hotbarSlot);
    }

    /**
     * The nearest block of {@code target} within {@link #SEARCH_RADIUS} of {@code around} that a
     * soldier can dig: one beside a cell it can stand in (solid below, room for its body), no higher
     * above that cell's floor than the target's reach, and not {@code claimed}. Nearest by the stand
     * cell's distance from {@code around}.
     */
    static Optional<Spot> findSpot(WorldView world, BlockPos around, Set<BlockPos> claimed, Target target) {
        return findSpot(world, around, claimed, target, SEARCH_RADIUS);
    }

    /** As {@link #findSpot(WorldView, BlockPos, Set, Target)}, out to {@code radius} blocks across. */
    static Optional<Spot> findSpot(WorldView world, BlockPos around, Set<BlockPos> claimed, Target target, int radius) {
        return findSpot(world, around, claimed, target, radius, stand -> true);
    }

    /**
     * As {@link #findSpot(WorldView, BlockPos, Set, Target, int)}, its stand one the soldier can
     * {@code reach}: live, stands a block off on a diagonal, walled on both sides, were chosen one
     * after another, each a "no route" CANTCO before it was passed over.
     */
    static Optional<Spot> findSpot(WorldView world, BlockPos around, Set<BlockPos> claimed, Target target, int radius,
                                   Predicate<BlockPos> reach) {
        Spot best = null;
        double bestDistance = Double.MAX_VALUE;
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    BlockPos stand = around.offset(dx, dy, dz);
                    if (claimed.contains(stand) || !standable(world, stand) || !reach.test(stand)) {
                        continue;
                    }
                    for (int[] side : sides) {
                        // Soil also from the ground beside its feet: on flat ground there's none at
                        // feet height, and that's where a pit starts.
                        for (int up = target == Target.SOIL ? -1 : 0; up <= target.reachUp; up++) {
                            BlockPos block = stand.offset(side[0], up, side[1]);
                            if (!claimed.contains(block) && target.at(world, block) && !letsInWater(world, block)) {
                                double distance = Math.hypot(dx, dz) + Math.abs(dy) + up * 0.1;
                                if (distance < bestDistance) {
                                    best = new Spot(target, stand, block);
                                    bestDistance = distance;
                                }
                            }
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * As {@link #findSpot(WorldView, BlockPos, Set, Target, int)}, looked for from the {@code stands}
     * the soldier can get to - at whatever height they lie - not from a slab of cells four blocks
     * above and below {@code around}: on a hillside the trees stand ten blocks up the slope or down
     * it. Live, squads sent for wood among trees found "no LOG within 48 blocks" all day, and the
     * keep's depot went without a chest. Nearest by the stand's distance across from {@code around}.
     */
    static Optional<Spot> findSpotAmong(WorldView world, BlockPos around, Set<BlockPos> claimed, Target target, int radius,
                                        java.util.Collection<BlockPos> stands) {
        Spot best = null;
        double bestDistance = Double.MAX_VALUE;
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (BlockPos stand : stands) {
            int dx = stand.x() - around.x(), dz = stand.z() - around.z();
            if (Math.abs(dx) > radius || Math.abs(dz) > radius || claimed.contains(stand) || !standable(world, stand)) {
                continue;
            }
            // Only a tree at any height: soil and stone are taken near the height asked - in the squad
            // simulation, dirt for a pit's fill was dug out of the pit's own bottom.
            if (!anyHeight(target) && Math.abs(stand.y() - around.y()) > 4) {
                continue;
            }
            for (int[] side : sides) {
                for (int up = target == Target.SOIL ? -1 : 0; up <= target.reachUp; up++) {
                    BlockPos block = stand.offset(side[0], up, side[1]);
                    if (!claimed.contains(block) && target.at(world, block) && !letsInWater(world, block)) {
                        // As the search by height does it, for all but a tree: nearest in height too.
                        double distance = Math.hypot(dx, dz) + (anyHeight(target) ? 0 : Math.abs(stand.y() - around.y())) + up * 0.1;
                        if (distance < bestDistance) {
                            best = new Spot(target, stand, block);
                            bestDistance = distance;
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** What's looked for at any height a soldier can walk to: trees up and down a slope, ore down a mine. */
    private static boolean anyHeight(Target target) {
        return target == Target.LOG || target == Target.IRON_ORE || target == Target.COPPER_ORE;
    }

    static boolean letsInWater(WorldView world, BlockPos block) {
        return Clearing.letsInWater(world, block);
    }

    static boolean standable(WorldView world, BlockPos cell) {
        return world.isSolid(cell.x(), cell.y() - 1, cell.z()) && !world.isSolid(cell.x(), cell.y(), cell.z())
                && !world.isSolid(cell.x(), cell.y() + 1, cell.z()) && !world.isHazard(cell.x(), cell.y(), cell.z());
    }

    private static boolean at(Position soldier, BlockPos cell) {
        return Math.hypot(soldier.x() - (cell.x() + 0.5), soldier.z() - (cell.z() + 0.5)) < 0.6
                && Math.abs(soldier.y() - cell.y()) < 0.6;
    }
}
