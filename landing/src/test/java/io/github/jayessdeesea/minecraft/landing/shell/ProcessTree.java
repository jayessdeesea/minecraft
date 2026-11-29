package io.github.jayessdeesea.minecraft.landing.shell;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The in-process tests' {@link Children}: they run four to a JVM, where the job's "all but me" would kill a neighbour's
 * child, so they end a tree by its parent chain. That misses an MSYS program forked and exec'd from sh - its fork stub
 * is gone for its Windows parent - which is why the tool itself uses the job; the rows here start native children.
 *
 * <p>Like the job's kill, it reads the tree, ends what it read and reads again until a read finds nothing alive, or ten
 * seconds: a root that loops starting children can start one after any one read, which would outlive the kill and hold
 * the test's directory as its working directory. A dead root's children are still found by its pid.
 */
final class ProcessTree implements Children {

    /** How long the tree is read and ended before it is given up as not gone. */
    private static final Duration GONE = Duration.ofSeconds(10);

    /** The pause between reads. */
    private static final long LOOK_MILLIS = 1;

    @Override
    public boolean kill(ProcessHandle root) {
        Instant until = Instant.now().plus(GONE);
        Set<ProcessHandle> seen = new LinkedHashSet<>();
        while (true) {
            Set<ProcessHandle> read = new LinkedHashSet<>(root.descendants().toList());
            for (ProcessHandle each : List.copyOf(seen)) {
                read.addAll(each.descendants().toList());
            }
            seen.addAll(read);
            seen.add(root);
            List<ProcessHandle> alive = seen.stream().filter(ProcessHandle::isAlive).toList();
            if (alive.isEmpty() && !foundMore(root, seen)) {
                return true;
            }
            if (!Instant.now().isBefore(until)) {
                return false;
            }
            root.destroyForcibly();
            seen.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
            try {
                Thread.sleep(LOOK_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /**
     * One read more, once all it has seen is dead: a parent that started a child after the last read and died since is
     * dead before this read, so this read sees every child it could have started. What it finds is added to {@code seen}.
     */
    private static boolean foundMore(ProcessHandle root, Set<ProcessHandle> seen) {
        Set<ProcessHandle> read = new LinkedHashSet<>(root.descendants().toList());
        for (ProcessHandle each : List.copyOf(seen)) {
            read.addAll(each.descendants().toList());
        }
        return seen.addAll(read);
    }
}
