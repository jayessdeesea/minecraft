package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.EntryId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A waiter's mark (backlog/landing-batches.md, commit 8): a waiter that meets its mark locked for a moment - an audit's
 * look - takes the lock once it is let go, so a live waiter is never noted gone; one it cannot take at all is said.
 */
class WaiterMarkTest {

    @TempDir
    Path dir;

    private final ByteArrayOutputStream printed = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(printed, true, StandardCharsets.UTF_8);
    private final EntryId id = EntryId.parse("20261126T120000Z-0000000a");

    /** The lock an audit's look holds, let go at the waiter's first wait. */
    @Test
    void aWaiterTakesTheLockAnAuditLetsGo() throws IOException {
        Files.createDirectories(dir);
        FileChannel look = FileChannel.open(dir.resolve(id.value()), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock held = look.lock();
        AtomicInteger waits = new AtomicInteger();
        WaiterMark marks = new WaiterMark(dir, out);
        WaiterMark.Held mark = marks.hold(id, d -> {
            waits.incrementAndGet();
            try {
                held.release();
                look.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        assertTrue(waits.get() > 0, "it waited for the look");
        assertFalse(marks.gone(id), "a live waiter holds its mark");
        mark.done(false);
        assertTrue(marks.gone(id), "a waiter gone unheard");
    }

    /** A mark left by a land that queues with no waiter is there and unlocked: gone; a later waiter takes it. */
    @Test
    void aMarkLeftIsAWaiterGoneUntilAWaiterHoldsIt() {
        WaiterMark marks = new WaiterMark(dir.resolve("waiters"), out);
        marks.leave(id);
        assertTrue(marks.gone(id), "left unlocked");
        WaiterMark.Held mark = marks.hold(id, d -> {
        });
        assertFalse(marks.gone(id), "a waiter holds it");
        mark.done(true);
        assertFalse(marks.gone(id), "heard, deleted");
        assertEquals("", printed.toString(StandardCharsets.UTF_8));
    }

    /** A lock never let go: the waiter goes on unmarked, and says so. */
    @Test
    void aLockNeverLetGoIsSaid() throws IOException {
        Files.createDirectories(dir);
        try (FileChannel look = FileChannel.open(dir.resolve(id.value()), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); FileLock held = look.lock()) {
            WaiterMark.Held mark = new WaiterMark(dir, out).hold(id, d -> {
            });
            mark.done(false);
            assertTrue(printed.toString(StandardCharsets.UTF_8).contains("not locked"), printed.toString(StandardCharsets.UTF_8));
            assertTrue(held.isValid());
        }
        assertEquals(true, Files.exists(dir.resolve(id.value())));
    }

    /** A lock the waiter cannot let go - its channel closed under it: said, naming the mark and why, and it goes on. */
    @Test
    void aMarkNotLetGoIsSaid() throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(id.value());
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = channel.lock();
        channel.close();
        new WaiterMark(dir, out).done(file, channel, java.util.Optional.of(lock), true);
        String said = printed.toString(StandardCharsets.UTF_8);
        assertTrue(said.contains(file.toString()) && said.contains("ClosedChannelException"), said);
    }

    /** An I/O error taking the lock is not another holding it: said at once, with why, and the wait goes on unlocked. */
    @Test
    void anIoErrorLockingIsSaidAsOne() throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(id.value());
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        channel.close();
        AtomicInteger waits = new AtomicInteger();
        WaiterMark.Held mark = new WaiterMark(dir, out).locked(id, file, channel, d -> waits.incrementAndGet());
        mark.done(false);
        String said = printed.toString(StandardCharsets.UTF_8);
        assertTrue(said.contains("ClosedChannelException"), said);
        assertFalse(said.contains("another holds it"), said);
        assertEquals(0, waits.get(), "no retry for an I/O error");
    }
}
