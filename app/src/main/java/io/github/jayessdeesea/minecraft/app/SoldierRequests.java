package io.github.jayessdeesea.minecraft.app;

import static io.github.jayessdeesea.minecraft.app.DayWorkRules.answers;

import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Progress;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Each soldier's requests to its squad leader, raised and settled from the SITREPs into the chain's
 * {@link RequestLedger} (docs/military-doctrine.md § 4): a CANTCO is answered by a different order once it has cleared.
 * An order that changes while the same CANTCO stands hasn't answered it - the squad leader's order didn't clear what
 * the soldier couldn't do - so the request stays open from its first raise and alarms at its deadline; nor has a contact
 * report in between. Thread-safe.
 */
final class SoldierRequests {

    private static final Logger LOG = LogManager.getLogger(SoldierRequests.class);

    /** The order each soldier held when its CANTCO went up: a different one when it clears is the squad leader's answer. */
    private final Map<String, Order> cantcoOrders = new ConcurrentHashMap<>();

    /** {@code sitrep}'s soldiers' CANTCOs raised, answered or settled in {@code requests} at {@code now}. */
    void track(ChainOfCommand.Sitrep sitrep, RequestLedger requests, long now) {
        for (SoldierStatus soldier : sitrep.soldiers()) {
            String key = "soldier:" + soldier.name();
            if (soldier.report() instanceof Report.Cantco(String reason)) {
                cantcoOrders.putIfAbsent(soldier.name(), soldier.order());
                requests.raise(key, RequestLedger.Echelon.SQUAD_LEADER, soldier.name() + " of " + sitrep.squad(), "CANTCO: " + reason, now)
                        .ifPresent(LOG::info);
            } else if (Progress.passing(soldier.report())) {
                // A fight in between neither clears nor answers a standing CANTCO: what the soldier couldn't do is
                // still undone, and the fight's order is no answer to it. The order held stays the one at the raise.
                continue;
            } else if (cantcoOrders.remove(soldier.name()) instanceof Order held) {
                if (!answers(held, soldier.order())) {
                    requests.settle(key);
                } else {
                    requests.answer(key, now).ifPresent(LOG::info);
                }
            }
        }
    }
}
