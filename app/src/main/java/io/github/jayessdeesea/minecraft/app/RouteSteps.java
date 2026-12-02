package io.github.jayessdeesea.minecraft.app;

import static io.github.jayessdeesea.minecraft.app.SiteGeometry.overlaps;

import io.github.jayessdeesea.minecraft.bot.DeterministicSoldier;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.supply.Builder;
import io.github.jayessdeesea.minecraft.bot.supply.Footing;
import io.github.jayessdeesea.minecraft.bot.world.ChunkCache;
import io.github.jayessdeesea.minecraft.bot.world.WorldModel;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One soldier's route steps: the block its walk asks to have put under or in front of it, held back while
 * another body is in the cell or the server keeps refusing the cell, and otherwise put down and recorded as
 * scaffolding. Its state is its own soldier's - the refusal count and whose body it last waited on - and it
 * is touched on that soldier's tick alone.
 */
final class RouteSteps {

    private static final Logger LOG = LogManager.getLogger(RouteSteps.class);

    /** How many times in a row a step goes into one cell before it's taken as refused. */
    static final int STEP_TRIES = 8;
    /** How long a refused step's cell is left alone. */
    static final long STEP_REFUSED_MILLIS = 10_000;
    /** The state id cobblestone stands in the world model as, until the server's update says what landed. */
    static final int COBBLESTONE_STATE = 14;

    private final String name;
    private final LongSupplier clock;
    private final ChunkCache chunkCache;
    private final WorldModel world;
    private final Map<String, DeterministicSoldier> activeSoldiers;
    /** The steps every soldier has built and not yet taken down, and when each went down - the runner's, shared. */
    private final Set<BlockPos> scaffolding;
    private final Map<BlockPos, Long> stepPlacedAt;
    private final BiConsumer<String, String> blocksThatStopped;
    private final Predicate<BlockPos> builtCell;

    /** This soldier's last step put down - its cell, how many times in a row, since when. */
    private Object[] lastStep;
    /** Whose body this soldier's step last waited on. */
    private String bodyInTheWay;

    RouteSteps(String name, LongSupplier clock, ChunkCache chunkCache, WorldModel world, Map<String, DeterministicSoldier> activeSoldiers,
            Set<BlockPos> scaffolding, Map<BlockPos, Long> stepPlacedAt, BiConsumer<String, String> blocksThatStopped,
            Predicate<BlockPos> builtCell) {
        this.name = name;
        this.clock = clock;
        this.chunkCache = chunkCache;
        this.world = world;
        this.activeSoldiers = activeSoldiers;
        this.scaffolding = scaffolding;
        this.stepPlacedAt = stepPlacedAt;
        this.blocksThatStopped = blocksThatStopped;
        this.builtCell = builtCell;
    }

    /**
     * The soldier's step this tick, if its walk asked for one and neither a body nor the server's refusals hold it
     * back: a torch in the cell is broken first - it goes at a touch, and the server won't put a block where one
     * is - then the block goes in over an open cell, stands in the world model as cobblestone until the server's
     * update says which (ChunkCache.standIn), and is recorded as scaffolding. {@code audit} runs just before the
     * block is put, {@code placed} just after it is recorded.
     */
    void tick(DeterministicSoldier soldier, PlaySession session, Footing footing, Runnable audit, Consumer<BlockPos> placed) {
        soldier.takePlacement().filter(cell -> !bodyIn(cell)).filter(cell -> !refusedStep(cell)).ifPresent(cell -> {
            if (world.isTorch(cell.x(), cell.y(), cell.z())) {
                session.startDigging(cell.x(), cell.y(), cell.z());
                session.finishDigging(cell.x(), cell.y(), cell.z());
            }
            audit.run();
            Builder.support(world, cell).flatMap(face -> footing.placeStep(cell, face, builtCell.test(cell)))
                    .ifPresent(block -> {
                        chunkCache.standIn(cell.x(), cell.y(), cell.z(), COBBLESTONE_STATE, clock.getAsLong());
                        scaffolding.add(cell);
                        stepPlacedAt.put(cell, clock.getAsLong());
                        placed.accept(cell);
                    });
        });
    }

    /**
     * Whether another soldier's body is in {@code cell}, so the server won't place a block there: the
     * step waits for it to move, not sent to be refused. Live (field333), Bob pillared up into the
     * cell Alice stood in at the hill's top, and his step was refused and read as the model's fault -
     * "a refused step at air". Said once each time the one in the way changes.
     */
    private boolean bodyIn(BlockPos cell) {
        Optional<String> in = activeSoldiers.entrySet().stream().filter(e -> !e.getKey().equals(name))
                .filter(e -> overlaps(e.getValue().status().position(), cell)).map(Map.Entry::getKey).findFirst();
        if (in.isPresent() && !in.get().equals(bodyInTheWay)) {
            LOG.info("[{}] its step at {} {} {} waits for {} to move out of it", name, cell.x(), cell.y(), cell.z(), in.get());
        }
        bodyInTheWay = in.orElse(null);
        return in.isPresent();
    }

    /**
     * Whether this soldier's step at {@code cell} is one the server keeps refusing - put there
     * {@link #STEP_TRIES} times running - and so not put again for a while: the soldier stands,
     * and the stuck alarm and the recovery drill take it from there. Live, a builder put one step
     * every tick for four minutes, 700 times, standing in the cell it was putting it in.
     */
    private boolean refusedStep(BlockPos cell) {
        long now = clock.getAsLong();
        Object[] last = lastStep;
        if (last != null && last[0].equals(cell)) {
            int tries = (int) last[1] + 1;
            if (tries == STEP_TRIES) {
                // With the world model's block there and under it, as state ids (the server's reports
                // name them): live, a step refused every 10 s in the dig went into a cell neither air nor
                // anything a shovel, pickaxe, axe or hoe takes, and the probes couldn't name it.
                String there = chunkCache.describeAt(cell.x(), cell.y(), cell.z());
                LOG.warn("[{}] its step at {} {} {} keeps being refused - left for {} s; the model has {} there, {} under it", name,
                        cell.x(), cell.y(), cell.z(), STEP_REFUSED_MILLIS / 1000, there, chunkCache.describeAt(cell.x(), cell.y() - 1, cell.z()));
                blocksThatStopped.accept("a refused step", there);
            }
            if (tries >= STEP_TRIES && now - (long) last[2] < STEP_REFUSED_MILLIS) {
                lastStep = new Object[]{cell, tries, last[2]};
                return true;
            }
            lastStep = new Object[]{cell, tries >= STEP_TRIES ? 1 : tries, tries >= STEP_TRIES ? now : last[2]};
            return false;
        }
        lastStep = new Object[]{cell, 1, now};
        return false;
    }
}
