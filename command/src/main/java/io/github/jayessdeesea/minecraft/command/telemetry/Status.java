package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Condition;
import io.github.jayessdeesea.minecraft.command.Position;

import java.util.Map;
import java.util.Optional;

/**
 * A soldier's SITREP status, every 5 s: the stamp's unit the soldier, its {@code orderId} the tasking it reports under.
 *
 * @param report      its report, in full
 * @param reportKind  the kind of report
 * @param order       its order in a few words
 * @param orderKind   the kind of order
 * @param blocksKnown whether the world model has block data where it stands: ground with none reads solid
 * @param condition   its health, food, deaths and kit, once the server has reported them
 * @param activity    what it's doing, in words; empty before its first tick
 * @param hands       the routine holding its hands; empty while free
 * @param carried     what it carries, by class of item
 */
public record Status(Stamp stamp, String report, String reportKind, String order, String orderKind, Position at,
                     boolean blocksKnown, Optional<Condition> condition, String activity, String hands,
                     Map<String, Integer> carried) implements ForceEvent {

    public Status {
        carried = Map.copyOf(carried);
    }
}
