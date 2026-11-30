package io.github.jayessdeesea.minecraft.launcher.shell;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Optional;

/**
 * launch.lock: one launch command at a time - a pass, or a session's {@code done} - held by the kernel for its holder's
 * process life and dropped when that process ends, however it ends. Waited for up to a bound, never broken; the file is
 * never deleted. It is not the session lock: that is the ledger's open {@code Started}.
 */
final class LaunchLock {

    private static final Duration POLL = Duration.ofMillis(200);

    private LaunchLock() {
    }

    /** The lock, once no other holds it, within {@code wait}; none if it stayed held. */
    static Optional<Held> acquire(Path file, Duration wait) {
        long deadline = System.nanoTime() + wait.toNanos();
        while (true) {
            Optional<Held> held = tryAcquire(file);
            if (held.isPresent() || System.nanoTime() - deadline >= 0) {
                return held;
            }
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted waiting for " + file, e);
            }
        }
    }

    private static Optional<Held> tryAcquire(Path file) {
        FileChannel channel;
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException("the lock file " + file + " not opened", e);
        }
        try {
            FileLock lock = channel.tryLock();
            if (lock != null) {
                return Optional.of(new Held(channel, lock));
            }
        } catch (OverlappingFileLockException held) {
            // held in this JVM: as held as by another process
        } catch (IOException e) {
            close(channel);
            throw new UncheckedIOException("the lock " + file + " not tried", e);
        }
        close(channel);
        return Optional.empty();
    }

    private static void close(FileChannel channel) {
        try {
            channel.close();
        } catch (IOException e) {
            throw new UncheckedIOException("the lock file not closed", e);
        }
    }

    /** The lock held, until closed. */
    static final class Held implements AutoCloseable {
        private final FileChannel channel;
        private final FileLock lock;

        private Held(FileChannel channel, FileLock lock) {
            this.channel = channel;
            this.lock = lock;
        }

        @Override
        public void close() {
            try {
                lock.release();
                channel.close();
            } catch (IOException e) {
                throw new UncheckedIOException("launch.lock not released", e);
            }
        }
    }
}
