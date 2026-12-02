package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.farm.FarmPlan;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a farmer brings in and sows in passing, and how {@link Farmer#takeYields} reports it. */
class FarmerYieldsTest {

    private static final int GROUND = 63;
    private static final BlockPos WATER = new BlockPos(0, GROUND, 0);
    private static final BlockPos CELL = new BlockPos(1, GROUND, 0);

    private final List<String> sent = new ArrayList<>();
    private final Inventory inventory = new Inventory();
    private final PlaySession session = FakeSession.proxy((proxy, method, args) -> {
                sent.add(method.getName());
                return null;
            });

    private static WorldView field(boolean ripe) {
        return new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y <= GROUND && !new BlockPos(x, y, z).equals(WATER);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return new BlockPos(x, y, z).equals(WATER);
            }

            @Override
            public boolean isFarmland(int x, int y, int z) {
                return new BlockPos(x, y, z).equals(CELL);
            }

            @Override
            public OptionalInt wheatAge(int x, int y, int z) {
                return ripe && new BlockPos(x, y, z).equals(CELL.offset(0, 1, 0)) ? OptionalInt.of(Digger.RIPE) : OptionalInt.empty();
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
    }

    private static int item(ItemClass itemClass) {
        return IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(itemClass))).findFirst().orElseThrow();
    }

    private Map<String, int[]> run(WorldView world, int ticks) {
        Farmer farmer = new Farmer("Bob", session, inventory, new HashSet<>(), new Timings.Kept(Hands.Routine.FARMER));
        for (int i = 0; i < ticks; i++) {
            farmer.tick(new Position(1.5, GROUND + 1, 0.5), world, Optional.of(new FarmPlan(WATER, List.of(CELL))), i > 0);
        }
        return farmer.takeYields();
    }

    @Test
    void aRipeCropWithinReachIsBrokenInPassing() {
        Map<String, int[]> yields = run(field(true), 2);
        assertEquals(List.of(1, 1), List.of(yields.get("harvest")[0], yields.get("harvest")[1]));
        assertEquals(List.of("startDigging", "finishDigging"), sent);
    }

    @Test
    void bareFarmlandWithSeedsInHandIsSownInPassing() {
        inventory.setSlot(Inventory.HOTBAR_FIRST, new int[]{item(ItemClass.SEEDS), 5});
        Map<String, int[]> yields = run(field(false), 2);
        assertEquals(List.of(1, 1), List.of(yields.get("sowing")[0], yields.get("sowing")[1]));
        assertEquals(List.of("useBlockFace"), sent);
    }

    @Test
    void takingYieldsEmptiesThem() {
        Farmer farmer = new Farmer("Bob", session, inventory, new HashSet<>(), new Timings.Kept(Hands.Routine.FARMER));
        Position at = new Position(1.5, GROUND + 1, 0.5);
        farmer.tick(at, field(true), Optional.of(new FarmPlan(WATER, List.of(CELL))), false);
        farmer.tick(at, field(true), Optional.of(new FarmPlan(WATER, List.of(CELL))), true);
        assertEquals(java.util.Set.of("harvest"), farmer.takeYields().keySet());
        assertEquals(Map.of().keySet(), farmer.takeYields().keySet());
    }
}
