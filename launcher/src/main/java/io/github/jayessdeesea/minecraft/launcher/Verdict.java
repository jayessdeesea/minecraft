package io.github.jayessdeesea.minecraft.launcher;

import java.util.List;
import java.util.Optional;

/**
 * What one pass decided: its kind, its line in the passes log, the brief it prints (a BRIEF's alone), the findings as
 * they now stand, the ledger records to append - in order, before anything else is written - and pass.json as it now
 * stands.
 */
public record Verdict(Kind kind, String line, Optional<String> brief, List<Finding> findings,
                      List<SessionRecord> append, PassRecord pass) {

    public enum Kind {
        /** Nothing found, and the control read live rows: proven quiet. */
        QUIET("quiet"),
        /** Nothing found, and the build too young to have shown rows or soldiers: the next pass decides. */
        UNPROVEN("young"),
        /** Found, every finding dug and not doubled since. */
        KNOWN("known"),
        /** A finding due, and the cap holding its session: counted, not marked dug. */
        HELD("held"),
        /** A session admitted for the due findings: the brief is printed, and this run is that session. */
        BRIEF("page");

        private final String word;

        Kind(String word) {
            this.word = word;
        }

        /** The kind's word in the passes log. */
        public String word() {
            return word;
        }
    }

    public Verdict {
        findings = List.copyOf(findings);
        append = List.copyOf(append);
    }
}
