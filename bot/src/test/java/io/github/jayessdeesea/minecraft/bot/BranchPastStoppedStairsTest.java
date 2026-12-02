package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.nav.Goal;
import io.github.jayessdeesea.minecraft.bot.nav.Pathfinder;
import io.github.jayessdeesea.minecraft.bot.supply.Miner;
import io.github.jayessdeesea.minecraft.bot.supply.StairsWalk;
import io.github.jayessdeesea.minecraft.bot.supply.StoppedStairs;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Risk;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A mine whose stairs stop short of its level costs no one of its crew more than twice another, as the profile counts a
 * soldier's tick: its walk's looks at the world and its miner's own, counted apart.
 */
class BranchPastStoppedStairsTest {

    /** Ticks the shell's squad cycle sends each soldier its order again: a new order each time, as the runner's is. */
    private static final int CYCLE = 20;
    private static final int TICKS = 5 * 1200;

    /**
     * The stairs cutter on step 21 over the cave, its partner on step 20, branch 2's stand open far below; the cutter's
     * stop passed to its crew as the shell does once it has said it. Five minutes: either soldier's looks within twice
     * the other's, and no wide search by the partner once the stop is said.
     */
    @Test
    void noMinerOfAStoppedMineSearchesMoreThanTwiceAnother() {
        StoppedStairs mine = new StoppedStairs();
        List<String> crew = List.of("Miner0", "Miner1");
        Map<String, Miner.Progress> progress = new HashMap<>();
        Set<Integer> crewBlocked = new HashSet<>();
        AtomicLong[] walk = {new AtomicLong(), new AtomicLong()};
        AtomicLong[] reads = {new AtomicLong(), new AtomicLong()};
        DeterministicSoldier[] soldiers = new DeterministicSoldier[2];
        Miner[] miners = new Miner[2];
        for (int place = 0; place < 2; place++) {
            soldiers[place] = new DeterministicSoldier(crew.get(place), StoppedStairs.centre(mine.stairs.step(StoppedStairs.CUT - 1 - place)));
            miners[place] = new Miner(crew.get(place), StoppedStairs.idle(), new Inventory(), new Timings.Kept(Hands.Routine.MINER));
        }
        WorldView[] walkView = {mine.world(walk[0]), mine.world(walk[1])};
        WorldView[] minerView = {mine.world(reads[0]), mine.world(reads[1])};
        int stoppedAt = -1;
        long mostAfterTheStop = 0;
        for (int tick = 0; tick < TICKS; tick++) {
            Optional<Miner.Progress.Stopped> stop = StairsWalk.stopOf(crew, progress);
            if (stop.isPresent() && stoppedAt < 0) {
                stoppedAt = tick;
            }
            for (int place = 0; place < 2; place++) {
                DeterministicSoldier soldier = soldiers[place];
                SoldierStatus status = soldier.status();
                Miner miner = miners[place];
                if (status.report() instanceof Report.Cantco(String why) && why.startsWith("no route") && status.order() instanceof Order.MoveTo) {
                    miner.unreachable(status.position(), why);
                }
                progress.put(crew.get(place), miner.tick(status.position(), minerView[place], mine.stairs, true,
                        Optional.of(mine.stairs.share(place, 2)), place, crewBlocked, stop));
                if (tick % CYCLE == 0) {
                    miner.standAt().ifPresent(st -> soldier.receiveOrder(new Order.MoveTo(st.x(), st.y(), st.z(), 0.3, 0.5, Risk.LOW)));
                }
                long before = walk[place].get();
                soldier.tick(walkView[place]);
                if (place == 1 && stoppedAt >= 0) {
                    mostAfterTheStop = Math.max(mostAfterTheStop, walk[place].get() - before);
                }
            }
        }
        AtomicLong wide = new AtomicLong();
        BlockPos below = mine.stairs.landingStand();
        Pathfinder.find(mine.world(wide), mine.stairs.step(StoppedStairs.CUT - 2), new Goal(below.x() + 0.5, below.y(), below.z() + 0.5, 0.3, 0.5),
                Mover.LONG_PLAN_BUDGET);
        long[] cost = {walk[0].get() + reads[0].get(), walk[1].get() + reads[1].get()};
        String said = "the cutter's walk " + walk[0] + " and reads " + reads[0] + ", its partner's walk " + walk[1] + " and reads " + reads[1]
                + "; stopped at tick " + stoppedAt + ", the partner's dearest walk tick after it " + mostAfterTheStop + ", one wide search " + wide;
        System.out.println("[Looks] " + said);
        assertTrue(stoppedAt >= 0, "the cutter stopped: " + said);
        assertTrue(Math.max(cost[0], cost[1]) <= 2 * Math.min(cost[0], cost[1]), "one soldier's ticks past twice the other's: " + said);
        assertTrue(mostAfterTheStop < wide.get() / 2, "a wide search by the partner after the stop: " + said);
    }
}
