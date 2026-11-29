package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A routine's acts - an item eaten, crafted or taken - noted by the routine that did it, on the soldier's tick, for the
 * tick to take ({@link #takeActs}) and the shell to stamp; items by their registry names. Tick thread only.
 */
public interface Acts {

    /** The acts noted since the last take, oldest first; none noted twice. */
    List<Act.Note> takeActs();

    /** An item's registry name, or {@code "item N"} for one the registry doesn't count. */
    static String itemName(int itemId) {
        return ItemClassRegistry.nameOf(itemId).orElse("item " + itemId);
    }

    /**
     * The acts of the routine holding the hands as {@code routine}, kept till taken: one a routine, shared with what it
     * works through - an armourer's crafter and fitter note into the armourer's.
     */
    final class Kept implements Acts {

        private final Hands.Routine routine;
        private final List<Act.Note> notes = new ArrayList<>();

        public Kept(Hands.Routine routine) {
            this.routine = routine;
        }

        /** {@code count} of {@code item} - eaten, crafted, taken - with {@code detail}, where the soldier stands. */
        public void did(Act.Kind kind, String item, int count, Map<String, Object> detail) {
            notes.add(new Act.Note(kind, item, "", "", count, Optional.empty(), routine.name(), detail));
        }

        /**
         * Each item whose count went from {@code before} to more in {@code after} - by item id - an act of the gain, by its
         * registry name, with {@code detail}; none for an item that didn't gain.
         */
        public void gained(Act.Kind kind, Map<Integer, Integer> before, Map<Integer, Integer> after, Map<String, Object> detail) {
            after.forEach((item, count) -> {
                int gain = count - before.getOrDefault(item, 0);
                if (gain > 0) {
                    did(kind, itemName(item), gain, detail);
                }
            });
        }

        @Override
        public List<Act.Note> takeActs() {
            List<Act.Note> taken = List.copyOf(notes);
            notes.clear();
            return taken;
        }
    }
}
