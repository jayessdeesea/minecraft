package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code landing state --json}'s form read back, version 1 (landing's {@code QueueView}, its lines as
 * {@code StateViewTest} pins them): every field there, null where there is none; loud on any other version, a state not
 * one of the six, a field missing or one not of the form.
 */
class QueueCodecTest {

    private static final String Z39 = "000000000000000000000000000000000000000";
    private static final String C40 = "0".repeat(37) + "101";

    /** {@code StateViewTest.theJsonForm}'s line, character for character. */
    private static final String FORM = "{\"version\":1,\"at\":\"2026-11-26T12:00:00Z\",\"main\":\"" + Z39 + "1\",\"halted\":null,"
            + "\"entries\":[{\"id\":\"20261126T120001Z-00000001\",\"submitted\":\"2026-11-26T12:00:01Z\","
            + "\"state\":\"QUEUED\",\"reason\":null,\"detail\":null,\"named\":[],\"culprit\":null,\"candidate\":null,"
            + "\"builtOn\":null,\"items\":[\"backlog/a.md\"]}]}";

    /** A failed culprit, its charge as {@code StateViewTest.theJsonForm} pins the start of it. */
    private static final String CHARGED = "{\"version\":1,\"at\":\"2026-11-26T14:00:00Z\",\"main\":\"" + Z39 + "1\","
            + "\"halted\":\"halt \\u2713\",\"entries\":[{\"id\":\"20261126T120001Z-00000001\","
            + "\"submitted\":\"2026-11-26T12:00:01Z\",\"state\":\"FAILED\",\"reason\":\"BUILD_FAILED\","
            + "\"detail\":\"caf\\u00E9 \\u2014 \\u03C0\",\"named\":[],\"culprit\":{\"batch\":\"20261126T130001Z-00000001\","
            + "\"candidate\":\"" + C40 + "\",\"failing\":[\"FooTest\"],\"reproduce\":\"git checkout " + C40
            + " && VERIFY_SCOPE=build sh tools/ops/verify.sh\"},\"candidate\":\"" + C40 + "\",\"builtOn\":\"" + Z39 + "1\","
            + "\"items\":[\"backlog/b.md\",\"backlog/a.md\"]}]}";

    private final QueueCodec codec = new QueueCodec();

    @Test
    void theFormAsLandingWritesIt() {
        Queue q = codec.read(FORM);
        assertEquals(new Queue(Instant.parse("2026-11-26T12:00:00Z"), Z39 + "1", null, List.of(new Queue.Entry(
                "20261126T120001Z-00000001", Instant.parse("2026-11-26T12:00:01Z"), EntryState.QUEUED, null, null,
                List.of(), null, null, null, List.of("backlog/a.md")))), q);
    }

    @Test
    void aChargedFailureWithItsHaltAndEscapes() {
        Queue q = codec.read(CHARGED);
        assertEquals("halt \u2713", q.halted());
        Queue.Entry e = q.entries().getFirst();
        assertEquals(EntryState.FAILED, e.state());
        assertEquals("BUILD_FAILED", e.reason());
        assertEquals("caf\u00e9 \u2014 \u03c0", e.detail());
        assertEquals(new Queue.Charge("20261126T130001Z-00000001", C40, List.of("FooTest"),
                "git checkout " + C40 + " && VERIFY_SCOPE=build sh tools/ops/verify.sh"), e.culprit());
        assertEquals(C40, e.candidate());
        assertEquals(Z39 + "1", e.builtOn());
        assertEquals(List.of("backlog/b.md", "backlog/a.md"), e.items());
    }

    @ParameterizedTest
    @ValueSource(strings = {"QUEUED", "VERIFYING", "LANDED", "FAILED", "BOUNCED", "WITHDRAWN"})
    void everyStateWord(String word) {
        assertEquals(EntryState.valueOf(word), codec.read(FORM.replace("\"QUEUED\"", "\"" + word + "\"")).entries()
                .getFirst().state());
    }

    @Test
    void anEmptyQueue() {
        String empty = "{\"version\":1,\"at\":\"2026-11-26T12:00:00Z\",\"main\":\"" + Z39 + "1\",\"halted\":null,\"entries\":[]}";
        assertEquals(List.of(), codec.read(empty).entries());
    }

    @Test
    void anotherVersionIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> codec.read(FORM.replace("\"version\":1", "\"version\":2")));
        assertTrue(e.getMessage().contains("version"), e.getMessage());
    }

    @Test
    void anUnknownStateIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM.replace("\"QUEUED\"", "\"PAUSED\"")));
    }

    /** Each field of the form, taken out, is named as missing. */
    @ParameterizedTest
    @ValueSource(strings = {"\"version\":1,", "\"halted\":null,", "\"main\":\"" + Z39 + "1\",", "\"reason\":null,",
            "\"detail\":null,", "\"named\":[],", "\"culprit\":null,", "\"candidate\":null,", "\"builtOn\":null,",
            "\"submitted\":\"2026-11-26T12:00:01Z\","})
    void aMissingFieldIsRefused(String field) {
        String without = FORM.replace(field, "");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> codec.read(without), without);
        String name = field.substring(1, field.indexOf('"', 1));
        assertTrue(e.getMessage().contains(name), e.getMessage());
    }

    /** A field the form doesn't have is refused as a missing one is: another form is another version. */
    @Test
    void anUnknownFieldIsRefused() {
        IllegalArgumentException top = assertThrows(IllegalArgumentException.class,
                () -> codec.read(FORM.replace("\"halted\":null,", "\"halted\":null,\"paused\":true,")));
        assertTrue(top.getMessage().contains("paused"), top.getMessage());
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM.replace("\"named\":[],", "\"named\":[],\"x\":1,")));
        assertThrows(IllegalArgumentException.class, () -> codec.read(CHARGED.replace("\"failing\":", "\"y\":null,\"failing\":")));
    }

    @Test
    void aMissingChargeFieldIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> codec.read(CHARGED.replace("\"failing\":[\"FooTest\"],", "")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "[]", "{\"version\":1}"})
    void notTheFormIsRefused(String text) {
        assertThrows(IllegalArgumentException.class, () -> codec.read(text));
    }

    @Test
    void aFieldOfTheWrongKindIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM.replace("\"named\":[]", "\"named\":\"x\"")));
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM.replace("\"items\":[\"backlog/a.md\"]",
                "\"items\":[1]")));
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM.replace("2026-11-26T12:00:01Z", "yesterday")));
        assertThrows(IllegalArgumentException.class, () -> codec.read(FORM + " {}"));
    }

    /**
     * A commit the brief would name, or an id a ref would be keyed by, not of its form is loud: a 40-hex sha for main,
     * a candidate and builtOn; landing's id form for an entry and a batch.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "\"id\":\"20261126T120001Z-00000001\"|\"id\":\"e1\"",
            "\"id\":\"20261126T120001Z-00000001\"|\"id\":\"20261126T120001Z-00000001/../x\"",
            "\"batch\":\"20261126T130001Z-00000001\"|\"batch\":\"b-1\"",
            "\"candidate\":\"0000000000000000000000000000000000000101\",\"failing\"|\"candidate\":\"c0ffee\",\"failing\"",
            "},\"candidate\":\"0000000000000000000000000000000000000101\"|},\"candidate\":\"HEAD~1\"",
            "\"builtOn\":\"0000000000000000000000000000000000000001\"|\"builtOn\":\"main\"",
            "\"main\":\"0000000000000000000000000000000000000001\"|\"main\":\"--upload-pack=x\""})
    void aShaOrAnIdNotOfItsFormIsRefused(String swap) {
        String[] s = swap.split("\\|");
        assertTrue(CHARGED.contains(s[0]), s[0]);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> codec.read(CHARGED.replace(s[0], s[1])));
        assertTrue(e.getMessage().contains("form"), e.getMessage());
    }
}
