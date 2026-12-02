package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.protocol.ChunkUpdate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which chunks the simulated server has sent one soldier, and which it sends next: the square of chunks in view round
 * the one it stands in, each once - on joining, and those that come into view as it crosses a chunk line. Ground never
 * sent is unknown to a soldier, and unknown ground reads as solid: without these a soldier sent past its spawn's
 * chunks stops at their edge with no route, for good. None is unloaded behind it (backlog/sim-served-chunks.md).
 */
final class SimChunks {

    /** A chunk's sections, bottom to top, from y -64 to 319. */
    private static final int SECTIONS = 24;

    private final Set<Long> sent = new HashSet<>();
    private long standsIn = Long.MIN_VALUE;

    /** The chunks, as {x, z}, within {@code view} chunks of the one block ({@code x}, {@code z}) is in that this soldier hasn't been sent: now sent. */
    List<int[]> comeIntoView(double x, double z, int view) {
        int cx = Math.floorDiv((int) Math.floor(x), 16), cz = Math.floorDiv((int) Math.floor(z), 16);
        if (key(cx, cz) == standsIn) {
            return List.of();
        }
        standsIn = key(cx, cz);
        List<int[]> come = new ArrayList<>();
        for (int dx = -view; dx <= view; dx++) {
            for (int dz = -view; dz <= view; dz++) {
                if (sent.add(key(cx + dx, cz + dz))) {
                    come.add(new int[]{cx + dx, cz + dz});
                }
            }
        }
        return come;
    }

    /** The chunk at ({@code cx}, {@code cz}) as the world holds it now, every section of it. */
    static ChunkUpdate chunk(SimServer.Terrain world, int cx, int cz) {
        List<int[]> sections = new ArrayList<>(SECTIONS);
        for (int s = 0; s < SECTIONS; s++) {
            int[] states = new int[4096];
            for (int i = 0; i < 4096; i++) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4 & 15), y = SimServer.MIN_Y + s * 16 + (i >> 8);
                states[i] = world.at(x, y, z);
            }
            sections.add(states);
        }
        return new ChunkUpdate(cx, cz, sections);
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }
}
