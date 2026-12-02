package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.HostileMobRegistry;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static io.github.jayessdeesea.minecraft.bot.DeterministicSoldierTest.*;

/** A fight at the edge of a drop: no step in it is taken over a drop, nor into a hazard under a short one. */
class FightAtADropTest {

    @Test
    void backingOffAHostileItStopsAtTheEdgeOfADrop() {
        // A ledge ten blocks up, its edge at x=0: west of it, the ground is at GROUND - 10.
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, 64, 0.5));
        WorldView ledge = withHostileAt(new Position(2.0, 64, 0.5), (x, y, z) -> x >= 0 ? y < GROUND : y < GROUND - 10);

        for (int tick = 0; tick < 20; tick++) {
            alice.tick(ledge);
        }

        assertEquals(64, alice.status().position().y(), 1e-9, "still on the ledge: " + alice.status().position());
    }

    /**
     * A creeper in front in a passage one wide, a ledge at her back with lava two blocks under its lip and stone under
     * that - a short drop to the ground, but into lava: she keeps the ledge and strikes (the operator, 2026-12-01: a
     * soldier does not drop into a hazard). Live, Pete backed off a creeper over such a ledge and died in the lava.
     */
    @Test
    void backingOffACreeperItKeepsALedgeOverLava() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, 64, 0.5));
        WorldView overLava = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return (x >= 0 ? y < GROUND : y < GROUND - 3) || z != 0 && y <= GROUND + 2;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return x < 0 && y == GROUND - 3;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of(new TrackedEntity(1, HostileMobRegistry.typeIdOf("creeper"), new Position(2.0, 64, 0.5)));
            }
        };

        boolean struck = false;
        for (int tick = 0; tick < 20; tick++) {
            struck |= alice.tick(overLava).isPresent();
        }

        assertEquals(64, alice.status().position().y(), 1e-9, "still on the ledge: " + alice.status().position());
        assertTrue(struck, "it strikes the creeper it can't back away from");
    }
}
