package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.supply.Fixtures;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A soldier's hands for a template's fixtures are its connection's: a rejoin's new session, inventory and timings. */
class TemplateFixturesTest {

    private static PlaySession connection() {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            throw new AssertionError("unexpected " + method.getName());
        });
    }

    /**
     * After a rejoin the hands are made again, on the new connection: the first connection's, kept, would put its blocks
     * through a session that's gone and record their timings into a Kept nothing takes again.
     */
    @Test
    void aRejoinsConnectionGetsHandsOfItsOwn() {
        TemplateFixtures fixtures = new TemplateFixtures();
        PlaySession first = connection();
        Timings.Kept firstTimings = new Timings.Kept(Hands.Routine.FIXTURES);
        Fixtures before = fixtures.of("Alice", first, new Inventory(), firstTimings);

        assertSame(before, fixtures.of("Alice", first, new Inventory(), firstTimings), "the same connection's tick: the same hands");
        assertNotSame(before, fixtures.of("Alice", connection(), new Inventory(), new Timings.Kept(Hands.Routine.FIXTURES)),
                "a rejoin's: hands of its own");
    }
}
