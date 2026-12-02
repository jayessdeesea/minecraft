package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.craft.Recipe;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.supply.Fixtures;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Each soldier's hands for a template's fixtures (operator, 2026-11-22: the supply point): while its squad's objective
 * is a step that lays fixtures out - a supply point's template, a mineshaft's head (`FarmMissions.fixtures`) - what it
 * needs made for it, and its turn at putting it up -
 * `bot.supply.Fixtures`, a soldier each, made on its connection: a rejoin's are made again, on its new session, inventory
 * and timings. With no such objective its hands are let go.
 */
final class TemplateFixtures {

    /** A soldier's hands, and the connection they were made on. */
    private record Held(PlaySession session, Fixtures fixtures) {
    }

    private final Map<String, Held> hands = new ConcurrentHashMap<>();

    /** {@code soldier}'s hands on its connection, {@code session}: made again when it has rejoined since. */
    Fixtures of(String soldier, PlaySession session, Inventory inventory, Timings.Kept timings) {
        return hands.compute(soldier, (n, held) -> held != null && held.session() == session ? held
                : new Held(session, new Fixtures(n, session, inventory, timings))).fixtures();
    }

    /** What {@code soldier} needs made to put up {@code stores}' next fixtures: nothing with no supply point to build. */
    Set<Recipe> wants(WorldView world, Optional<Map<ItemClass, List<BlockPos>>> layout, Inventory inventory) {
        return layout.map(l -> Fixtures.wants(world, l, inventory)).orElse(Set.of());
    }

    /** {@code soldier}'s turn: under way while it's putting a kind up; started only free, and out of contact. */
    Hands.Turn turn(String soldier, PlaySession session, Inventory inventory, Timings.Kept timings, Position at, WorldView world, Optional<Map<ItemClass, List<BlockPos>>> stores,
                    boolean threatened, Consumer<Position> lookAt) {
        Fixtures fixtures = of(soldier, session, inventory, timings);
        return new Hands.Turn() {
            @Override
            public boolean active() {
                return fixtures.active();
            }

            @Override
            public void tick(boolean free) {
                if (stores.isEmpty() || threatened) {
                    fixtures.stop();
                    return;
                }
                fixtures.tick(at, world, stores.get(), free);
                fixtures.lookAt().ifPresent(lookAt);
            }
        };
    }

    /** Where {@code soldier} stands for the fixture under way. */
    Optional<Position> standAt(String soldier) {
        return Optional.ofNullable(hands.get(soldier)).flatMap(h -> h.fixtures().standAt());
    }
}
