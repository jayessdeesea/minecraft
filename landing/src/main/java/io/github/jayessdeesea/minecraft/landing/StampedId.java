package io.github.jayessdeesea.minecraft.landing;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.HexFormat;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The form an entry's and a batch's ids share: {@code <UTC timestamp>-<8 random hex>}. The timestamp is ISO 8601's
 * basic form to the second ({@code 20261126T143005Z}), because a ref name may hold no colon; the hex is lower case. Ids
 * of the form sort as their timestamps do.
 */
final class StampedId {

    private static final Pattern FORM = Pattern.compile("(\\d{8}T\\d{6}Z)-[0-9a-f]{8}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC).withResolverStyle(ResolverStyle.STRICT);

    private StampedId() {
    }

    /** {@code value}, refused unless it is of the form; {@code what} names the id in the refusal. */
    static String check(String what, String value) {
        Objects.requireNonNull(value, what);
        Matcher form = FORM.matcher(value);
        if (!form.matches()) {
            throw new IllegalArgumentException("not " + what + " (<yyyyMMdd'T'HHmmss'Z'>-<8 hex>): '" + value + "'");
        }
        try {
            STAMP.parse(form.group(1));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("not a UTC time in " + what + " '" + value + "'", e);
        }
        return value;
    }

    /** A new id's text: the clock's second, in UTC, and eight hex from the random source. */
    static String next(Clock clock, RandomGenerator random) {
        return STAMP.format(clock.instant()) + "-" + HexFormat.of().toHexDigits(random.nextInt());
    }

    /** The time in an id of the form. */
    static Instant stamp(String value) {
        return Instant.from(STAMP.parse(value.substring(0, value.indexOf('-'))));
    }
}
