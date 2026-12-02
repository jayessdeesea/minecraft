package io.github.jayessdeesea.minecraft.protocol;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The cells one connection's block acts wait on, and the last state its own server sent for each since its watch. The
 * shared world model is written by every soldier's connection, the last writer winning, and the wire's order - a block's
 * update before the acknowledgement covering its act - holds only within one connection: a squadmate's connection a
 * server tick behind can write an older state for the cell after this one's update and ack. So a block act's answer
 * reads the state its own connection delivered ({@link PlaySession#seen}).
 *
 * <p>Written by the connection's I/O thread as each block update arrives, before it handles the acknowledgement that
 * follows; read by the soldier's tick. Bounded: a cell leaves when its answer is decided ({@link #unwatch}), and past
 * {@link #MOST} watched the oldest watch goes - an act never answered leaves its cell behind. A new connection starts
 * with none.
 */
public final class WatchedCells {

    /** The most cells watched at once: far past the acts one soldier has in flight. */
    static final int MOST = 256;
    /** Watched, and nothing seen for it yet. */
    private static final int NONE = Integer.MIN_VALUE;

    private final Map<Long, Integer> cells = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Integer> eldest) {
            return size() > MOST;
        }
    };

    /** Watches the cell afresh: what was seen for it before is forgotten. */
    public synchronized void watch(int x, int y, int z) {
        long key = key(x, y, z);
        cells.remove(key);
        cells.put(key, NONE);
    }

    public synchronized void unwatch(int x, int y, int z) {
        cells.remove(key(x, y, z));
    }

    /** The last state this connection's server sent for the cell since its watch: empty when none has come, or it isn't watched. */
    public synchronized OptionalInt seen(int x, int y, int z) {
        Integer state = cells.get(key(x, y, z));
        return state == null || state == NONE ? OptionalInt.empty() : OptionalInt.of(state);
    }

    /** Block updates this connection's server sent: each for a watched cell is kept, the rest pass. */
    public synchronized void saw(List<BlockChange> changes) {
        if (cells.isEmpty()) {
            return;
        }
        for (BlockChange change : changes) {
            cells.replace(key(change.x(), change.y(), change.z()), change.stateId());
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (y + 2048) & 0xFFF;
    }
}
