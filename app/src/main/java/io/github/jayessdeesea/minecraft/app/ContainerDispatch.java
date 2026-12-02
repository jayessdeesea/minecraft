package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.supply.Armourer;
import io.github.jayessdeesea.minecraft.bot.supply.Depositor;
import io.github.jayessdeesea.minecraft.bot.supply.Fitter;
import io.github.jayessdeesea.minecraft.bot.supply.SupplyRun;
import io.github.jayessdeesea.minecraft.bot.supply.Torchmaker;
import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One soldier's container updates, handed to each of its routines that works a window: its supply run, torchmaker,
 * armourer, depositor and store fitter, whichever it has made by then, each saying whether the update was its window's. A
 * window the server opened that none claims - its routine gone by the time it opened - is closed: left open, it would
 * hold the inventory's clicks off for good. The connection's I/O thread's.
 */
final class ContainerDispatch implements Consumer<ContainerUpdate> {

    private static final Logger LOG = LogManager.getLogger(ContainerDispatch.class);

    private final List<Predicate<ContainerUpdate>> owners;
    private final IntConsumer close;

    ContainerDispatch(Supplier<SupplyRun> supplyRun, Supplier<Torchmaker> torchmaker, Supplier<Armourer> armourer,
                      Supplier<Depositor> depositor, Supplier<Fitter> chestFitter, IntConsumer close) {
        this(List.of(u -> Optional.ofNullable(supplyRun.get()).map(r -> r.onContainer(u)).orElse(false),
                u -> Optional.ofNullable(torchmaker.get()).map(t -> t.onContainer(u)).orElse(false),
                u -> Optional.ofNullable(armourer.get()).map(a -> a.onContainer(u)).orElse(false),
                u -> Optional.ofNullable(depositor.get()).map(d -> d.onContainer(u)).orElse(false),
                u -> Optional.ofNullable(chestFitter.get()).map(f -> f.onContainer(u)).orElse(false)), close);
    }

    /** To {@code owners}, each told and saying whether it was its window's; an open nobody claims shut with {@code close}. */
    ContainerDispatch(List<Predicate<ContainerUpdate>> owners, IntConsumer close) {
        this.owners = List.copyOf(owners);
        this.close = close;
    }

    @Override
    public void accept(ContainerUpdate container) {
        boolean claimed = false;
        for (Predicate<ContainerUpdate> owner : owners) {
            claimed |= owner.test(container); // every one hears it
        }
        if (!claimed && container instanceof ContainerUpdate.Opened(int id, int menuType)) {
            LOG.warn("window {} (menu type {}) opened with no routine to claim it: closed", id, menuType);
            close.accept(id);
        }
    }
}
