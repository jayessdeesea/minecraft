package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.protocol.ItemSlot;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import io.github.jayessdeesea.minecraft.bot.Hands;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The tick loop's small pure helpers: an inventory slot as the server sends it, a routine's turn at the hands. */
final class Slots {

    private Slots() {
    }

    /** One inventory slot, its enchantments named through this session's synced registry. */
    static Kit setSlot(Inventory inventory, int slot, Optional<ItemSlot> item, List<String> enchantmentNames) {
        if (item.isEmpty()) {
            return inventory.setSlot(slot, null);
        }
        Map<String, Integer> named = new HashMap<>();
        item.get().enchantments().forEach((id, level) -> {
            if (id < 0 || id >= enchantmentNames.size()) {
                throw new IllegalStateException("enchantment " + id + " isn't in the synced registry of " + enchantmentNames.size());
            }
            named.put(enchantmentNames.get(id), level);
        });
        return inventory.setSlot(slot, new int[]{item.get().itemId(), item.get().count()}, named);
    }

    /**
     * The inventory's full Contents, every slot as {@link #setSlot} applies one, then counted as a click's answer
     * ({@link Inventory#contentsAnswered}) - after the last slot is in, so a click that reads the count first and its
     * outcome after never sees the count without the slots - while the {@code clicksSent} on its connection outnumber the
     * answers: one no click asked for, at login or a respawn, answers none (bot.script.SlotAnswer).
     */
    static Kit setContents(Inventory inventory, List<Optional<ItemSlot>> slots, List<String> enchantmentNames, int clicksSent) {
        for (int slot = 0; slot < slots.size(); slot++) {
            setSlot(inventory, slot, slots.get(slot), enchantmentNames);
        }
        return inventory.contentsAnswered(clicksSent);
    }

    /** The clicks sent on the connection {@code ready}, 0 before it is. */
    static int clicksSent(java.util.concurrent.CompletableFuture<io.github.jayessdeesea.minecraft.protocol.PlaySession> ready) {
        return Optional.ofNullable(ready.getNow(null)).map(io.github.jayessdeesea.minecraft.protocol.PlaySession::clicksSent).orElse(0);
    }

    /** {@code it} in {@code set} exactly while {@code in}: membership that follows a condition, cycle by cycle. */
    static <T> void member(java.util.Set<T> set, T it, boolean in) {
        if (in) {
            set.add(it);
        } else {
            set.remove(it);
        }
    }

    /** One routine's turn at the soldier's hands. */
    static Hands.Turn turn(BooleanSupplier active, Consumer<Boolean> tick) {
        return new Hands.Turn() {
            @Override
            public boolean active() {
                return active.getAsBoolean();
            }

            @Override
            public void tick(boolean free) {
                tick.accept(free);
            }
        };
    }
}
