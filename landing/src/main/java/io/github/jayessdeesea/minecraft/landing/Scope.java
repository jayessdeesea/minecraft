package io.github.jayessdeesea.minecraft.landing;

/** What a probe of a candidate runs: the whole suite, the named test classes only, or the build with no tests. */
public enum Scope {
    WHOLE,
    /** The test classes the probe names, fully qualified; at least one. */
    TESTS,
    BUILD
}
