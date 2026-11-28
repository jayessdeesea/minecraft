package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.command.Position;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A soldier backing off the lip in one contact ({@link Contact.Response#OFF_THE_LIP}; operator, 2026-11-28): the try
 * it's on, the ground it has gained on it, the server's set-backs, and the route of the second try. A try that gains
 * nothing in a second is not tried again (a retry changes something): first straight away at a sprint, then a walk to
 * cover, then it holds and says so.
 */
final class OffTheLip {

    private static final Logger LOG = LogManager.getLogger(OffTheLip.class);

    /** Straight away, a walk to cover, held: the last try is the third. */
    static final int TRIES = 3;

    private final String name;
    private final Headway headway = new Headway();
    private int tryNo;
    private boolean fresh;
    private int setBacks;
    private final List<BlockPos> route = new ArrayList<>();
    /** What it said this contact, for a test to read: three tries and an alert at most. */
    private final List<String> said = new ArrayList<>();

    OffTheLip(String name) {
        this.name = name;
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

    /** Says this try's means, once. */
    void say(String means) {
        log("[Contact] " + name + " off the lip: try " + tryNo + ", " + means);
        if (tryNo == TRIES) {
            log("[Alert] " + name + " no way off the lip after " + TRIES + " tries, put back by the server " + setBacks + " times in this contact");
        }
    }

    private void log(String line) {
        LOG.info(line);
        said.add(line);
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
    List<String> said() {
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
