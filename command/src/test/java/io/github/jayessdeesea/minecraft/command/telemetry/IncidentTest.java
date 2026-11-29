package io.github.jayessdeesea.minecraft.command.telemetry;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What befalls a unit: a death's message read for its key and its killer, and the damage a health update says it took. */
class IncidentTest {

    /** The server's death message: its key, then its arguments - the one who died, the killer, the weapon - in brackets. */
    @Test
    void aDeathMessageIsItsKeyAndItsKiller() {
        String[][] rows = {
                {"death.attack.arrow[Hal, entity.minecraft.skeleton]", "death.attack.arrow", "entity.minecraft.skeleton"},
                {"death.fell.accident.generic[Hal]", "death.fell.accident.generic", ""},
                {"death.attack.mob[Alice, entity.minecraft.zombie]", "death.attack.mob", "entity.minecraft.zombie"},
                {"death.attack.player.item[Bob, Steve, [Iron Sword]]", "death.attack.player.item", "Steve"},
                {"fell from a high place", "fell from a high place", ""},
                {"", "", ""},
        };
        for (String[] row : rows) {
            assertEquals(row[1], Incident.key(row[0]), "the key of " + row[0]);
            assertEquals(row[2], Incident.killer(row[0]), "the killer in " + row[0]);
        }
    }

    /** Damage is health lost while alive: none before the first reading, none healed, and the blow that kills is the death's. */
    @Test
    void theDamageDealtIsTheHealthLostWhileAlive() {
        assertEquals(OptionalDouble.empty(), Incident.dealt(OptionalDouble.empty(), 20), "the first reading");
        assertEquals(OptionalDouble.empty(), Incident.dealt(OptionalDouble.of(20), 20), "unchanged");
        assertEquals(OptionalDouble.of(3), Incident.dealt(OptionalDouble.of(20), 17));
        assertEquals(OptionalDouble.of(0.5), Incident.dealt(OptionalDouble.of(20), 19.5));
        assertEquals(OptionalDouble.empty(), Incident.dealt(OptionalDouble.of(17), 20), "healed");
        assertEquals(OptionalDouble.empty(), Incident.dealt(OptionalDouble.of(3), 0), "the death's, not damage");
        assertEquals(OptionalDouble.empty(), Incident.dealt(OptionalDouble.of(0), 20), "respawned");
    }

    /** A note keeps its own copies: what it was made from changed after doesn't change it. */
    @Test
    void aNoteKeepsItsOwnCopies() {
        List<String> hostiles = new java.util.ArrayList<>(List.of("zombie"));
        Map<String, Object> detail = new java.util.HashMap<>(Map.of("response", "fights hand to hand"));
        Incident.Note note = new Incident.Note(Incident.Kind.CONTACT, "begun", "FIGHTS", Optional.empty(), OptionalDouble.of(20), hostiles, 0, detail);
        hostiles.add("skeleton");
        detail.put("facts", "x");
        assertEquals(List.of("zombie"), note.hostiles());
        assertEquals(Map.of("response", "fights hand to hand"), note.detail());
        assertThrows(UnsupportedOperationException.class, () -> note.hostiles().add("creeper"));
    }
}
