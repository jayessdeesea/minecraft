package io.github.jayessdeesea.minecraft.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The soldier-seconds stood doing nothing, and whose they are (operator, 2026-11-21: a soldier stood there under orders
 * is bad for the soldier; one stood there with none is bad for the platoon leader). A spell stood still past
 * {@link #GRACE_MILLIS} - a block's pause isn't one - is someone's ({@link #whose}): under orders, hands free and out of
 * contact, the soldier's; holding where sent with no work while its squad has a task by day, the chain of command's, by
 * squad; at work, a routine holding it in place; in contact. Resting - hiding, sleeping, down the mine by night - is
 * none. Each second under orders or without work is counted for dawn's review; each reading's whose is the soldier's to
 * make spans of ({@link SoldierState#still}). Pure: the clock is handed in, values come back.
 */
final class StoodStill {

    /** A spell stood still shorter than this is a pause, not idleness. */
    static final long GRACE_MILLIS = 10_000;
    /** Soldiers or squads named in a line, the most seconds first. */
    static final int NAMED = 4;

    /** Whose a spell stood still is, in the words of its spans. */
    enum Whose {
        UNDER_ORDERS("under orders"), WITHOUT_WORK("without work"), AT_WORK("at work"), IN_CONTACT("in contact");

        final String label;

        Whose(String label) {
            this.label = label;
        }
    }

    /** A spell stood still past the pause: whose it is, when it truly began, and the unit it stood for. */
    record Still(Whose whose, long since, String unit) {
    }

    /**
     * Whose the stillness of a soldier of {@code unit} is at {@code now}: still {@code stillMs} - 0 for none - with its hands
     * {@code handsHeld} by a routine or {@code inContact}, or held {@code withoutWorkMs} where sent with no work; none under
     * the pause. Under orders first, then without work - so dawn's tally counts as it always has - then in contact, then
     * at work.
     */
    static Optional<Still> whose(boolean handsHeld, boolean inContact, long stillMs, long withoutWorkMs, String unit, long now) {
        if (stillMs >= GRACE_MILLIS && !handsHeld && !inContact) {
            return Optional.of(new Still(Whose.UNDER_ORDERS, now - stillMs, unit));
        }
        if (withoutWorkMs >= GRACE_MILLIS) {
            return Optional.of(new Still(Whose.WITHOUT_WORK, now - withoutWorkMs, unit));
        }
        if (stillMs >= GRACE_MILLIS) {
            return Optional.of(new Still(inContact ? Whose.IN_CONTACT : Whose.AT_WORK, now - stillMs, unit));
        }
        return Optional.empty();
    }

    private final Map<String, Integer> dawnSoldiers = new TreeMap<>();
    private final Map<String, Integer> dawnSquads = new TreeMap<>();
    /**
     * When each soldier's last second was counted: one a clock second, however often it's asked - live (field664), the
     * tick loop's catch-up after a stall asked many times a second, and soldiers were charged 1086 s in ten minutes.
     */
    private final Map<String, Long> countedAt = new java.util.HashMap<>();

    /**
     * One reading of {@code soldier} of {@code unit} at {@code now}, as {@link #whose} takes it: whose its stillness is, and
     * - once a clock second - a second under orders counted the soldier's, or one without work its unit's.
     */
    synchronized Optional<Still> second(String soldier, String unit, boolean handsHeld, boolean inContact, long stillMs, long withoutWorkMs, long now) {
        Optional<Still> still = whose(handsHeld, inContact, stillMs, withoutWorkMs, unit, now);
        Long last = countedAt.get(soldier);
        if (last != null && now - last < 1000) {
            return still; // asked again within the second: nothing counted
        }
        countedAt.put(soldier, now);
        Optional<Whose> counted = still.map(Still::whose);
        if (counted.equals(Optional.of(Whose.UNDER_ORDERS))) {
            dawnSoldiers.merge(soldier, 1, Integer::sum);
        } else if (counted.equals(Optional.of(Whose.WITHOUT_WORK))) {
            dawnSquads.merge(unit, 1, Integer::sum);
        }
        return still;
    }

    /** The day's tally for dawn's review, as lines; it starts again. */
    synchronized List<String> review() {
        List<String> lines = new ArrayList<>();
        lines.add("stood doing nothing, by soldier-seconds: " + line("the day", dawnSoldiers, dawnSquads));
        dawnSoldiers.clear();
        dawnSquads.clear();
        return lines;
    }

    private static String line(String over, Map<String, Integer> soldiers, Map<String, Integer> squads) {
        return String.format(Locale.ROOT, "over %s, %d under orders - the soldiers'%s; %d without work - the chain of command's%s", over,
                total(soldiers), named(soldiers), total(squads), named(squads));
    }

    private static int total(Map<String, Integer> seconds) {
        return seconds.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static String named(Map<String, Integer> seconds) {
        return seconds.isEmpty() ? "" : " (" + seconds.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(NAMED).map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", ")) + ")";
    }
}
