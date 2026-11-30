package io.github.jayessdeesea.minecraft.launcher;

/**
 * What a finding is of: the assertion or probe that found it, its unit and its cause, as the store or the probe gave
 * them. One fingerprint is one finding however often it is seen.
 */
public record Fingerprint(String assertion, String unit, String cause) {

    /** How the brief names it. */
    public String said() {
        return assertion + " | " + unit + " | " + cause;
    }
}
