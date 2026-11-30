package io.github.jayessdeesea.minecraft.launcher;

/**
 * What a finding is of: the assertion or probe that found it, its unit and its cause, as the store or the probe gave
 * them. One fingerprint is one finding however often it is seen.
 */
public record Fingerprint(String assertion, String unit, String cause) {

    /** The {@code assertion} of a query the store refused, its {@code unit} the query's name. */
    public static final String REFUSED = "assertion";

    /** A query the store refused: found again while it is refused. */
    public static Fingerprint refused(String query) {
        return new Fingerprint(REFUSED, query, "refused");
    }

    /** The query whose answer shows whether this is still found: its assertion's, or the query refused. */
    public String query() {
        return REFUSED.equals(assertion) ? unit : assertion;
    }

    /** How the brief names it. */
    public String said() {
        return assertion + " | " + unit + " | " + cause;
    }
}
