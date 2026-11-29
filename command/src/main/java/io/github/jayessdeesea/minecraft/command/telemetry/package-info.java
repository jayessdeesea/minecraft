/**
 * The force's events as values: what each echelon did, written down as it happened for analysis after the fact
 * (docs/architecture.md, Telemetry). {@code bot} decides when a span of a soldier's activity closes
 * ({@code bot.ActivityTrack#spans}), notes its contacts ({@code bot.ContactLog}) and what its routines did
 * ({@code bot.Acts}); the shell ({@code app.SoldierState}) builds the
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.Activity} from it, stamps each
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.Incident} that befalls the soldier, each
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.Act} it does and its
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.Status}; {@code app.OrderEvents} builds each
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent} of an order's life and each
 * {@link io.github.jayessdeesea.minecraft.command.telemetry.Decision} that issues orders, and the force's journal stamps each event
 * and gives it to one {@link io.github.jayessdeesea.minecraft.command.telemetry.EventSink}. Nothing in the force reads
 * them back to decide. Plain Java only, like the rest of {@code command}.
 */
package io.github.jayessdeesea.minecraft.command.telemetry;
