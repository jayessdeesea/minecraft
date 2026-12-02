package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The simulated server's zombies: 20 health, each walking straight at the nearest living soldier - stopped by a wall in
 * the way - hitting it for 3 once a second within reach, and dying to its blows.
 */
final class SimZombies {

    /** A zombie's reach and its walk, blocks a tick. */
    private static final double REACH = 1.5, STEP = 0.08;
    private static final int HIT = 3, COOLDOWN = 20;
    /** How far a soldier's blow lands. */
    private static final double STRUCK_FROM = 3.5;

    /** A soldier as a zombie sees it, read as it stands now: a blow can kill it, and a death move it, mid-tick. */
    record Target(Supplier<PlayerPosition> at, BooleanSupplier alive, String name, BiConsumer<Integer, String> hurt) {
    }

    enum Hit { NONE, OUT_OF_REACH, HIT, KILLED }

    /** Each zombie: [x, y, z, health, cooldown] by entity ID. */
    private final Map<Integer, double[]> zombies = new LinkedHashMap<>();
    private final SimServer.Terrain blocks;

    SimZombies(SimServer.Terrain blocks) {
        this.blocks = blocks;
    }

    void spawn(int id, double x, double y, double z) {
        zombies.put(id, new double[]{x, y, z, 20, 0});
    }

    int left() {
        return zombies.size();
    }

    /** A tick: each zombie walks at its target, {@code moved} told where it is, and hits it once its cooldown is over. */
    void tick(List<Target> soldiers, BiConsumer<Integer, double[]> moved) {
        for (Map.Entry<Integer, double[]> e : List.copyOf(zombies.entrySet())) {
            double[] z = e.getValue();
            Target target = soldiers.stream().filter(p -> p.alive().getAsBoolean())
                    .min(Comparator.comparingDouble(p -> Math.hypot(p.at().get().x() - z[0], p.at().get().z() - z[2])))
                    .orElse(null);
            if (target == null) {
                continue;
            }
            PlayerPosition at = target.at().get();
            double dx = at.x() - z[0], dz = at.z() - z[2], d = Math.hypot(dx, dz);
            if (d > REACH * 0.8) {
                // Walks straight at it, stopped by a wall in the way.
                double nx = z[0] + dx / d * STEP, nz = z[2] + dz / d * STEP;
                int fy = (int) Math.floor(z[1]);
                if (blocks.at((int) Math.floor(nx), fy, (int) Math.floor(nz)) == SimServer.AIR
                        && blocks.at((int) Math.floor(nx), fy + 1, (int) Math.floor(nz)) == SimServer.AIR) {
                    z[0] = nx;
                    z[2] = nz;
                    moved.accept(e.getKey(), z);
                }
            }
            if (z[4] > 0) {
                z[4]--;
            } else if (d <= REACH && Math.abs(target.at().get().y() - z[1]) < 2) {
                z[4] = COOLDOWN;
                target.hurt().accept(HIT, "death.attack.mob[" + target.name() + ", entity.minecraft.zombie]");
            }
        }
    }

    /** A soldier at {@code from} strikes {@code id} for {@code damage}: NONE when it isn't a zombie. */
    Hit hit(int id, PlayerPosition from, int damage) {
        double[] z = zombies.get(id);
        if (z == null) {
            return Hit.NONE;
        }
        if (Math.hypot(z[0] - from.x(), z[2] - from.z()) > STRUCK_FROM) {
            return Hit.OUT_OF_REACH;
        }
        z[3] -= damage;
        if (z[3] > 0) {
            return Hit.HIT;
        }
        zombies.remove(id);
        return Hit.KILLED;
    }
}
