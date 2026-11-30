package io.github.jayessdeesea.minecraft.command.telemetry;

/**
 * What an act was planned to take against what it took, beside the squad simulation's rate for its kind - a route
 * walked, a harvest, a sowing (backlog/simulator-fidelity.md). Made as a {@link Note} by the ledger that measured it,
 * with nothing of whose or when; the shell stamps it.
 */
public record Prediction(Stamp stamp, Note note) implements ForceEvent {

    /**
     * An act measured.
     *
     * @param kind     what was done: "route", "harvest" or "sowing"
     * @param planned  its planned measure: a route's steps, a field's crops ripe or cells bare
     * @param took     the ticks it took: a route's to stand at its goal, a field's crop-ticks or cell-ticks
     * @param baseline the simulation's ticks a unit planned for its kind
     */
    public record Note(String kind, double planned, double took, double baseline) {
    }
}
