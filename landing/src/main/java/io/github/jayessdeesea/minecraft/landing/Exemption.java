package io.github.jayessdeesea.minecraft.landing;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Which changes land without the suite (operator, 2026-11-28): one whose every path is outside what is built, run or
 * tested - the docs, the backlog, the assistants' own config, the root's prose - has nothing for the suite to catch, so
 * it is pushed without one. The list names what is exempt, never what runs: a path it does not name is verified, so a
 * new tree is verified until it is named here, and a test that comes to read one of these trees takes it off the list.
 */
public final class Exemption {

    /** Trees whose every file is exempt. */
    private static final List<String> TREES = List.of("docs/", "backlog/", ".claude/");

    /** Files at the root that are exempt besides its {@code *.md}. */
    private static final Set<String> ROOT_FILES = Set.of("LICENSE");

    private Exemption() {
    }

    /**
     * The words for the journal when every path the candidate changes is exempt; none when any one is not, or there
     * are none. {@code paths} are as {@code git diff --name-only --no-renames} names them, so a file moved into an
     * exempt tree is also its deletion where it was.
     */
    public static Optional<String> of(Collection<String> paths) {
        if (paths.isEmpty() || !paths.stream().allMatch(Exemption::exempt)) {
            return Optional.empty();
        }
        return Optional.of("no verify: " + paths.size() + (paths.size() == 1 ? " path" : " paths") + ", none built, run or tested");
    }

    static boolean exempt(String path) {
        if (TREES.stream().anyMatch(path::startsWith)) {
            return true;
        }
        return !path.contains("/") && (path.endsWith(".md") || ROOT_FILES.contains(path));
    }
}
