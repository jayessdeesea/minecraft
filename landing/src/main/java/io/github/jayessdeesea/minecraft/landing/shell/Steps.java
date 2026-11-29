package io.github.jayessdeesea.minecraft.landing.shell;

/**
 * Where a test reaches into the integrator's step (crash injection): told as each numbered step is
 * done, and asked what the push reported. The integrator's own is the default: nothing happens, the report stands.
 */
public interface Steps {

    /**
     * Step {@code step} is done: 1 fetch, 2 the decision, 3 the stale check, 4 a candidate made, 11 the Batch journaled,
     * 5 the Attempts, 12 a Probe, 6 its verify, 15 its log copied and not yet in its place, 13 its Probed and its log
     * kept, 7 the Verifieds, 8 the push, 9 the fetch after it, 10 the refs deleted - in that order, 3 and 4 for each
     * member; or, for a culprit, 14 its {@code refs/landing/failed/<id>} set, before its Failed.
     */
    default void reached(int step) {
    }

    /** What the push reported, as the integrator is to hear it. */
    default boolean pushReported(boolean ok) {
        return ok;
    }
}
