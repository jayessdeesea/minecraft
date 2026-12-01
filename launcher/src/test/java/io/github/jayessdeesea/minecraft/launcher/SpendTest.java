package io.github.jayessdeesea.minecraft.launcher;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A session's spend against the token cap (backlog/watches.md, L3's design): each row turns read, and the spend. */
class SpendTest {

    private static Turn turn(String id, long output) {
        return new Turn(id, 3, 150_000, 27_000, output);
    }

    /** A turn whose context is {@code context}, all of it cache read. */
    private static Turn context(String id, long context) {
        return new Turn(id, 0, context, 0, 0);
    }

    @Test
    void aTurnsContextIsItsInputCacheReadCacheWriteAndOutput() {
        assertEquals(177_383, turn("a", 380).context());
    }

    /** A turn streams as entries of one id, its output growing: the last entry is the session's. */
    @Test
    void entriesOfOneIdAreOneTurnTheLastOfTheLastId() {
        List<Turn> session = List.of(turn("a", 10), turn("a", 20), turn("b", 30), turn("b", 300), turn("b", 380));
        assertEquals(new Spend(177_383, List.of()), Spend.of(session, Map.of()));
    }

    /** An id seen again after another is still the last entry: the spend is the last entry's context, whatever its id. */
    @Test
    void anIdSeenAgainAfterAnotherIsTheLast() {
        List<Turn> session = List.of(context("a", 100_000), context("b", 120_000), context("a", 140_000));
        assertEquals(140_000, Spend.of(session, Map.of()).total());
    }

    @Test
    void noTurnsSpendNothing() {
        assertEquals(new Spend(0, List.of()), Spend.of(List.of(), Map.of()));
        assertEquals(0, Spend.of(List.of(), Map.of()).total());
    }

    @Test
    void oneTurnIsItsContext() {
        assertEquals(177_383, Spend.of(List.of(turn("a", 380)), Map.of()).total());
    }

    @Test
    void anAgentSpawnedWithNoTurnSpentNothing() {
        Spend spend = Spend.of(List.of(turn("a", 380)), Map.of("a1", List.of()));
        assertEquals(new Spend(177_383, List.of(new AgentSpend("a1", 0))), spend);
        assertEquals(177_383, spend.total());
    }

    /** A resumed agent is one transcript: its last turn, which carries what came before, counted once. */
    @Test
    void aResumedAgentIsCountedOnceAtItsLastTurn() {
        List<Turn> resumed = List.of(context("r1", 90_000), context("r2", 132_946), context("r3", 140_000), context("r4", 158_332));
        assertEquals(158_332, Spend.of(List.of(), Map.of("a1", resumed)).total());
    }

    @Test
    void twoAgentsAreSummedWithTheSession() {
        Map<String, List<Turn>> agents = new LinkedHashMap<>();
        agents.put("a1", List.of(context("x", 100_000)));
        agents.put("a2", List.of(context("y", 50_000), context("z", 60_000)));
        Spend spend = Spend.of(List.of(turn("a", 380)), agents);
        assertEquals(List.of(new AgentSpend("a1", 100_000), new AgentSpend("a2", 60_000)), spend.agents());
        assertEquals(160_000, spend.agentsTotal());
        assertEquals(337_383, spend.total());
    }

    /** Go while the total is under the cap; at it or past it, stop. */
    @Test
    void theVerdictIsGoUnderTheCapAndStopAtIt() {
        assertEquals(Spend.Verdict.GO, new Spend(0, List.of()).verdict(Spend.CAP));
        assertEquals(Spend.Verdict.GO, new Spend(1_499_999, List.of()).verdict(Spend.CAP));
        assertEquals(Spend.Verdict.STOP, new Spend(1_500_000, List.of()).verdict(Spend.CAP));
        assertEquals(Spend.Verdict.STOP, new Spend(100_000, List.of(new AgentSpend("a1", 2_000_000))).verdict(Spend.CAP));
    }

    /** A session may overrun by the one agent it started: what's left goes negative. */
    @Test
    void whatIsLeftMayBeNegative() {
        assertEquals(1, new Spend(1_499_999, List.of()).left(Spend.CAP));
        assertEquals(-600_000, new Spend(2_100_000, List.of()).left(Spend.CAP));
    }

    @Test
    void theCapIsOnePointFiveMillion() {
        assertEquals(1_500_000, Spend.CAP);
    }

    @Test
    void itsLineSaysTheVerdictTheTotalAndItsParts() {
        Spend spend = new Spend(177_383, List.of(new AgentSpend("a1", 100_000), new AgentSpend("a2", 60_000)));
        assertEquals("go: spent 337383 of 1500000 - own 177383, agents 160000 (2)", spend.line(Spend.CAP));
        assertEquals("stop: spent 2100000 of 1500000 - own 2100000, agents 0 (0)", new Spend(2_100_000, List.of()).line(Spend.CAP));
    }
}
