package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.ItemPath;
import io.github.jayessdeesea.minecraft.objectives.Kind;
import io.github.jayessdeesea.minecraft.objectives.Start;
import io.github.jayessdeesea.minecraft.objectives.Started;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The starts made, as refs: each a commit on its base's tree whose {@code Dispatch-Kind:} and {@code Dispatch-Item:}
 * trailers say what it started, committed at the clock's time, its ref the start's key ({@code refs/dispatch/<key>})
 * moved under a namespace - {@code refs/dispatch-shadow/} in shadow, so a shadow pass makes no real key. Made by
 * {@code update-ref} against the zero oid: create-only, so one event never starts two sessions.
 */
final class Refs {

    /** The keys {@code Dispatcher} names its starts by. */
    static final String KEYS = "refs/dispatch/";
    /** Where shadow makes them. */
    static final String SHADOW = "refs/dispatch-shadow/";
    private static final String ZERO = "0".repeat(40);
    private static final String KIND = "Dispatch-Kind";
    private static final String ITEM = "Dispatch-Item";

    private final Git git;
    private final String namespace;

    Refs(Git git, String namespace) {
        if (!namespace.startsWith("refs/") || !namespace.endsWith("/")) {
            throw new IllegalArgumentException("not a namespace of refs: " + namespace);
        }
        this.git = git;
        this.namespace = namespace;
    }

    /** The start's ref, made at {@code at}: true when made, false when it was there already - another made it first. */
    boolean create(Start start, Instant at) {
        if (!start.ref().startsWith(KEYS)) {
            throw new IllegalArgumentException("a start keyed outside " + KEYS + ": " + start.ref());
        }
        String ref = namespace + start.ref().substring(KEYS.length());
        StringBuilder message = new StringBuilder("dispatch ").append(start.kind()).append(' ').append(start.items())
                .append("\n\n").append(KIND).append(": ").append(start.kind()).append('\n');
        start.items().forEach(p -> message.append(ITEM).append(": ").append(p).append('\n'));
        String date = at.getEpochSecond() + " +0000";
        Processes.Ran made = git.run(List.of("commit-tree", start.base() + "^{tree}", "-p", start.base(), "-F", "-"),
                message.toString(), Map.of("GIT_COMMITTER_DATE", date, "GIT_AUTHOR_DATE", date, "GIT_COMMITTER_NAME",
                        "objectives", "GIT_COMMITTER_EMAIL", "objectives@localhost", "GIT_AUTHOR_NAME", "objectives",
                        "GIT_AUTHOR_EMAIL", "objectives@localhost"));
        if (made.exit() != 0) {
            throw new IllegalStateException(ref + ": no commit on " + start.base() + ": " + made.err().strip());
        }
        Processes.Ran updated = git.run(List.of("update-ref", ref, made.text().strip(), ZERO), "", Map.of());
        if (updated.exit() == 0) {
            return true;
        }
        if (git.run(List.of("rev-parse", "--verify", "-q", ref), "", Map.of()).exit() == 0) {
            return false;
        }
        throw new IllegalStateException(ref + " not made: " + updated.err().strip());
    }

    /**
     * Every start made under the namespace, keyed as the dispatcher keys it, its trailers as git parses them; a ref that
     * doesn't say one kind and its items is loud.
     */
    List<Started> started() {
        String out = git.ok("for-each-ref", "--format=%(refname)%00%(committerdate:iso-strict)%00%(trailers:only,unfold,"
                + "separator=%x1F)", namespace);
        List<Started> started = new ArrayList<>();
        for (String line : out.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] f = line.split("\0", -1);
            if (f.length != 3) {
                throw new IllegalStateException("git for-each-ref said '" + line.replace('\0', '|') + "'");
            }
            List<String> kinds = new ArrayList<>();
            List<ItemPath> items = new ArrayList<>();
            for (String trailer : f[2].split("\u001F")) {
                int colon = trailer.indexOf(':');
                String key = colon < 0 ? "" : trailer.substring(0, colon).strip();
                String value = colon < 0 ? "" : trailer.substring(colon + 1).strip();
                if (key.equalsIgnoreCase(KIND)) {
                    kinds.add(value);
                } else if (key.equalsIgnoreCase(ITEM)) {
                    items.add(ItemPath.parse(value).orElseThrow(() -> new IllegalStateException(f[0] + ": " + value + " is no item")));
                }
            }
            if (kinds.size() != 1 || items.isEmpty()) {
                throw new IllegalStateException(f[0] + " says no one kind and its items: " + f[2].replace('\u001F', '|'));
            }
            Kind kind = Arrays.stream(Kind.values()).filter(k -> k.name().equals(kinds.getFirst())).findFirst()
                    .orElseThrow(() -> new IllegalStateException(f[0] + ": no kind " + kinds.getFirst()));
            started.add(new Started(KEYS + f[0].substring(namespace.length()), Git.time(f[1]), kind, items));
        }
        return started;
    }
}
