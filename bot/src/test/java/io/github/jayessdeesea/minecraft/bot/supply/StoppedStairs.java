package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

/**
 * A mine whose stairs stop short of its level: 113 steps, the first {@link #CUT} cut, over a cave under the next that
 * nothing bridges; the main tunnel cut, so branch 2's stand reads open far below. Each test makes its own.
 */
public final class StoppedStairs {

    public static final int GROUND = 64;
    public static final int CUT = 22;

    public final Staircase stairs = new Staircase(new BlockPos(0, GROUND, 0), GROUND - 113);
    /** The cells open under the ground: the steps and the main tunnel cut, and the cave. */
    public final Set<BlockPos> open = new HashSet<>();

    public StoppedStairs() {
        IntStream.range(0, CUT).forEach(k -> open.addAll(stairs.cells(k)));
        BlockPos gap = stairs.step(CUT).offset(0, -1, 0);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -4; dy <= 0; dy++) {
                    open.add(gap.offset(dx, dy, dz));
                }
            }
        }
        stairs.cuts().stream().filter(c -> c.tunnel() == 0).forEach(c -> open.addAll(c.cells()));
    }

    /** The ground, each look at it counted in {@code looks}. */
    public WorldView world(AtomicLong looks) {
        return new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                looks.incrementAndGet();
                return y < GROUND && !open.contains(new BlockPos(x, y, z));
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
    }

    public WorldView world() {
        return world(new AtomicLong());
    }

    /** Branch 2's first stand: its root on the main tunnel. */
    public BlockPos branchRoot() {
        return stairs.cuts().stream().filter(c -> c.tunnel() == 2).findFirst().orElseThrow().stand();
    }

    /** A session that answers nothing: a miner here only stands and waits. */
    public static PlaySession idle() {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
    }

    public static Position centre(BlockPos cell) {
        return new Position(cell.x() + 0.5, cell.y(), cell.z() + 0.5);
    }
}
