package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A soldier's container updates to the routines that work windows, and a window none of them opened closed. */
class ContainerDispatchTest {

    private final List<Integer> closed = new ArrayList<>();

    /**
     * A window the server opened that no routine claims - its owner gone, its open answered after the routine let it go -
     * is closed: left open, it would hold the inventory's clicks off for good.
     */
    @Test
    void aWindowNobodyClaimsIsClosed() {
        ContainerDispatch dispatch = new ContainerDispatch(List.of(update -> false, update -> false), closed::add);

        dispatch.accept(new ContainerUpdate.Opened(5, 2));

        assertEquals(List.of(5), closed);
    }

    /** One some routine claims is left to it: nothing is sent. Every routine hears it, the first to claim it or not. */
    @Test
    void aWindowClaimedIsLeftToItsOwner() {
        List<String> heard = new ArrayList<>();
        Predicate<ContainerUpdate> claims = update -> heard.add("claims");
        Predicate<ContainerUpdate> passes = update -> !heard.add("passes");
        ContainerDispatch dispatch = new ContainerDispatch(List.of(claims, passes), closed::add);

        dispatch.accept(new ContainerUpdate.Opened(5, 2));

        assertEquals(List.of(), closed);
        assertEquals(List.of("claims", "passes"), heard);
    }

    /** Only an open is closed when unclaimed: contents or a close nobody claims are another window's business. */
    @Test
    void anUnclaimedContentsIsntClosed() {
        ContainerDispatch dispatch = new ContainerDispatch(List.of(update -> false), closed::add);

        dispatch.accept(new ContainerUpdate.Contents(5, 1, List.of(Optional.empty()), true));
        dispatch.accept(new ContainerUpdate.Closed(5));

        assertEquals(List.of(), closed);
    }
}
