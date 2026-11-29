package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * A soldier backing off the lip in one contact ({@link Contact.Response#OFF_THE_LIP}; operator, 2026-11-28): the try
 * it's on, the ground it has gained on it, the server's set-backs, and the route of the second try. A try that gains
 * nothing in a second is not tried again (a retry changes something): first straight away at a sprint, then a walk to
 * cover, then it holds and says so. What it says is incidents - each try a contact's, the hold an alert - noted to
 * the soldier's {@link ContactLog}, not lines.
 */
final class OffTheLip {

    /** Straight away, a walk to cover, held: the last try is the third. */
    static final int TRIES = 3;

    /** The response's rule, the cause of what it says. */
    static final String RULE = Contact.Response.OFF_THE_LIP.name();

    private final Consumer<Incident.Note> noted;
    private final Headway headway = new Headway();
    private int tryNo;
    private boolean fresh;
    private int setBacks;
    private final List<BlockPos> route = new ArrayList<>();
    /** What it said this contact, for a test to read: three tries and an alert at most. */
    private final List<Incident.Note> said = new ArrayList<>();

    OffTheLip(Consumer<Incident.Note> noted) {
        this.noted = noted;
    }

    /** The try this tick is, from where it stands: the next once a try has gone {@code ticks} with no ground gained. */
    int tick(Position at, int ticks) {
        boolean gained = headway.tick(at);
        fresh = tryNo == 0 || !gained && headway.stalled() > ticks && tryNo < TRIES;
        if (fresh) {
            tryNo++;
            headway.markAt(at);
        }
        return tryNo;
    }

    /**
     * A tick out of the archer's sight: it holds, and the ticks with no ground gained don't go up - nor are they cleared,
     * so a soldier put back into sight and stepped out of it again still comes to its next try.
     */
    void hidden() {
        fresh = false;
    }

    /** The try it's on, 0 before the first. */
    int tryNo() {
        return tryNo;
    }

    /** Whether this tick's try began this tick. */
    boolean fresh() {
        return fresh;
    }

    /** Put back by the server: counted from the contact's start, and a tick of a try with no ground gained. */
    void putBack() {
        setBacks++;
        headway.putBack();
    }

    /**
     * Says this try's means, once, from {@code at} at {@code health}: the last with an alert of the server's set-backs in
     * the contact.
     */
    void say(String means, Position at, double health) {
        OptionalDouble known = health < 0 ? OptionalDouble.empty() : OptionalDouble.of(health);
        note(new Incident.Note(Incident.Kind.CONTACT, "off the lip", RULE, Optional.of(at), known, List.of(), 0,
                Map.of("try", tryNo, "means", means)));
        if (tryNo == TRIES) {
            note(new Incident.Note(Incident.Kind.ALERT, "no way off the lip", RULE, Optional.of(at), known, List.of(), 0,
                    Map.of("tries", TRIES, "set_backs", setBacks)));
        }
    }

    private void note(Incident.Note note) {
        noted.accept(note);
        said.add(note);
    }

    /** The second try's walk, its cells left to step through. */
    void walk(List<BlockPos> cells) {
        route.clear();
        route.addAll(cells);
    }

    /**
     * The next cell of the walk, the ones it's at dropped - never the last, the cover, stepped to till it stands at its
     * middle, where cover was found; empty with no walk.
     */
    Optional<BlockPos> next(Position at) {
        while (route.size() > 1 && Math.hypot(route.getFirst().x() + 0.5 - at.x(), route.getFirst().z() + 0.5 - at.z()) < 0.7) {
            route.removeFirst();
        }
        return route.isEmpty() ? Optional.empty() : Optional.of(route.getFirst());
    }

    /** What it said this contact. */
    List<Incident.Note> said() {
        return List.copyOf(said);
    }

    /** A fresh contact: none of it carries over. */
    void reset() {
        headway.reset();
        tryNo = 0;
        fresh = false;
        setBacks = 0;
        route.clear();
        said.clear();
    }
}
