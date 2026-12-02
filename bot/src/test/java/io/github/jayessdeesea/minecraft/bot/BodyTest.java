package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The soldier's body against the world: what lies under its feet. */
class BodyTest {

    private static final int FEET = 35;

    /**
     * Whether a step leaves the soldier over a drop: nothing to stand on within {@link ContactThresholds#FIGHT_DROP} blocks
     * of its feet, or a hazard other than water before the ground (the operator, 2026-12-01: a soldier does not drop into
     * a hazard). Each column reads down from the row under its feet - a air, s stone, L lava, w water, g a waterlogged
     * block (a hazard to the world model, and water) - and is air below where it ends; {@code east} is the column at x=1,
     * under a body that straddles it at x=0.95.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "stone under its feet,                       s,    '',   false",
            "a three-block drop to stone,                aaas, '',   false",
            "a four-block drop is a drop,                aaaa, '',   true",
            "water three down breaks the fall,           aaw,  '',   false",
            "lava two down before the stone (Pete),      aaLs, '',   true",
            "lava under its feet,                        Ls,   '',   true",
            "stone above lava is ground,                 sL,   '',   false",
            "stone beside lava in a row holds the body,  aaL,  aas,  false",
            "lava beside water in a row is a drop,       aaw,  aaL,  true",
            "lava off the centre before its stone,       aaas, aL,   true",
            "a waterlogged block is water,               gs,   '',   false",
    })
    void overDrop(String row, String under, String east, boolean drop) {
        double x = east.isEmpty() ? 0.5 : 0.95;
        assertEquals(drop, Body.overDrop(columns(under, east), new Position(x, FEET, 0.5)), row);
    }

    /** Column {@code west} at x=0 and {@code east} at x=1, both at z=0, read down from the row under the feet. */
    private static WorldView columns(String west, String east) {
        return new WorldView() {
            private char at(int x, int y, int z) {
                String column = z != 0 ? "" : x == 0 ? west : x == 1 ? east : "";
                int depth = FEET - 1 - y;
                return depth >= 0 && depth < column.length() ? column.charAt(depth) : 'a';
            }

            @Override
            public boolean isSolid(int x, int y, int z) {
                return at(x, y, z) == 's';
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return at(x, y, z) == 'L' || at(x, y, z) == 'w' || at(x, y, z) == 'g';
            }

            @Override
            public boolean isWater(int x, int y, int z) {
                return at(x, y, z) == 'w';
            }

            @Override
            public boolean isDryHazard(int x, int y, int z) {
                return at(x, y, z) == 'L';
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
    }
}
