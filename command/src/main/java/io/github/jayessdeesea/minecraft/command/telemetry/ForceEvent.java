package io.github.jayessdeesea.minecraft.command.telemetry;

/** One of the force's events: each kind its own shape, every one stamped. */
public sealed interface ForceEvent permits Activity, OrderEvent, Decision, Incident, Status, Act, Prediction {

    Stamp stamp();
}
