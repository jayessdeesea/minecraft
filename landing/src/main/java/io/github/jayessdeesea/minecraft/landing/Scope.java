package io.github.jayessdeesea.minecraft.landing;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a probe of a candidate runs: the whole suite, the named test classes only, or the build with no tests. */
public enum Scope {
    WHOLE("whole"),
    /** The test classes the probe names, fully qualified; at least one. */
    TESTS("tests"),
    BUILD("build");

    private final String word;

    Scope(String word) {
        this.word = word;
    }

    /** The scope as {@code VERIFY_SCOPE} names it. */
    public String word() {
        return word;
    }

    /**
     * What {@code verify.sh} is told to run this scope - {@code VERIFY_SCOPE}, and for TESTS {@code VERIFY_TESTS}, the
     * classes comma-separated - in that order: the integrator's probe and a culprit's reproduce line alike.
     */
    public Map<String, String> environment(List<String> tests) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("VERIFY_SCOPE", word);
        if (this == TESTS) {
            env.put("VERIFY_TESTS", String.join(",", tests));
        }
        return env;
    }
}
