package io.github.jayessdeesea.minecraft.command.telemetry;

/**
 * What every event carries: when, in the app's time and the world's, and whose it is.
 *
 * @param ts        the app's clock, milliseconds since the epoch
 * @param worldTick the server's game time as last heard; -1 before the first time packet
 * @param dayTick   ticks since sunrise as last heard; -1 before the overworld clock is known
 * @param unit      the soldier, the squad or the platoon leader the event is about
 * @param squad     the squad it belongs to
 * @param orderId   the order it was under; empty where none is named
 */
public record Stamp(long ts, long worldTick, int dayTick, Echelon echelon, String unit, String squad, String orderId) {
}
