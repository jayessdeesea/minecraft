package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * What each errand yields against the walk it took (operator, 2026-11-21: this is killing productivity - alerts when a
 * worker isn't meeting expectations, and why: the table not close enough, the ground to be bettered; Ned shouldn't
 * suffer in silence). Each spell a routine holds a soldier's hands for - bake, deposit, draw, harvest, hand-off, craft -
 * is accounted: the blocks walked, and the items it moved (the inventory's change, the more of in and out) and used up.
 * Each spell, as it ends, is an {@link Errand} back - the soldier's {@code hands} row of the telemetry
 * (SoldierState.hands): who, which routine, from where, to where farthest, what it moved, and whether it paid
 * ({@link #unpaid}) - the farthest point being the place it walked to, so the row says what moving that place nearer
 * would save. Pure: positions, routines, inventories and the clock handed in, the spells ended back.
 */
final class ErrandLedger {

    /** A spell's walk this long or longer... */
    static final double FAR_BLOCKS = 40;
    /** ...for this many items moved or fewer is a trip that didn't pay. */
    static final int LITTLE_ITEMS = 3;

    /**
     * A spell of {@code routine} with {@code soldier}'s hands, ended as they went to {@code next} ({@link #FREE} with none):
     * begun at {@code since} at {@code from}, out to {@code farthest}, ended at {@code at}; the blocks {@code walked}, the
     * items {@code moved}, the pack's {@code changes} by item, what it {@code used} up by item - none for a
     * {@code transfer}, which only moves them - whether it was {@code unpaid}, and the {@code loop} it closed, if it did.
     */
    record Errand(String soldier, String routine, String next, long since, Position from, Position farthest, Position at, double walked,
                  int moved, Map<String, Integer> changes, Map<String, Integer> used, boolean transfer, boolean unpaid, Optional<String> loop) {

        Errand {
            changes = Map.copyOf(changes);
            used = Map.copyOf(used);
        }

        /** How far out, across the ground, its farthest point was from where it began. */
        double out() {
            return distance(farthest, from);
        }
    }

    /** A spell that walked {@code walked} blocks for {@code moved} items didn't pay: {@link #FAR_BLOCKS} or more for {@link #LITTLE_ITEMS} or fewer. */
    static boolean unpaid(double walked, int moved) {
        return walked >= FAR_BLOCKS && moved <= LITTLE_ITEMS;
    }

    /** A spell under way: its routine, where it began, the walk so far, its farthest point, and what was carried at its start. */
    private static final class Spell {
        final String routine;
        final Position from;
        final long since;
        final Map<String, Integer> carried;
        Position last;
        Position farthest;
        double walked;

        Spell(String routine, Position from, long since, Map<String, Integer> carried) {
            this.routine = routine;
            this.from = from;
            this.since = since;
            this.carried = carried;
            this.last = from;
            this.farthest = from;
        }
    }

    /** A routine's totals over the day. */
    private static final class Totals {
        int spells;
        int unpaid;
        double walked;
        int moved;
    }

    /**
     * Trips that didn't pay, one after another with none between that did, that make a loop: live (field693), Kate walked
     * farm to chest and back every 20 s, Dana chest to workshop for a sword her load put away - each trip said, none
     * counted against the last. A loop is the eval's failure: an [Outcome] SHORT live, none allowed in a simulation.
     */
    static final int LOOP_TRIPS = 4;
    private final Map<String, Integer> unpaidRunning = new HashMap<>();
    private int loops;

    /** Loops found since the start. */
    synchronized int loops() {
        return loops;
    }

    private final Map<String, Spell> spells = new HashMap<>();
    /**
     * What's used up since the start, by item: what each spell of a routine that works its items - crafting, building,
     * eating - had fewer of at its end. Not a routine that only moves them - a deposit, a hand-over, a draw: live
     * (field641), the burn read from the force's stock falling counted every load put in a chest it didn't count, and
     * every soldier gone to rejoin, as burnt - wood 181 logs a day.
     */
    private final Map<String, Integer> consumed = new java.util.TreeMap<>();
    /** The routines that move items between holders, not use them. */
    static final Set<String> TRANSFERS = Set.of("DEPOSITOR", "HANDOVER", "SUPPLY_RUN", "SCAVENGER");
    /** The day's totals by routine, for dawn's review. */
    private final Map<String, Totals> day = new TreeMap<>();
    /** The day's unpaid trips by soldier and routine, and the farthest point each walked to - the place it paid for. */
    private final Map<String, Integer> dayUnpaid = new TreeMap<>();
    private final Map<String, String> dayWhere = new HashMap<>();
    /**
     * Each soldier's rations as last seen with its hands free: a soldier eats between routines, so its rations falling
     * then is food used up - live (field644-645), counting only routines' spells, the burn read 2 rations a day.
     */
    private final Map<String, Integer> freeFood = new HashMap<>();

    /** Whose a soldier's hands are with no routine holding them. */
    static final String FREE = io.github.jayessdeesea.minecraft.command.MissAnswer.FREE;
    /** Each soldier's pack, whose its hands were, and when, at its last tick: what changed since is that routine's doing. */
    private final Map<String, Map<String, Integer>> lastCarried = new HashMap<>();
    private final Map<String, String> lastRoutine = new HashMap<>();
    private final Map<String, Long> lastAt = new HashMap<>();
    /** The routine that last held each soldier's hands, and when: what it picks up just after is still that routine's. */
    private final Map<String, String> lastWorked = new HashMap<>();
    private final Map<String, Long> lastWorkedAt = new HashMap<>();
    /**
     * How long after a routine lets go what's picked up is still its yield: a felled log's item reaches the pack after its
     * dig is done. Live in the squad simulation, woodcutters felling all spell were counted none, every log picked up free.
     */
    static final long PICKUP_MILLIS = 3_000;
    /**
     * What each soldier's routines made - more of an item, its hands theirs - by "soldier routine item", from the start,
     * counted tick by tick: a duty's yield as it comes (command.ShareWatch), not at a spell's end. Not a transfer's.
     */
    private final Map<String, Integer> made = new HashMap<>();
    /** ...and what they spent - fewer of it: a planter's saplings planted. */
    private final Map<String, Integer> spent = new HashMap<>();
    /** How long each soldier's hands were each routine's - {@link #FREE} with none - by "soldier routine", from the start. */
    private final Map<String, Long> held = new HashMap<>();

    /**
     * {@code soldier} at {@code at} and {@code now}, its hands {@code routine}'s or free, carrying {@code carried} - item
     * name to count. Back, the spell that ends at it, if one does.
     */
    synchronized List<Errand> tick(String soldier, Optional<?> routine, Position at, Map<String, Integer> carried, long now) {
        List<Errand> ended = List.of();
        String now_ = routine.map(Object::toString).orElse(null);
        account(soldier, now_ == null ? FREE : now_, carried, now);
        Spell spell = spells.get(soldier);
        if (spell != null) {
            spell.walked += Math.hypot(at.x() - spell.last.x(), at.z() - spell.last.z()) + Math.abs(at.y() - spell.last.y());
            spell.last = at;
            if (distance(at, spell.from) > distance(spell.farthest, spell.from)) {
                spell.farthest = at;
            }
        }
        if (spell != null && !spell.routine.equals(now_)) {
            spells.remove(soldier);
            int moved = moved(spell.carried, carried);
            boolean transfer = TRANSFERS.contains(spell.routine), unpaid = unpaid(spell.walked, moved);
            Map<String, Integer> used = transfer ? Map.of() : used(spell.carried, carried);
            used.forEach((item, fewer) -> consumed.merge(item, fewer, Integer::sum));
            Totals d = day.computeIfAbsent(spell.routine, r -> new Totals());
            d.spells++;
            d.walked += spell.walked;
            d.moved += moved;
            if (moved > LITTLE_ITEMS) {
                unpaidRunning.remove(soldier);
            }
            Optional<String> loop = Optional.empty();
            if (unpaid) {
                // Trip after trip for nothing is a loop, and said as one, once: two rules sending it back and forth.
                if (unpaidRunning.merge(soldier, 1, Integer::sum) == LOOP_TRIPS) {
                    loops++;
                    loop = Optional.of(String.format(Locale.ROOT, "loop: %s has walked %d trips running for nothing, the last its %s out to %s", soldier,
                            LOOP_TRIPS, spell.routine, at(spell.farthest)));
                }
                d.unpaid++;
                String who = soldier + "'s " + spell.routine;
                dayUnpaid.merge(who, 1, Integer::sum);
                dayWhere.put(who, at(spell.farthest) + ", " + Math.round(distance(spell.farthest, spell.from)) + " out");
            }
            ended = List.of(new Errand(soldier, spell.routine, now_ == null ? FREE : now_, spell.since, spell.from, spell.farthest, at, spell.walked,
                    moved, changes(spell.carried, carried), used, transfer, unpaid, loop));
        }
        if (now_ == null) {
            int food = carried.getOrDefault("food", 0);
            Integer was = freeFood.put(soldier, food);
            if (was != null && was > food) {
                consumed.merge("food", was - food, Integer::sum);
            }
        } else {
            freeFood.remove(soldier);
        }
        if (now_ != null && !spells.containsKey(soldier)) {
            spells.put(soldier, new Spell(now_, at, now, Map.copyOf(carried)));
        }
        return ended;
    }

    /** What a spell that began carrying {@code before} and ended carrying {@code after} used up: each item it had fewer of, by how many. */
    private static Map<String, Integer> used(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> used = new TreeMap<>();
        before.forEach((item, was) -> {
            int fewer = was - after.getOrDefault(item, 0);
            if (fewer > 0) {
                used.put(item, fewer);
            }
        });
        return used;
    }

    /** The change in {@code soldier}'s pack since its last tick, put to the routine whose its hands were then, and the time. */
    private void account(String soldier, String routine, Map<String, Integer> carried, long now) {
        String by = lastRoutine.put(soldier, routine);
        Map<String, Integer> before = lastCarried.put(soldier, Map.copyOf(carried));
        Long since = lastAt.put(soldier, now);
        if (since != null) {
            held.merge(soldier + " " + by, now - since, Long::sum);
        }
        if (by != null && !FREE.equals(by)) {
            lastWorked.put(soldier, by);
            lastWorkedAt.put(soldier, since);
        }
        // Picked up with its hands just come free: the routine's that let go.
        String gainedBy = FREE.equals(by) && lastWorked.containsKey(soldier) && now - lastWorkedAt.get(soldier) <= PICKUP_MILLIS
                ? lastWorked.get(soldier) : by;
        if (before == null) {
            return;
        }
        Map<String, Integer> all = new TreeMap<>(before);
        carried.forEach((k, v) -> all.merge(k, 0, Integer::sum));
        all.keySet().forEach(item -> {
            int d = carried.getOrDefault(item, 0) - before.getOrDefault(item, 0);
            if (d > 0 && !FREE.equals(gainedBy) && !TRANSFERS.contains(gainedBy)) {
                made.merge(soldier + " " + gainedBy + " " + item, d, Integer::sum);
            } else if (d < 0 && !FREE.equals(by) && !TRANSFERS.contains(by)) {
                spent.merge(soldier + " " + by + " " + item, -d, Integer::sum);
            }
        });
    }

    /** How many of {@code item} {@code soldier}'s {@code routine} has made since the start. */
    synchronized int made(String soldier, String routine, String item) {
        return made.getOrDefault(soldier + " " + routine + " " + item, 0);
    }

    /** How many of {@code item} {@code soldier}'s {@code routine} has spent since the start. */
    synchronized int spent(String soldier, String routine, String item) {
        return spent.getOrDefault(soldier + " " + routine + " " + item, 0);
    }

    /** A hostile near: its routines paused, its hands the fight's - other work than its duty (command.MissAnswer). */
    static final String CONTACT = "CONTACT";
    /** Each soldier in contact at its last call, and since when. */
    private final Map<String, Long> contactSince = new HashMap<>();

    /** {@code soldier} in contact, or not, at {@code now}: the time it was counted as its hands' {@link #CONTACT}'s. This ledger back. */
    synchronized ErrandLedger contact(String soldier, boolean in, long now) {
        Long since = in ? contactSince.putIfAbsent(soldier, now) : contactSince.remove(soldier);
        if (since != null) {
            held.merge(soldier + " " + CONTACT, now - since, Long::sum);
            if (in) {
                contactSince.put(soldier, now);
            }
        }
        return this;
    }

    /** How long, in ms, {@code soldier}'s hands have been each routine's - {@link #FREE}, {@link #CONTACT} - since the start, by routine. */
    synchronized Map<String, Long> held(String soldier) {
        Map<String, Long> of = new HashMap<>();
        held.forEach((k, ms) -> {
            if (k.startsWith(soldier + " ")) {
                of.put(k.substring(soldier.length() + 1), ms);
            }
        });
        return of;
    }

    /** How long, in ms, {@code soldier}'s hands have been {@code routine}'s - {@link #FREE}: none's - since the start. */
    synchronized long held(String soldier, String routine) {
        return held.getOrDefault(soldier + " " + routine, 0L);
    }

    /**
     * The day's errands for dawn's review, as lines: each routine's spells and yield a spell, and the trips that didn't pay
     * most often, by soldier, with the last place each walked to for little - what moving it nearer would save. Starts again.
     */
    synchronized List<String> review() {
        List<String> lines = new ArrayList<>();
        lines.add("errands, by routine - spells, blocks and items a spell, trips that didn't pay:");
        day.forEach((r, t) -> lines.add(String.format(Locale.ROOT, "  %s: %d, %.0f blocks, %.1f items, %d unpaid", r, t.spells,
                t.walked / t.spells, (double) t.moved / t.spells, t.unpaid)));
        dayUnpaid.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(5).forEach(e -> lines.add("  unpaid: " + e.getKey() + " " + e.getValue() + " times, last out to " + dayWhere.get(e.getKey())));
        day.clear();
        dayUnpaid.clear();
        dayWhere.clear();
        return lines;
    }

    /**
     * A count that falls by each {@code item} used up - what the supply's burn, which counts a count's falls, is fed
     * (Supply.Burn): its rate the rate things are used, not the force's stock falling.
     */
    synchronized int unconsumed(String item) {
        return (1 << 30) - consumed(item);
    }

    /** How many of {@code item} have been used up since the start - the supply's burn is its rate (Supply.Burn). */
    synchronized int consumed(String item) {
        return consumed.getOrDefault(item, 0);
    }

    /**
     * The items moved between {@code before} and {@code after}: the more of what came in and what went out - a load put
     * away is its count, a draw its count, and a bake of a loaf from three wheat three, not four.
     */
    static int moved(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> all = new TreeMap<>(before);
        after.forEach((k, v) -> all.merge(k, 0, Integer::sum));
        int in = 0, out = 0;
        for (String k : all.keySet()) {
            int d = after.getOrDefault(k, 0) - before.getOrDefault(k, 0);
            in += Math.max(0, d);
            out += Math.max(0, -d);
        }
        return Math.max(in, out);
    }

    /** The pack's change between {@code before} and {@code after}: each item there's more or fewer of, by how many, fewer negative. */
    private static Map<String, Integer> changes(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> all = new TreeMap<>(before);
        after.forEach((k, v) -> all.merge(k, 0, Integer::sum));
        Map<String, Integer> changes = new TreeMap<>();
        all.keySet().forEach(k -> {
            int d = after.getOrDefault(k, 0) - before.getOrDefault(k, 0);
            if (d != 0) {
                changes.put(k, d);
            }
        });
        return changes;
    }

    private static double distance(Position a, Position b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z());
    }

    private static String at(Position p) {
        return String.format(Locale.ROOT, "(%.0f, %.0f, %.0f)", p.x(), p.y(), p.z());
    }

    /** What {@code inventory} carries, by class of item, as the ledger counts it. */
    static Map<String, Integer> carried(io.github.jayessdeesea.minecraft.bot.world.Inventory inventory) {
        Map<String, Integer> carried = new TreeMap<>();
        for (io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass c : io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass.values()) {
            int n = inventory.count(c);
            if (n > 0) {
                carried.put(c.name().toLowerCase(Locale.ROOT), n);
            }
        }
        return carried;
    }
}
