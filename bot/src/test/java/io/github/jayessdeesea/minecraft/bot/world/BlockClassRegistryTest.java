package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.bot.world.BlockClassRegistry.BlockClass;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real protocol-777 state IDs from the server's own blocks.json report, not made-up numbers. */
class BlockClassRegistryTest {

    @Test
    void classifiesRealBlockStates() {
        assertEquals(BlockClass.PASSABLE, BlockClassRegistry.classOf(0));    // air
        assertEquals(BlockClass.STONE, BlockClassRegistry.classOf(1));       // stone: solid, and quarried
        assertEquals(BlockClass.SOIL, BlockClassRegistry.classOf(9));        // grass_block: solid, and dug by hand
        assertEquals(BlockClass.PASSABLE, BlockClassRegistry.classOf(2363)); // short_grass
        assertEquals(BlockClass.HAZARD, BlockClassRegistry.classOf(89));     // water, level 0
        assertEquals(BlockClass.HAZARD, BlockClassRegistry.classOf(4931));   // fire
        assertEquals(BlockClass.TALL, BlockClassRegistry.classOf(8637));     // oak_fence, dry
        assertEquals(BlockClass.HAZARD, BlockClassRegistry.classOf(8635));   // oak_fence, waterlogged
        assertEquals(BlockClass.TALL, BlockClassRegistry.classOf(10382));     // oak_fence_gate, closed
        assertEquals(BlockClass.PASSABLE, BlockClassRegistry.classOf(10380)); // oak_fence_gate, open
        assertEquals(BlockClass.LEAVES, BlockClassRegistry.classOf(268));     // oak_leaves, dry - solid, broken for saplings
        assertEquals(Optional.of("oak"), BlockClassRegistry.leaves(268));
        assertEquals(Optional.of("spruce"), BlockClassRegistry.sapling(32)); // spruce_sapling
        assertEquals(BlockClass.LOG, BlockClassRegistry.classOf(140));        // oak_log, upright
    }

    /** Live: soldiers stood on sugar cane by the camp's water, the server saw them on air, and they fell. */
    /** Each block's tool rides with its hardness: stone a pickaxe's, a chest an axe's, dirt a shovel's, glass nobody's. */
    @Test
    void eachBlockKnowsTheToolThatDigsIt() {
        assertEquals(Hardness.Tool.PICKAXE, BlockClassRegistry.hardness(1).orElseThrow().tool(), "stone");
        assertEquals(Hardness.Tool.AXE, BlockClassRegistry.hardness(5544).orElseThrow().tool(), "a chest");
        assertEquals(Hardness.Tool.SHOVEL, BlockClassRegistry.hardness(10).orElseThrow().tool(), "dirt");
        assertEquals(Hardness.Tool.AXE, BlockClassRegistry.hardness(6866).orElseThrow().tool(), "a crafting table");
        assertEquals(Hardness.Tool.HAND, BlockClassRegistry.hardness(661).orElseThrow().tool(), "glass");
        assertEquals(Hardness.Tool.SHOVEL, BlockClassRegistry.hardness(6875).orElseThrow().tool(), "farmland: a trench is cut through it");
    }

    /** A fence gate, shut or open, is a gate. */
    /** Cobbled deepslate is cobblestone as a block, as it is as an item: a soldier places it as cobblestone. */
    @Test
    void cobbledDeepslateIsCobblestone() {
        assertTrue(BlockClassRegistry.isCobblestone(14) && BlockClassRegistry.isCobblestone(4924), "cobblestone, mossy");
        assertTrue(BlockClassRegistry.isCobblestone(33776), "cobbled deepslate");
    }

    /** A hazard that holds no water is one never dropped into; water, and a block waterlogged, breaks a fall. */
    @Test
    void aDryHazardHoldsNoWater() {
        assertTrue(BlockClassRegistry.isDryHazard(105), "lava");
        assertTrue(BlockClassRegistry.isDryHazard(4931), "fire");
        assertTrue(BlockClassRegistry.isDryHazard(5443), "soul fire");
        assertTrue(BlockClassRegistry.isDryHazard(30519), "powder snow");
        assertFalse(BlockClassRegistry.isDryHazard(89), "water");
        assertFalse(BlockClassRegistry.isDryHazard(8635), "an oak fence, waterlogged");
        assertFalse(BlockClassRegistry.isDryHazard(169), "mangrove roots, waterlogged");
        assertFalse(BlockClassRegistry.isDryHazard(18651), "a bubble column");
        assertFalse(BlockClassRegistry.isDryHazard(1), "stone");
    }

    @Test
    void aFenceGateIsAGate() {
        assertTrue(BlockClassRegistry.isGate(10387) && BlockClassRegistry.isGate(10385), "oak, shut and open");
        assertFalse(BlockClassRegistry.isGate(8666), "a fence isn't");
    }

    @Test
    void whatABodyWalksThroughIsPassable() {
        assertEquals(BlockClass.PASSABLE, BlockClassRegistry.classOf(8617));  // sugar_cane
        assertEquals(BlockClass.PASSABLE, BlockClassRegistry.classOf(3828));  // brown_mushroom
    }

    @Test
    void unknownAndNegativeIdsAreSolid() {
        assertEquals(BlockClass.SOLID, BlockClassRegistry.classOf(-1));
        assertEquals(BlockClass.SOLID, BlockClassRegistry.classOf(10_000_000));
    }

    @Test
    void waterAndWhatGrowsOnlyInItAreSwumButLavaIsNot() {
        assertTrue(BlockClassRegistry.isWater(89));     // water, a source
        assertTrue(BlockClassRegistry.isWater(2370));   // seagrass: stands in water
        assertTrue(BlockClassRegistry.isWater(18419));  // kelp
        assertFalse(BlockClassRegistry.isWater(105));   // lava
    }

    @Test
    void rockCarriesItsHardnessAndThePickaxeItNeeds() {
        assertEquals(new Hardness(1.5, 0), BlockClassRegistry.hardness(1).orElseThrow()); // stone
    }
}
