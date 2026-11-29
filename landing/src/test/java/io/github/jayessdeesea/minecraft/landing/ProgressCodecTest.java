package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code verify-progress.json} across a reinstall, both ways: a file an integrator from before batches wrote - its
 * {@code id}, no batch, no members - reads as a batch of one of that entry; and a file written now carries every field
 * that older reader needs, its {@code id} the member verified, beside the batch and its members.
 */
class ProgressCodecTest {

    /** A progress file as a jar from before batches wrote it. */
    private static final String OLD = "{\"id\":\"" + id(1).value() + "\",\"candidate\":\"" + sha(101).value() + "\","
            + "\"started\":\"2026-11-26T12:08:00Z\",\"at\":\"2026-11-26T12:30:55Z\",\"lastGrew\":\"2026-11-26T12:30:50Z\","
            + "\"logBytes\":4096,\"stallMillis\":600000,\"capMillis\":5400000,"
            + "\"maven\":{\"module\":\"bot\",\"index\":5,\"of\":7,\"classesDone\":61,\"classesFailing\":0}}";

    /** The fields the reader from before batches needs, each of them. */
    private static final List<String> OLD_READS = List.of("id", "candidate", "started", "at", "lastGrew", "logBytes",
            "stallMillis", "capMillis", "maven");

    @Test
    void anOldFileReadsAsABatchOfOneOfItsEntry() {
        VerifyProgress p = new WatchCodec().progress(OLD);
        assertEquals(Optional.empty(), p.batch());
        assertEquals(List.of(id(1)), p.members());
        assertEquals(sha(101), p.candidate());
        assertTrue(p.of(id(1)));
    }

    @Test
    void aNewFileCarriesWhatAnOldReaderNeeds() throws Exception {
        VerifyProgress p = new VerifyProgress(Optional.of(Fixtures.batchId(1)), List.of(id(1)), sha(101),
                T0.plus(Duration.ofMinutes(8)), T0.plus(Duration.ofMinutes(30)), T0.plus(Duration.ofMinutes(30)), 4096,
                Duration.ofMinutes(10), Duration.ofMinutes(90), new MavenProgress(Optional.of("bot"), 5, 7, 61, 0),
                Optional.empty());
        String text = new WatchCodec().write(p);
        JsonNode root = JsonMapper.builder().build().readTree(text);
        OLD_READS.forEach(field -> assertTrue(root.hasNonNull(field), field + " in " + text));
        assertEquals(id(1).value(), root.get("id").asText());
        assertEquals(p, new WatchCodec().progress(text));
    }
}
