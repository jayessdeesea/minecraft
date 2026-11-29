package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.HostileMobRegistry;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A soldier's contacts as incidents: begun, changed, over, and a hurt with nothing in contact - each with the rule that chose. */
class ContactLogTest {

    /** Open ground: solid at and below 63, no water. */
    private static final WorldView OPEN = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            return y <= 63;
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }
    };
    private static final Position AT = new Position(0.5, 64, 0.5);
    private static final Kit KIT = new Kit(Optional.of("stone_sword"), 0, 2);
    private static final TrackedEntity ZOMBIE = new TrackedEntity(7, HostileMobRegistry.typeIdOf("zombie"), new Position(3.5, 64, 0.5));
    private static final TrackedEntity SKELETON = new TrackedEntity(8, HostileMobRegistry.typeIdOf("skeleton"), new Position(0.5, 64, 6.5));
    private static final String FIGHTS = Contact.Response.FIGHTS.said();

    /** The rule that chose a response, by the words it's said in: each response's name, a withdrawal's, else none. */
    @Test
    void theRuleIsTheResponseSaidByName() {
        for (Contact.Response r : Contact.Response.values()) {
            assertEquals(r.name(), ContactLog.rule(r.said()), r.said());
        }
        assertEquals(Contact.Response.values().length, Arrays.stream(Contact.Response.values()).map(Contact.Response::said).distinct().count(),
                "each response its own words");
        assertEquals("WITHDRAWS", ContactLog.rule("withdraws: the exchange lost, to heal past 14"));
        assertEquals("", ContactLog.rule("stands about"));
    }

    @Test
    void aContactBegunIsANoteWithItsRuleHostilesAndKit() {
        ContactLog log = new ContactLog();
        log.facts = "melee at 3.0";
        log.tick(OPEN, AT, 18, KIT, List.of(ZOMBIE, SKELETON), FIGHTS);
        List<Incident.Note> notes = log.take();
        assertEquals(1, notes.size(), notes.toString());
        Incident.Note begun = notes.getFirst();
        assertEquals(Incident.Kind.CONTACT, begun.kind());
        assertEquals("begun", begun.what());
        assertEquals("FIGHTS", begun.cause());
        assertEquals(Optional.of(AT), begun.at());
        assertEquals(OptionalDouble.of(18), begun.health());
        assertEquals(List.of("zombie", "skeleton"), begun.hostiles(), "nearest first");
        assertEquals(FIGHTS, begun.detail().get("response"));
        assertEquals("melee at 3.0", begun.detail().get("facts"));
        assertEquals("stone_sword", begun.detail().get("weapon"));
        assertEquals(KIT.counts(), begun.detail().get("kit"));
        @SuppressWarnings("unchecked")
        Map<String, Object> first = ((List<Map<String, Object>>) begun.detail().get("hostiles")).getFirst();
        assertEquals("zombie", first.get("kind"));
        assertEquals(3.0, (double) first.get("off"), 1e-9);
        assertEquals(0.0, (double) first.get("up"), 1e-9);
        assertEquals(false, first.get("wet"));
        assertEquals(List.of(), log.take(), "taken once");
    }

    @Test
    void theSameResponseToTheSameNearestIsNoNoteAChangeOfEitherIs() {
        ContactLog log = new ContactLog();
        log.tick(OPEN, AT, 18, KIT, List.of(ZOMBIE), FIGHTS);
        log.take();
        log.tick(OPEN, AT, 17, KIT, List.of(ZOMBIE, SKELETON), FIGHTS);
        assertEquals(List.of(), log.take(), "the same response, the same nearest");
        log.tick(OPEN, AT, 16, KIT, List.of(ZOMBIE), Contact.Response.GETS_CLEAR.said());
        assertEquals(List.of("changed GETS_CLEAR"), log.take().stream().map(n -> n.what() + " " + n.cause()).toList());
        log.tick(OPEN, AT, 16, KIT, List.of(SKELETON, ZOMBIE), Contact.Response.GETS_CLEAR.said());
        assertEquals(List.of("changed GETS_CLEAR"), log.take().stream().map(n -> n.what() + " " + n.cause()).toList(), "another nearest");
    }

    /** Over after 40 ticks with nothing: how long it held, from its first sight to its last, and the health it began at. */
    @Test
    void aContactIsOverFortyTicksAfterTheLastHostile() {
        ContactLog log = new ContactLog();
        log.tick(OPEN, AT, 20, KIT, List.of(ZOMBIE), FIGHTS);
        for (int i = 0; i < 9; i++) {
            log.tick(OPEN, AT, 15, KIT, List.of(ZOMBIE), FIGHTS);
        }
        log.take();
        for (int i = 1; i < ContactLog.END_TICKS; i++) {
            log.tick(OPEN, AT, 15, KIT, List.of(), null);
        }
        assertEquals(List.of(), log.take(), "39 ticks with nothing: not over yet");
        log.tick(OPEN, AT, 14, KIT, List.of(), null);
        List<Incident.Note> over = log.take();
        assertEquals(1, over.size(), over.toString());
        assertEquals("over", over.getFirst().what());
        assertEquals("FIGHTS", over.getFirst().cause());
        assertEquals(9 * 50, over.getFirst().heldMillis(), "first sight to last, 9 ticks");
        assertEquals(OptionalDouble.of(14), over.getFirst().health());
        assertEquals(20.0, over.getFirst().detail().get("health_before"));
        assertEquals(null, log.response(), "out of contact");
    }

    /** Hurt with nothing in contact: what's round it, seen or not; said again only 40 ticks on. */
    @Test
    void hurtWithNothingInContactSaysWhatsRoundItOnceIn40Ticks() {
        ContactLog log = new ContactLog();
        log.hurt(true, OPEN, AT, 12, List.of(SKELETON));
        List<Incident.Note> notes = log.take();
        assertEquals(1, notes.size());
        Incident.Note hurt = notes.getFirst();
        assertEquals(Incident.Kind.CONTACT, hurt.kind());
        assertEquals("hurt unseen", hurt.what());
        assertEquals("", hurt.cause());
        assertEquals(List.of("skeleton"), hurt.hostiles());
        assertEquals(OptionalDouble.of(12), hurt.health());
        @SuppressWarnings("unchecked")
        Map<String, Object> near = ((List<Map<String, Object>>) hurt.detail().get("hostiles")).getFirst();
        assertEquals(true, near.get("in_sight"), "nothing between them on open ground");
        assertEquals(6.0, (double) near.get("off"), 1e-9);
        for (int i = 1; i < ContactLog.END_TICKS; i++) {
            log.hurt(true, OPEN, AT, 12, List.of(SKELETON));
        }
        assertEquals(List.of(), log.take(), "again within 40 ticks");
        log.hurt(false, OPEN, AT, 12, List.of(SKELETON));
        log.hurt(true, OPEN, AT, 11, List.of());
        assertTrue(log.take().getFirst().hostiles().isEmpty(), "40 ticks on, said again: nothing near");
    }
}
