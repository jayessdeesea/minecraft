package io.github.jayessdeesea.minecraft.objectives;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A pass's answer for a reader (backlog/objective-lifecycle.md, commit 5): the halt first; the starts due, oldest first,
 * each with its age, the next marked and each other with why it is held; every said line; and the questions waiting,
 * each with its age - the time its item last changed on main.
 */
public final class Digest {

    private Digest() {
    }

    /** The digest of {@code d}, decided over {@code queue} and the items' {@code facts}, at {@code now}. */
    public static String text(Dispatch d, Queue queue, List<ItemFacts> facts, Instant now) {
        Map<ItemPath, ItemFacts> items = facts.stream().collect(Collectors.toMap(ItemFacts::path, Function.identity(),
                (a, b) -> a));
        StringBuilder b = new StringBuilder();
        b.append("# The dispatcher, ").append(now).append("\n\nMain ").append(queue.main()).append(", the queue read at ")
                .append(queue.at()).append(".\n\n");
        if (queue.halted() != null) {
            b.append("HALTED: ").append(queue.halted()).append(" - nothing starts.\n\n");
        }
        b.append("## Starts due, oldest first\n");
        List<Start> starts = d.starts().stream().sorted(Comparator.comparing(Start::since).thenComparing(Start::ref)).toList();
        if (starts.isEmpty()) {
            b.append("none\n");
        }
        String waiting = d.questionsWaiting().stream().map(ItemPath::toString).collect(Collectors.joining(", "));
        for (Start s : starts) {
            boolean next = s.equals(d.next());
            b.append("- ").append(next ? "next: " : "").append(s.kind()).append(' ')
                    .append(s.items().stream().map(ItemPath::toString).collect(Collectors.joining(", "))).append(" - ")
                    .append(s.ref()).append(", since ").append(s.since()).append(" (").append(age(Duration.between(s.since(), now)))
                    .append(')');
            if (!next) {
                b.append(": held: ").append(queue.halted() != null ? "the queue is halted"
                        : !waiting.isEmpty() && !s.kind().returnsTo() ? "a question waits (" + waiting + ")"
                        : d.next() != null ? "one start a pass, behind " + d.next().ref() : "nothing to start before it");
            }
            b.append('\n');
        }
        b.append("\n## Said\n");
        if (d.said().isEmpty()) {
            b.append("nothing\n");
        }
        d.said().forEach(s -> b.append(bullet(s)));
        b.append("\n## Questions waiting\n");
        if (d.questionsWaiting().isEmpty()) {
            b.append("none\n");
        }
        for (ItemPath p : d.questionsWaiting()) {
            ItemFacts f = items.get(p);
            if (f == null || f.itemMovedAt() == null) {
                throw new IllegalArgumentException(p + " waits on a question, and no time it last changed was given");
            }
            b.append("- ").append(p).append(", unanswered, last changed ").append(f.itemMovedAt()).append(" (")
                    .append(age(Duration.between(f.itemMovedAt(), now))).append("): every start but an answer's waits\n");
        }
        return b.toString();
    }

    /** An age as days and hours from a day on, else hours and minutes: {@code 1d03h}, {@code 2h05m}. */
    public static String age(Duration age) {
        String sign = age.isNegative() ? "-" : "";
        Duration a = age.abs();
        return a.toDays() > 0 ? sign + a.toDays() + "d" + two(a.toHoursPart()) + "h"
                : sign + a.toHours() + "h" + two(a.toMinutesPart()) + "m";
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }

    /**
     * A said line as a bullet of one line - {@code - [WHAT] its words} - its whitespace, a parser's message across lines
     * among it, run together: a reader's list, the digest's or the watch log's, stays a list.
     */
    public static String bullet(Said said) {
        return "- [" + said.what() + "] " + said.line().replaceAll("\\s+", " ").strip() + "\n";
    }

    /** A said line's identity across passes: what is said, of what, and its words. */
    public static String key(Said said) {
        return said.what() + " " + said.subject() + " " + said.line();
    }
}
