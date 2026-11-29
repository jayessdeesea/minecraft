package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.HostileMobRegistry;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * A soldier's contacts as incidents (operator, 2026-11-20: enough kept to build an eval of any contact): one when a
 * contact begins or the soldier's response to it changes - each hostile's kind, where it is, how far, how far up or
 * down, in water or not; the soldier's health and kit; and the rule that chose the response ({@link #rule}) - one when
 * it ends, with how long it went on and the health it began at, and one when it's hurt with nothing in contact. Noted
 * on the soldier's own tick thread and taken by it ({@link #take}), for the shell to stamp.
 */
final class ContactLog {

    /**
     * Ticks with no hostile before a contact is over: one at the edge of contact goes in and out of it each second.
     * Live (field554), a skeleton 8 blocks off said Eli's contact begun and over twelve times in ten seconds.
     */
    static final int END_TICKS = 40;
    /** Milliseconds a tick. */
    private static final long TICK_MILLIS = 50;
    /** Hostiles a contact names, nearest first. */
    private static final int NAMED = 4;
    /** The rule a withdrawal's words name: Engagement's, not one of Contact's responses. */
    static final String WITHDRAWS = "WITHDRAWS";

    private String response;
    private long lastSeen;
    private int with = -1;
    private long ticks, startedAt;
    private double healthAtStart;
    /** Ticks till a hurt with nothing in contact is noted again. */
    private int hurtSaidIn;
    /** Noted since last taken - the tick thread's. */
    private final List<Incident.Note> notes = new ArrayList<>();

    /** What the decision was told this tick (Contact.Situation.facts), for the note: the tick thread's. */
    String facts = "";

    /** The rule that chose the response said as {@code said}: its {@link Contact.Response}'s name, a withdrawal's, else empty. */
    static String rule(String said) {
        for (Contact.Response r : Contact.Response.values()) {
            if (r.said().equals(said)) {
                return r.name();
            }
        }
        return said.startsWith("withdraws:") ? WITHDRAWS : "";
    }

    /**
     * This tick's contact: {@code threats}, nearest first, and the {@code response} the soldier chose to them - or none,
     * with no threats, which ends a contact under way.
     */
    void tick(WorldView world, Position at, double health, Kit kit, List<TrackedEntity> threats, String response) {
        ticks++;
        if (threats.isEmpty() || response == null) {
            if (this.response != null && ticks - lastSeen >= END_TICKS) {
                notes.add(new Incident.Note(Incident.Kind.CONTACT, "over", rule(this.response), Optional.of(at), OptionalDouble.of(health), List.of(),
                        (lastSeen - startedAt) * TICK_MILLIS, Map.of("health_before", healthAtStart)));
                this.response = null;
                with = -1;
            }
            return;
        }
        lastSeen = ticks;
        boolean begun = this.response == null;
        if (begun) {
            startedAt = ticks;
            healthAtStart = health;
        }
        int nearest = threats.getFirst().entityId();
        if (response.equals(this.response) && nearest == with) {
            return;
        }
        this.response = response;
        with = nearest;
        List<TrackedEntity> named = threats.subList(0, Math.min(NAMED, threats.size()));
        notes.add(new Incident.Note(Incident.Kind.CONTACT, begun ? "begun" : "changed", rule(response), Optional.of(at), OptionalDouble.of(health),
                kinds(named), 0, Map.of("response", response, "facts", facts, "weapon", kit == null ? "" : kit.weapon().orElse(""),
                "kit", kit == null ? Map.of() : kit.counts(), "hostiles", named.stream().map(t -> hostile(world, at, t)).toList())));
    }

    /**
     * This tick's hurt: {@code unseen} whether it was hurt with nothing in contact - noted, what's round it out to
     * {@link ContactThresholds#FLED_PAST}, {@code near}, seen or not, once in {@link #END_TICKS}. Live (field605), Olga was
     * shot dead by a skeleton no contact named, fighting zombies out of reach, and its place couldn't be replayed.
     */
    void hurt(boolean unseen, WorldView world, Position at, double health, List<TrackedEntity> near) {
        if (hurtSaidIn > 0) {
            hurtSaidIn--;
        }
        if (!unseen || hurtSaidIn > 0) {
            return;
        }
        hurtSaidIn = END_TICKS;
        Position target = new Position(at.x(), at.y() + BodyMeasures.TARGET_HEIGHT, at.z());
        notes.add(new Incident.Note(Incident.Kind.CONTACT, "hurt unseen", "", Optional.of(at), OptionalDouble.of(health), kinds(near), 0,
                Map.of("hostiles", near.stream().map(t -> Map.<String, Object>of("kind", HostileMobRegistry.nameOf(t.typeId()), "x", t.position().x(),
                        "y", t.position().y(), "z", t.position().z(), "off", at.distanceTo(t.position()), "in_sight", Body.lineOfSight(world,
                                new Position(t.position().x(), t.position().y() + BodyMeasures.EYE_HEIGHT, t.position().z()), target))).toList())));
    }

    /** A note another part of the contact made - backing off the lip ({@link OffTheLip}) - taken with the rest: the tick thread's. */
    void note(Incident.Note note) {
        notes.add(note);
    }

    /** What's been noted since last taken, and none after: the tick thread's. */
    List<Incident.Note> take() {
        if (notes.isEmpty()) {
            return List.of();
        }
        List<Incident.Note> taken = List.copyOf(notes);
        notes.clear();
        return taken;
    }

    /** The response to the contact under way, or null out of contact. */
    String response() {
        return response;
    }

    private static List<String> kinds(List<TrackedEntity> hostiles) {
        return hostiles.stream().map(t -> HostileMobRegistry.nameOf(t.typeId())).toList();
    }

    private static Map<String, Object> hostile(WorldView world, Position at, TrackedEntity t) {
        Position p = t.position();
        return Map.of("kind", HostileMobRegistry.nameOf(t.typeId()), "x", p.x(), "y", p.y(), "z", p.z(),
                "off", Math.hypot(p.x() - at.x(), p.z() - at.z()), "up", p.y() - at.y(),
                "wet", world.isWater((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z())));
    }
}
