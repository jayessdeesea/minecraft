package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;

import java.util.function.IntPredicate;

/**
 * A block act in flight, held by the work that sent it: what it was, its cell, the sequence it went under, the tick it
 * was sent, and which of the cell's states it wanted - a route step solid, a dig's target gone.
 */
public record BlockAct(String act, BlockPos cell, int seq, int sentTick, IntPredicate wanted) {
}
