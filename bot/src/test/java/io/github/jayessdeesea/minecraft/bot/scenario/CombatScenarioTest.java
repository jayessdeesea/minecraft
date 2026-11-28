package io.github.jayessdeesea.minecraft.bot.scenario;

import io.github.jayessdeesea.minecraft.bot.BodyMeasures;
import io.github.jayessdeesea.minecraft.bot.ContactThresholds;
import io.github.jayessdeesea.minecraft.bot.DeterministicSoldier;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.WeaponStats;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.ReactToContact;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Risk;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * One soldier on its way somewhere, met by one simulated hostile of each archetype ({@link Battle}),
 * across many seeds. Checks the contact reflex's contract in every variant - a hostile within
 * {@link ContactThresholds#CONTACT_RADIUS} means the soldier reports InContact - and prints how
 * each fight ends, so a change to the reflex shows up as a change in outcomes.
 *
 * <p>{@code -Dcombat.seeds=200} for a wider sweep.
 */
@Tag("slow")
class CombatScenarioTest {

    private static final int DEFAULT_SEEDS = 40;
    private static final int TICKS = 1_200;
    private static final double BROKE_CONTACT = 16;
    /** Food 20: vanilla regenerates roughly 1 health every 80 ticks when well fed. */

    enum Ending { DIED, KILLED_IT, SURVIVED_BLAST, BROKE_CONTACT, STILL_ENGAGED }

    /** How a fight ended, the health left, and what the last tick's blows took - a creeper's blast, if it blew. */
    record Fight(Battle.Archetype archetype, long seed, Ending ending, double healthLeft, double lastTaken) {
        Fight(Battle.Archetype archetype, long seed, Ending ending, double healthLeft) {
            this(archetype, seed, ending, healthLeft, 0);
        }
    }

    @Test
    void contactReflexAgainstEachArchetype() {
        int seeds = Integer.getInteger("combat.seeds", DEFAULT_SEEDS);
        StringBuilder table = new StringBuilder("\nOne soldier vs one hostile, " + seeds + " seeds each:\n");
        for (Optional<String> weapon : List.of(Optional.<String>empty(), Optional.of("wooden_sword"), Optional.of("stone_sword"))) {
            for (Battle.Archetype archetype : Battle.Archetype.values()) {
                Map<Ending, Integer> endings = new EnumMap<>(Ending.class);
                double health = 0;
                for (long seed = 1; seed <= seeds; seed++) {
                    Fight fight = fight(archetype, seed, weapon);
                    endings.merge(fight.ending(), 1, Integer::sum);
                    health += fight.healthLeft();
                }
                table.append(String.format(Locale.ROOT, "  %-13s %-9s %s, %.1f health left on average%n",
                        weapon.orElse("bare-handed"), archetype, endings, health / seeds));
            }
            // An archer among trees: cover to be had.
            Map<Ending, Integer> endings = new EnumMap<>(Ending.class);
            double health = 0;
            for (long seed = 1; seed <= seeds; seed++) {
                Fight fight = fight(Battle.Archetype.SKELETON, seed, weapon, Terrain.FOREST);
                endings.merge(fight.ending(), 1, Integer::sum);
                health += fight.healthLeft();
            }
            table.append(String.format(Locale.ROOT, "  %-13s %-9s %s, %.1f health left on average (in a forest)%n",
                    weapon.orElse("bare-handed"), Battle.Archetype.SKELETON, endings, health / seeds));
        }
        System.out.println(table);
    }

    /** A squad fight's result: how many soldiers died, and whether every hostile did. */
    record SquadFight(int deaths, boolean won) {
    }

    /**
     * Three zombies jump the flank of a squad spread in a line at a 10-block interval - too far
     * apart for the others' reflexes to notice - with and without the react-to-contact drill, and a
     * lone soldier against the same three for reference.
     */
    @Test
    void reactToContactAgainstThreeZombies() {
        int seeds = Integer.getInteger("combat.seeds", DEFAULT_SEEDS);
        StringBuilder table = new StringBuilder("\nThree zombies on one soldier's flank, " + seeds + " seeds each:\n");
        for (String setup : new String[]{"alone", "squad, no support", "squad, react to contact"}) {
            int deaths = 0;
            int wins = 0;
            for (long seed = 1; seed <= seeds; seed++) {
                SquadFight fight = squadFight(seed, setup.equals("alone") ? 1 : 3, setup.endsWith("contact"));
                deaths += fight.deaths();
                wins += fight.won() ? 1 : 0;
            }
            table.append(String.format(Locale.ROOT, "  %-24s %3d wins, %3d soldier deaths%n", setup, wins, deaths));
        }
        System.out.println(table);
    }

    static SquadFight squadFight(long seed, int soldiers, boolean support) {
        SyntheticWorld world = Scenario.generate(Terrain.FLAT, seed).world();
        Battle battle = new Battle(world, seed);
        Random random = new Random(seed);
        List<DeterministicSoldier> squad = new ArrayList<>();
        List<Order> slots = new ArrayList<>();
        double[] health = new double[soldiers];
        Body[] bodies = new Body[soldiers]; // each the server's food, regeneration and armour wear
        for (int i = 0; i < soldiers; i++) {
            int x = i * 10 - 10;
            world.clearAbove(x, 20);
            DeterministicSoldier soldier = new DeterministicSoldier("S" + i, new Position(x + 0.5, world.ground(x, 20) + 1, 20.5));
            soldier.reportHealth(20, 20);
            squad.add(soldier);
            slots.add(new Order.MoveTo(x + 0.5, Scenario.BASE_GROUND + 1, -40.5, 3, 3, Risk.LOW));
            soldier.receiveOrder(slots.get(i));
            health[i] = 20;
            bodies[i] = new Body(Armour.NONE);
        }
        // The pack comes in on the west flank, just inside the first soldier's contact radius.
        double packX = -10.5 - 6 - random.nextDouble() * 1.5;
        double packZ = 20.5 - 2 + random.nextDouble() * 4;
        for (int j = 0; j < 3; j++) {
            battle.spawn(Battle.Archetype.ZOMBIE, packX - j * 1.2, packZ + (j - 1) * 1.2);
        }

        int deaths = 0;
        for (int tick = 0; tick < TICKS; tick++) {
            List<Integer> alive = new ArrayList<>();
            for (int i = 0; i < soldiers; i++) {
                if (health[i] > 0) {
                    alive.add(i);
                }
            }
            if (alive.isEmpty() || battle.hostiles().stream().noneMatch(Battle.Hostile::alive)) {
                break;
            }
            if (support && tick % 20 == 0) {
                List<SoldierStatus> statuses = alive.stream().map(i -> squad.get(i).status()).toList();
                List<Order> base = alive.stream().map(slots::get).toList();
                List<Order> orders = ReactToContact.orders(statuses, base);
                for (int k = 0; k < alive.size(); k++) {
                    squad.get(alive.get(k)).receiveOrder(orders.get(k));
                }
            }
            List<Position> positions = new ArrayList<>();
            for (int i : alive) {
                DeterministicSoldier soldier = squad.get(i);
                OptionalInt attack = soldier.tick(battle);
                Position now = soldier.status().position();
                if (attack.isPresent() && !bodies[i].eating()) { // no swing while it eats
                    battle.strike(attack.getAsInt(), now, BodyMeasures.ATTACK_REACH);
                    bodies[i].attacked();
                }
                positions.add(now);
            }
            double[] damage = battle.step(positions);
            for (int k = 0; k < alive.size(); k++) {
                int i = alive.get(k);
                double taken = bodies[i].hit(damage[k]);
                boolean healed = bodies[i].tick(Body.free(squad.get(i), battle));
                health[i] = bodies[i].health();
                if (taken > 0 || healed) {
                    squad.get(i).reportHealth(Math.max(0, health[i]), bodies[i].food());
                    if (health[i] <= 0) {
                        deaths++;
                    }
                }
            }
        }
        return new SquadFight(deaths, battle.hostiles().stream().noneMatch(Battle.Hostile::alive));
    }

    static Fight fight(Battle.Archetype archetype, long seed) {
        return fight(archetype, seed, Optional.empty());
    }

    static Fight fight(Battle.Archetype archetype, long seed, Optional<String> weapon) {
        return fight(archetype, seed, weapon, Terrain.FLAT);
    }

    static Fight fight(Battle.Archetype archetype, long seed, Optional<String> weapon, Terrain terrain) {
        return fight(archetype, seed, weapon, terrain, Armour.NONE, false);
    }

    /** What a soldier wears, by the equipment ladder's iron rungs: pieces, and their armour points. */
    enum Armour {
        NONE(0, 0), CHESTPLATE(1, 6), CHEST_AND_LEGS(2, 11), FULL_IRON(4, 15);

        final int pieces;
        final int points;

        Armour(int pieces, int points) {
            this.pieces = pieces;
            this.points = points;
        }

        /** Vanilla's armour formula, no toughness: each effective point takes 4% off, and a heavy blow gets more through. */
        double absorb(double damage) {
            double effective = Math.min(20, Math.max(points / 5.0, points - damage / 2));
            return damage * (1 - effective / 25);
        }
    }

    /** What iron armour is worth, a rung at a time, under a stone sword. */
    @Test
    void armourAgainstEachArchetype() {
        int seeds = Integer.getInteger("combat.seeds", DEFAULT_SEEDS);
        StringBuilder table = new StringBuilder("\nA stone sword, iron armour and a shield, " + seeds + " seeds each:\n");
        for (Armour armour : Armour.values()) {
            for (boolean shield : new boolean[]{false, true}) {
                for (Battle.Archetype archetype : Battle.Archetype.values()) {
                    Map<Ending, Integer> endings = new EnumMap<>(Ending.class);
                    double health = 0;
                    for (long seed = 1; seed <= seeds; seed++) {
                        Fight fight = fight(archetype, seed, Optional.of("stone_sword"), Terrain.FLAT, armour, shield);
                        endings.merge(fight.ending(), 1, Integer::sum);
                        health += fight.healthLeft();
                    }
                    table.append(String.format(Locale.ROOT, "  %-14s %-9s %-9s %s, %.1f health left on average%n",
                            armour, shield ? "shield" : "", archetype, endings, health / seeds));
                }
            }
        }
        System.out.println(table);
    }

    static Fight fight(Battle.Archetype archetype, long seed, Optional<String> weapon, Terrain terrain, Armour armour, boolean shield) {
        return fight(archetype, seed, weapon, terrain, armour, shield, false);
    }

    /** Water this far round the soldier's start, {@link #MOAT_WIDTH} wide: a hostile beyond it can't be closed on. */
    static final int MOAT_RADIUS = 6;
    /** How far past the generated box a fight's ground goes on (SyntheticWorld#open). */
    static final int OPEN = 112;
    static final int MOAT_WIDTH = 4;

    /** An armed soldier against a skeleton it can't reach - across water - among trees and in the open. */
    @Test
    void anArmedSoldierPinnedByAnArcherItCantReach() {
        int seeds = Integer.getInteger("combat.seeds", DEFAULT_SEEDS);
        StringBuilder table = new StringBuilder("\nA stone sword against a skeleton across water, " + seeds + " seeds each:\n");
        for (Terrain terrain : List.of(Terrain.FLAT, Terrain.FOREST)) {
            Map<Ending, Integer> endings = new EnumMap<>(Ending.class);
            double health = 0;
            for (long seed = 1; seed <= seeds; seed++) {
                Fight fight = fight(Battle.Archetype.SKELETON, seed, Optional.of("stone_sword"), terrain, Armour.NONE, false, true);
                endings.merge(fight.ending(), 1, Integer::sum);
                health += fight.healthLeft();
            }
            table.append(String.format(Locale.ROOT, "  %-7s %s, %.1f health left on average%n", terrain, endings, health / seeds));
        }
        System.out.println(table);
    }

    /**
     * A stone sword on a lip 5 over a skeleton 6 off, a wall straight away from it and the ledge open at 90 degrees
     * (operator, 2026-11-28: back off the lip): it ends out of the skeleton's sight, alive.
     */
    @Test
    void offALipOverASkeleton() {
        SyntheticWorld world = new SyntheticWorld(Scenario.BASE_GROUND);
        int ledge = Scenario.BASE_GROUND + 5;
        for (int x = -12; x <= 0; x++) {
            for (int z = -12; z <= 12; z++) {
                world.setGround(x, z, ledge);
            }
        }
        for (int z = -1; z <= 1; z++) {
            for (int y = ledge + 1; y <= ledge + 4; y++) {
                world.solid(-1, y, z);
            }
        }
        Battle battle = new Battle(world, 1);
        Battle.Hostile skeleton = battle.spawnHolding(Battle.Archetype.SKELETON, 6.5, 0.5);
        DeterministicSoldier soldier = new DeterministicSoldier("Alice", new Position(0.5, ledge + 1, 0.5));
        Body body = new Body(20, 20, 5, Armour.NONE);
        soldier.reportHealth(20, 20);
        soldier.reportKit(new Kit(Optional.of("stone_sword"), 0, 0, 0, 0, 0, Body.RATIONS, false));
        List<String> said = new ArrayList<>();
        Position now = soldier.status().position();
        for (int tick = 0; tick < 600; tick++) {
            soldier.tick(battle);
            now = soldier.status().position();
            String response = soldier.contactResponse();
            if (response != null && (said.isEmpty() || !said.getLast().equals(response))) {
                said.add(response);
            }
            double damage = body.hit(battle.step(now, OptionalDouble.empty()));
            boolean healed = body.tick(Body.free(soldier, battle));
            if (damage > 0 || healed) {
                soldier.reportHealth(Math.max(0, body.health()), body.food());
            }
            if (body.health() <= 0) {
                fail("shot dead on the lip at tick " + tick + ", at " + now + ": " + said);
            }
        }
        Position archer = new Position(skeleton.x, world.ground((int) Math.floor(skeleton.x), (int) Math.floor(skeleton.z)) + 1, skeleton.z);
        if (battle.canSee(archer, now)) {
            fail("still in the skeleton's sight at " + now + ", " + body.health() + " health: " + said);
        }
        if (!said.contains("backs off the lip: boxed in, an archer more than 4.0 below")) {
            fail("out of sight without backing off the lip: " + said);
        }
        System.out.println("Off a lip over a skeleton: at " + now + ", " + body.health() + " health: " + said);
    }

    static Fight fight(Battle.Archetype archetype, long seed, Optional<String> weapon, Terrain terrain, Armour armour, boolean shield,
                       boolean moat) {
        return fight(archetype, seed, weapon, terrain, armour, shield, moat, 20);
    }

    /** As above, the soldier meeting the hostile at {@code startHealth}, fed (CombatConditionMatrixTest). */
    static Fight fight(Battle.Archetype archetype, long seed, Optional<String> weapon, Terrain terrain, Armour armour, boolean shield,
                       boolean moat, double startHealth) {
        Scenario scenario = Scenario.generate(terrain, seed);
        scenario.world().open(OPEN); // no wall at 48 to corner a flight
        Battle battle = new Battle(scenario.world(), seed);
        // Start mid-map: the synthetic world is a closed box, and a retreat that backs into its
        // edge is cornered in a way the open live world wouldn't corner it.
        BlockPos start = new BlockPos(0, scenario.world().ground(0, 0) + 1, 0);
        scenario.world().clearAbove(0, 0);
        if (moat) {
            for (int x = -MOAT_RADIUS - MOAT_WIDTH; x <= MOAT_RADIUS + MOAT_WIDTH; x++) {
                for (int z = -MOAT_RADIUS - MOAT_WIDTH; z <= MOAT_RADIUS + MOAT_WIDTH; z++) {
                    double r = Math.hypot(x, z);
                    if (r >= MOAT_RADIUS - 0.5 && r < MOAT_RADIUS + MOAT_WIDTH) {
                        scenario.world().hazard(x, scenario.world().ground(x, z) + 1, z);
                    }
                }
            }
        }
        Random random = new Random(seed);
        double angle = random.nextDouble() * Math.PI * 2;
        double range = 10 + random.nextDouble() * 4;
        Battle.Hostile hostile = battle.spawn(archetype, start.x() + 0.5 + Math.cos(angle) * range,
                start.z() + 0.5 + Math.sin(angle) * range);

        DeterministicSoldier soldier = new DeterministicSoldier("Alice", new Position(start.x() + 0.5, start.y(), start.z() + 0.5));
        double health = startHealth;
        Body body = new Body(startHealth, 20, 5, armour); // the server's food, regeneration and armour wear
        soldier.reportHealth(health, 20);
        soldier.reportKit(new Kit(weapon, 0, armour.pieces, 0, 0, 0, Body.RATIONS, shield));
        int shieldUp = 0;
        double blow = WeaponStats.melee(weapon).damage();
        BlockPos objective = scenario.objective();
        soldier.receiveOrder(new Order.MoveTo(objective.x() + 0.5, objective.y(), objective.z() + 0.5, 1.5, 1, Risk.LOW));

        for (int tick = 0; tick < TICKS; tick++) {
            Position before = soldier.status().position();
            // A hostile in contact radius that the soldier can see - one behind a trunk isn't contact.
            Position eye = new Position(before.x(), before.y() + BodyMeasures.EYE_HEIGHT, before.z());
            boolean threatened = battle.nearbyHostiles(before, ContactThresholds.CONTACT_RADIUS).stream()
                    .anyMatch(h -> DeterministicSoldier.lineOfSight(scenario.world(), eye, new Position(h.position().x(),
                            h.position().y() + BodyMeasures.TARGET_HEIGHT, h.position().z())));
            OptionalInt attack = soldier.tick(battle);
            // One it lets be - no way between them on foot, across a ravine - it carries on past (DeterministicSoldier.lettingBe).
            if (threatened && !soldier.lettingBe() && !(soldier.status().report() instanceof Report.InContact)) {
                fail(archetype + " " + terrain + " " + armour + " at " + startHealth + " seed=" + seed + " tick " + tick + ": hostile within contact radius but reported "
                        + soldier.status().report());
            }
            Position now = soldier.status().position();
            if (attack.isPresent() && !body.eating()) { // no swing while it eats
                battle.strike(attack.getAsInt(), now, BodyMeasures.ATTACK_REACH, blow);
                body.attacked();
            }
            shieldUp = soldier.shieldRaised() ? shieldUp + 1 : 0;
            double damage = body.hit(battle.step(now, shieldUp > Battle.SHIELD_DELAY_TICKS
                    ? OptionalDouble.of(soldier.yaw()) : OptionalDouble.empty()));
            boolean healed = body.tick(Body.free(soldier, battle));
            health = body.health();
            if (damage > 0 || healed) {
                soldier.reportHealth(Math.max(0, health), body.food());
            }
            if (health <= 0) {
                return new Fight(archetype, seed, Ending.DIED, 0);
            }
            if (!hostile.alive()) {
                return new Fight(archetype, seed, hostile.exploded ? Ending.SURVIVED_BLAST : Ending.KILLED_IT, health, damage);
            }
        }
        Position end = soldier.status().position();
        double apart = Math.hypot(end.x() - hostile.x, end.z() - hostile.z);
        return new Fight(archetype, seed, apart > BROKE_CONTACT ? Ending.BROKE_CONTACT : Ending.STILL_ENGAGED, health);
    }
}
