package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Acts;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;

/**
 * Every block a soldier digs or places, and every blow it strikes or arrow it looses, as an act of the soldier's
 * (operator, 2026-11-21: audit what a soldier places and validate it was right; 2026-11-23: when the anti-entropy runs,
 * know who took what was built apart; and at every height). All of them go through one session a soldier, this one
 * wrapping its {@link PlaySession}: a placing is {@link PlaySession#useBlockFace} with a block in hand, a dig
 * {@link PlaySession#finishDigging}, a blow {@link PlaySession#attack}, an arrow {@link PlaySession#releaseUseItem} of a
 * bow drawn long enough to fire - each said with what was in hand and which routine had its hands. Each is an act as
 * sent, not as the server confirmed it: a placing or a dig it refuses is an act all the same. Each soldier's loop of breaking and
 * placing a cell over and over, above the sea, is said as its report ({@link LoopReports}). Thread-safe: each soldier's
 * tick writes, any reads.
 */
final class PlacementAudit {

    /** What's placed as a block, as opposed to used on one - a hoe, a bucket, seeds, bread. */
    static final Set<ItemClass> BLOCKS = Set.of(ItemClass.COBBLESTONE, ItemClass.DIRT, ItemClass.PLANKS, ItemClass.LOG,
            ItemClass.CRAFTING_TABLE, ItemClass.FURNACE, ItemClass.TORCH, ItemClass.CHEST, ItemClass.LADDER, ItemClass.FENCE,
            ItemClass.FENCE_GATE, ItemClass.SAPLING, ItemClass.WOOL, ItemClass.BED);
    /**
     * A cell with no block in it to break - air or a fluid: a dig there breaks nothing, and the server ignores it. Named,
     * because the block table's classes don't part them from what breaks (its hazards take in waterlogged blocks and fire).
     */
    private static final Set<String> NOTHING_TO_BREAK = Set.of("air", "cave_air", "void_air", "water", "lava", "bubble_column");

    /** What's at a cell, by the world model, as the dig is sent - before the server's word that it's gone: the block's name. */
    interface Named {
        String at(int x, int y, int z);
    }

    private final LongSupplier clock;
    private final Named named;
    /** The kind of entity an id is, named, or empty for one no connection sees. */
    private final IntFunction<String> entities;
    /** Where each soldier's acts go, with its name: its state, to stamp them. */
    private final BiConsumer<String, Act.Note> acts;
    /** Which routine has each soldier's hands this tick - "route step" while its walk puts one, "none" free. */
    private final Map<String, String> routines = new ConcurrentHashMap<>();
    /**
     * The item each soldier's hotbar slot holds by what it sent, ahead of the server's word: a swap into the hotbar is in
     * hand for the next use, while the inventory still holds what was there till the server answers - live (field611),
     * route steps of dirt read as a sapling and a fence. By soldier, then hotbar slot: the item and when it was sent, good
     * for {@link #SENT_MILLIS} - by then the server's answer has the inventory right.
     */
    private final Map<String, Map<Integer, long[]>> sent = new ConcurrentHashMap<>();
    /** How long a swap sent stands for what's in hand, ahead of the server's answer. */
    static final long SENT_MILLIS = 2_000;
    /** The hotbar slot each soldier last selected, by what it sent. */
    private final Map<String, Integer> selected = new ConcurrentHashMap<>();
    /** What each soldier's walk said of the step it's putting: its goal, and the walk round there is or isn't. */
    private final Map<String, String> stepWhy = new ConcurrentHashMap<>();
    /** Each soldier's breaks and placings by cell: its report of a loop (the audit's test reads it). */
    final LoopReports loops = new LoopReports();
    /** How long a bow is drawn before its release looses an arrow: three ticks - let go of sooner, it fires nothing. */
    static final long DRAW_MILLIS = 150;
    /** When each soldier began to draw its bow, by what it sent; gone once let go of. */
    private final Map<String, Long> drawn = new ConcurrentHashMap<>();

    /**
     * @param named    what the world model has at a cell, by name
     * @param entities the kind of entity an id is, named, or empty
     * @param acts     where a soldier's acts go, with its name
     */
    PlacementAudit(LongSupplier clock, Named named, IntFunction<String> entities, BiConsumer<String, Act.Note> acts) {
        this.clock = clock;
        this.named = named;
        this.entities = entities;
        this.acts = acts;
    }

    /** {@code soldier}'s hands this tick: {@code routine}'s, or none. */
    void routine(String soldier, Optional<?> routine) {
        routines.put(soldier, routine.map(Object::toString).orElse("none"));
    }

    /** {@code soldier}'s walk putting a step this tick - no routine has its hands for it - and {@code why}, said with it. */
    void routeStep(String soldier, String why) {
        routines.put(soldier, "route step");
        stepWhy.put(soldier, why);
    }

    /** {@code session}, its digs, placings, blows and arrows {@code soldier}'s acts, with what {@code inventory} holds in hand. */
    PlaySession wrap(String soldier, PlaySession session, Inventory inventory) {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "useBlockFace" -> placed(soldier, (int) args[0], (int) args[1], (int) args[2], (BlockFace) args[3], inventory);
                case "finishDigging" -> broke(soldier, (int) args[0], (int) args[1], (int) args[2], inventory);
                case "selectHotbarSlot" -> selected.put(soldier, (int) args[0]);
                case "attack" -> struck(soldier, Optional.ofNullable(entities.apply((int) args[0])).orElse(""), inventory);
                case "useItem" -> {
                    if ("bow".equals(inHand(soldier, inventory))) {
                        drawn.put(soldier, clock.getAsLong());
                    }
                }
                case "releaseUseItem" -> {
                    Long from = drawn.remove(soldier);
                    if (from != null && clock.getAsLong() - from >= DRAW_MILLIS && "bow".equals(inHand(soldier, inventory))) {
                        struck(soldier, "", inventory); // an arrow loosed, at no one known
                    }
                }
                default -> {
                }
            }
            // A swap is read as it is sent, before the server's answer moves it, and recorded once it went: one the session
            // refused moved nothing.
            Runnable swap = method.getName().equals("swapWithHotbar") ? swapped(soldier, (int) args[2], (int) args[3], inventory) : () -> { };
            try {
                Object answer = method.invoke(session, args);
                swap.run();
                return answer;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /**
     * A block {@code soldier} breaks, as the world model had it when the dig was sent - the server's word that it's gone
     * comes after - with what was in hand. A dig on an empty cell (a flower's cell cleared before a till, a step's cell
     * before a placing) or a fluid breaks nothing, and is no act; at sea level or over it, it is still its loop's.
     */
    private void broke(String soldier, int x, int y, int z, Inventory inventory) {
        String routine = routines.getOrDefault(soldier, "none");
        if (y >= SoldierRunner.SEA_LEVEL) {
            loops.cell(soldier, "breaks", x, y, z, routine, clock.getAsLong()); // a loop is the digs it sends, whatever they break
        }
        String block = named.at(x, y, z);
        if (!NOTHING_TO_BREAK.contains(block)) {
            acts.accept(soldier, new Act.Note(Act.Kind.DIG, block, inHand(soldier, inventory), "", 1, Optional.of(new Position(x, y, z)), routine, Map.of()));
        }
    }

    /** A block put by {@code soldier} on the face of the block at (x, y, z): what was in hand, at the face's cell. A tool used on a block puts none. */
    private void placed(String soldier, int x, int y, int z, BlockFace face, Inventory inventory) {
        Optional<ItemClass> item = ItemClassRegistry.classOf(held(soldier, selected.getOrDefault(soldier, inventory.heldHotbarSlot()), inventory));
        if (item.filter(BLOCKS::contains).isEmpty()) {
            return;
        }
        int cx = x + face.dx, cy = y + face.dy, cz = z + face.dz;
        String routine = routines.getOrDefault(soldier, "none");
        Map<String, Object> detail = new HashMap<>(Map.of("class", item.get().name().toLowerCase(Locale.ROOT)));
        if (routine.equals("route step")) {
            detail.put("why", stepWhy.getOrDefault(soldier, ""));
        }
        acts.accept(soldier, new Act.Note(Act.Kind.PLACE, inHand(soldier, inventory), "", "", 1, Optional.of(new Position(cx, cy, cz)), routine, detail));
        if (cy > SoldierRunner.SEA_LEVEL) {
            loops.cell(soldier, "puts", cx, cy, cz, routine, clock.getAsLong());
        }
    }

    /** A blow, or an arrow, by {@code soldier} at an entity of kind {@code target}, with what was in hand. */
    private void struck(String soldier, String target, Inventory inventory) {
        acts.accept(soldier, new Act.Note(Act.Kind.ATTACK, "", inHand(soldier, inventory), target, 1, Optional.empty(),
                routines.getOrDefault(soldier, "none"), Map.of()));
    }

    /** {@code soldier}'s swap of inventory {@code slot} with hotbar slot {@code hotbar}: what each holds is the other's, till the server answers. */
    private Runnable swapped(String soldier, int slot, int hotbar, Inventory inventory) {
        Map<Integer, long[]> mine = sent.computeIfAbsent(soldier, k -> new ConcurrentHashMap<>());
        long now = clock.getAsLong();
        long[] before = mine.get(-1 - slot); // a slot swapped from just before: what went there
        int into = before != null && now - before[1] < SENT_MILLIS ? (int) before[0] : inventory.itemAt(slot);
        int out = held(soldier, hotbar, inventory);
        return () -> {
            mine.put(hotbar, new long[]{into, now});
            mine.put(-1 - slot, new long[]{out, now});
        };
    }

    /** What {@code soldier} holds in its main hand, by name: "hand" with nothing. */
    private String inHand(String soldier, Inventory inventory) {
        int item = held(soldier, selected.getOrDefault(soldier, inventory.heldHotbarSlot()), inventory);
        return item < 0 ? "hand" : Acts.itemName(item);
    }

    /**
     * What {@code soldier}'s hotbar slot {@code hotbar} holds: what it swapped there, else what the inventory says. A swap's
     * button past the hotbar is the off hand's (40): read as a hotbar slot, a shield put on failed its soldier's tick.
     */
    private int held(String soldier, int hotbar, Inventory inventory) {
        long[] swapped = sent.getOrDefault(soldier, Map.of()).get(hotbar);
        return swapped != null && clock.getAsLong() - swapped[1] < SENT_MILLIS ? (int) swapped[0] : inventory.itemAt(hotbar > 8 ? Inventory.OFF_HAND : Inventory.HOTBAR_FIRST + hotbar);
    }
}
