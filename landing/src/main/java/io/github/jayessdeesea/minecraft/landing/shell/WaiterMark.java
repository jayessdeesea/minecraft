package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.EntryId;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Optional;

/**
 * Whether a {@code land} is waiting on an entry, for the audit's note of a culprit no one heard charged: the file
 * {@code waiters/<id>}, made when the entry is queued and locked while a {@code land} waits on it - the lock is the
 * operating system's, so a waiter that dies lets it go - and deleted once a waiter has heard how the entry settled. A
 * file there and unlocked is an entry whose waiter is gone unheard: killed, ended by its timeout, or queued with
 * none. An audit's look locks it for a moment, so a waiter that finds it locked waits for the lock before it goes on.
 * A witness: a mark that cannot be made or locked is said and the landing goes on without it; a submitter from before
 * the mark makes none, and its culprits are never noted.
 */
final class WaiterMark {

    /** How long a waiter tries for its mark's lock: an audit holds it for one look, far less. */
    static final Duration TRYING = Duration.ofSeconds(2);
    private static final Duration AGAIN = Duration.ofMillis(10);

    private final Path dir;
    private final PrintStream out;

    WaiterMark(Path dir, PrintStream out) {
        this.dir = dir;
        this.out = out;
    }

    /** A waiter's hold on its entry's mark, given up when it stops waiting. */
    interface Held {
        /** Stops waiting: the lock let go, and the mark deleted when the waiter {@code heard} the entry settle. */
        void done(boolean heard);
    }

    /**
     * The mark of {@code id}, made if it is not there, and locked while this process waits - tried again each
     * {@code sleeper}'s wait while another holds it, up to {@link #TRYING}; not taken by then, it is said.
     */
    Held hold(EntryId id, Sleeper sleeper) {
        Path file = dir.resolve(id.value());
        FileChannel channel;
        try {
            Files.createDirectories(dir);
            channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        } catch (IOException e) {
            out.println("note: no waiter's mark for " + id + " (" + e + "): a charge it misses is not noted");
            return heard -> {
            };
        }
        return locked(id, file, channel, sleeper);
    }

    /**
     * The mark of {@code id} made, if it is not there, and left unlocked: a {@code land} that queues with no waiter. A
     * mark not made is said, as {@link #hold}'s.
     */
    void leave(EntryId id) {
        try {
            Files.createDirectories(dir);
            FileChannel.open(dir.resolve(id.value()), StandardOpenOption.CREATE, StandardOpenOption.WRITE).close();
        } catch (IOException e) {
            out.println("note: no waiter's mark for " + id + " (" + e + "): a charge it misses is not noted");
        }
    }

    /** {@code id}'s mark, open on {@code channel}, locked as {@link #hold} says. */
    Held locked(EntryId id, Path file, FileChannel channel, Sleeper sleeper) {
        Optional<FileLock> lock = Optional.empty();
        try {
            for (long tries = TRYING.toMillis() / AGAIN.toMillis(); lock.isEmpty() && tries >= 0; tries--) {
                lock = tryLock(channel);
                if (lock.isEmpty() && tries > 0) {
                    sleeper.sleep(AGAIN);
                }
            }
            if (lock.isEmpty()) {
                out.println("note: the waiter's mark for " + id + " not locked in " + TRYING + ": another holds it");
            }
        } catch (IOException e) {
            // not another holding it: tried again it fails again, so said at once and the wait goes on unlocked
            out.println("note: the waiter's mark for " + id + " not locked (" + e + "): the wait goes on unlocked");
        }
        Optional<FileLock> taken = lock;
        return heard -> done(file, channel, taken, heard);
    }

    /** The lock, or none while another holds it. */
    private static Optional<FileLock> tryLock(FileChannel channel) throws IOException {
        try {
            return Optional.ofNullable(channel.tryLock());
        } catch (OverlappingFileLockException held) {
            return Optional.empty();
        }
    }

    /** Stops waiting on {@code file}'s mark: the lock let go, the channel closed, and the mark deleted if {@code heard}. */
    void done(Path file, FileChannel channel, Optional<FileLock> lock, boolean heard) {
        try {
            if (lock.isPresent()) {
                lock.get().release();
            }
            channel.close();
            if (heard) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            // a witness: the waiter's exit is as without it; a mark left - another waiter on the entry may hold it
            // still - is that waiter's done or the prune's to delete
            out.println("note: the waiter's mark " + file + " not let go (" + e + "): the waiter goes on");
        }
    }

    /** Whether {@code id}'s mark is there and no waiter holds it: the waiter gone, unheard. */
    boolean gone(EntryId id) {
        return look(id, false);
    }

    /** {@code id}'s mark deleted if no waiter holds it, while this look holds its lock, so no waiter takes it between. */
    void deleteIfGone(EntryId id) {
        look(id, true);
    }

    private boolean look(EntryId id, boolean delete) {
        Path file = dir.resolve(id.value());
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            FileLock lock = channel.tryLock();
            if (lock == null) {
                return false;
            }
            try {
                if (delete) {
                    Files.deleteIfExists(file);
                }
            } finally {
                lock.release();
            }
            return true;
        } catch (OverlappingFileLockException held) {
            return false;
        } catch (NoSuchFileException heard) {
            return false;
        } catch (IOException e) {
            out.println("note: the waiter's mark of " + id + " unread (" + e + ")");
            return false;
        }
    }
}
