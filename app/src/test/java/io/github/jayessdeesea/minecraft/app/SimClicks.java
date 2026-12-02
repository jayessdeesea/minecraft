package io.github.jayessdeesea.minecraft.app;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * One simulated soldier's side of its inventory's clicks, as the live session keeps it: the clicks in the inventory's own
 * window sent, each answered by one Contents; and the window it has heard opened, which gates them - a click there with a
 * slot the inventory hasn't, or with a window open, is refused before it is counted, as the server would drop it.
 */
final class SimClicks {

    private final AtomicInteger sent = new AtomicInteger();
    /** The window this soldier has heard opened and not closed since, or -1. */
    private volatile int known = -1;

    int sent() {
        return sent.get();
    }

    boolean clickable() {
        return known < 0;
    }

    /** It heard window {@code id} opened. */
    void opened(int id) {
        known = id;
    }

    /** A window closed: the server closes whatever is open, whichever id is sent. */
    void closed() {
        known = -1;
    }

    /** A click at {@code slot} of {@code window} sent: in the inventory's own, refused as the live session refuses it, else counted. */
    void clicked(int window, int slot) {
        if (window != 0) {
            return;
        }
        if (slot != -999 && (slot < -1 || slot > 45)) {
            throw new IllegalArgumentException("slot " + slot + " isn't one of the inventory's");
        }
        if (!clickable()) {
            throw new IllegalStateException("window " + known + " is open: a click in the inventory's would go unanswered");
        }
        sent.incrementAndGet();
    }
}
