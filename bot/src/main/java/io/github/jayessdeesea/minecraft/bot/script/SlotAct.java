package io.github.jayessdeesea.minecraft.bot.script;

/**
 * A container click in flight, held by the work that sent it: what it was, the count of the inventory's full Contents
 * answers ({@code bot.world.Inventory.replaced()}) at which its own answer is in - the connection's clicks sent
 * ({@code PlaySession.clicksSent()}) once its last click went - and the tick it was sent.
 */
public record SlotAct(String act, int answerAt, int sentTick) {
}
