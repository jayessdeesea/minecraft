package io.github.jayessdeesea.minecraft.landing;

import java.util.List;
import java.util.Optional;

/**
 * Which jars an install may delete from the tool's home: every jar of the queue's naming and a copy an install left
 * unfinished ({@code .new}), but never the one the args file names now, the one it named before this install - a JVM
 * may have read the old args and not yet opened its jar - or the installing process's own. An args file there but not
 * in the form an install writes may still name the jar the launcher runs, so then nothing is pruned. The jar from before
 * the args file is pruned only once the task is registered on the args file: until then the task and land.sh may still
 * start it. A delete Windows refuses, a jar a process runs from, is kept for a later install's prune. Nothing else in
 * the home - the config, the journal, the locks, the args file, land.sh, task.xml - is ever a candidate.
 */
public final class Prune {

    /** Past this many jars kept, the audit notes it: a process holds each one an install could not prune. */
    static final int MOST_KEPT = 3;

    private static final String NEW = ".new";

    private Prune() {
    }

    /** What the args file said before this install replaced it. */
    public sealed interface Before {
        /** No args file: what started before it ran {@link InstalledJar#BEFORE_ARGS}. */
        record None() implements Before {
        }

        /** An args file not in the form an install writes: which jar it names is not known. */
        record NotInForm() implements Before {
        }

        /** An args file naming the jar {@code name}. */
        record Named(String name) implements Before {
        }
    }

    /**
     * The names in {@code names} to delete: none when the args file before was not in form; {@code taskOnArgs} whether
     * the task is registered on the args file, without which {@link InstalledJar#BEFORE_ARGS} is kept.
     */
    public static List<String> candidates(List<String> names, String namedNow, Before before, Optional<String> own,
                                          boolean taskOnArgs) {
        if (before instanceof Before.NotInForm) {
            return List.of();
        }
        String kept = before instanceof Before.Named named ? named.name() : InstalledJar.BEFORE_ARGS;
        return names.stream().filter(Prune::jar)
                .filter(n -> taskOnArgs || !n.equals(InstalledJar.BEFORE_ARGS))
                .filter(n -> !n.equalsIgnoreCase(namedNow) && !n.equalsIgnoreCase(kept)
                        && own.filter(n::equalsIgnoreCase).isEmpty())
                .toList();
    }

    /** The audit's note when more than {@link #MOST_KEPT} jars are kept in the home; none at or under it. */
    public static Optional<String> keptNote(List<String> names) {
        long kept = names.stream().filter(n -> jar(n) && !n.endsWith(NEW)).count();
        return kept > MOST_KEPT ? Optional.of(kept + " landing jars kept, past " + MOST_KEPT
                + ": a process holds each one an install could not prune") : Optional.empty();
    }

    private static boolean jar(String name) {
        String jar = name.endsWith(NEW) ? name.substring(0, name.length() - NEW.length()) : name;
        return InstalledJar.builtFrom(jar).isPresent() || jar.equals(InstalledJar.BEFORE_ARGS) && !name.endsWith(NEW);
    }
}
