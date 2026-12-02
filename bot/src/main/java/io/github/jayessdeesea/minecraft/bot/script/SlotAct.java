package io.github.jayessdeesea.minecraft.bot.script;

/**
 * A container click in flight, held by the work that sent it: what it was, the count of the inventory's full Contents
 * answers when it was sent ({@code bot.world.Inventory.replaced()}), and the tick it was sent.
 */
public record SlotAct(String act, int contentsAtSend, int sentTick) {
}
