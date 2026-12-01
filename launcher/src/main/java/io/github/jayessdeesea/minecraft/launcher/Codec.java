package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The launcher's JSON, both ways: its state files - the ledger's lines, findings.json, pass.json - with times as
 * {@link Instant#toString} writes them, and what the garrison, the store and Claude Code's transcripts say. A ledger
 * line is read only if writing what was read gives the line back: a half-written or hand-made line is named, never read
 * as something near it. What is malformed throws {@link IllegalArgumentException} naming it.
 */
public final class Codec {

    /** How the store writes a {@code DateTime64(3, 'UTC')} in JSON, and how its parameters take one. */
    private static final DateTimeFormatter STORE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final List<String> COLUMNS = List.of("f_unit", "f_cause", "n", "first_ts", "last_ts", "evidence");

    private final JsonMapper json;
    private final ObjectWriter ledgerWriter;
    private final ObjectReader ledgerReader;
    private final ObjectWriter pretty;

    public Codec() {
        SimpleModule time = new SimpleModule("instants")
                .addSerializer(Instant.class, ToStringSerializer.instance)
                .addDeserializer(Instant.class, new InstantText());
        this.json = JsonMapper.builder().addModule(time)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();
        this.ledgerWriter = json.writerFor(SessionRecord.class);
        this.ledgerReader = json.readerFor(SessionRecord.class);
        this.pretty = json.writer().with(SerializationFeature.INDENT_OUTPUT);
    }

    /** The record's line, with no line ending: JSON escapes any newline in its text. */
    public String line(SessionRecord record) {
        try {
            return ledgerWriter.writeValueAsString(record);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("a " + record.getClass().getSimpleName() + " not written as JSON", e);
        }
    }

    public SessionRecord session(String line) {
        SessionRecord record;
        try {
            record = ledgerReader.readValue(line);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("not a ledger line: '" + line + "': " + e.getOriginalMessage(), e);
        }
        if (record == null || !line(record).equals(line)) {
            throw new IllegalArgumentException("not a ledger line in the form this codec writes: '" + line + "'");
        }
        return record;
    }

    public String findings(List<Finding> findings) {
        return write(findings);
    }

    public List<Finding> findings(String text) {
        return read(text, new TypeReference<>() { }, "findings");
    }

    public String pass(PassRecord pass) {
        return write(pass);
    }

    public PassRecord pass(String text) {
        return read(text, new TypeReference<>() { }, "a pass");
    }

    /** An assertion's answer, a JSONEachRow line a row in the six columns. */
    public List<Row> rows(String body) {
        List<Row> rows = new ArrayList<>();
        for (String line : body.split("\n")) {
            if (!line.isBlank()) {
                rows.add(row(line.strip()));
            }
        }
        return rows;
    }

    private Row row(String line) {
        JsonNode node = tree(line, "a finding's row");
        if (!node.isObject() || COLUMNS.stream().anyMatch(c -> !node.has(c)) || node.size() != COLUMNS.size()) {
            throw new IllegalArgumentException("not a finding's six columns " + COLUMNS + ": '" + line + "'");
        }
        Map<String, List<String>> evidence = new LinkedHashMap<>();
        JsonNode said = node.get("evidence");
        if (!said.isObject()) {
            throw new IllegalArgumentException("a row's evidence isn't a map: '" + line + "'");
        }
        for (Map.Entry<String, JsonNode> entry : said.properties()) {
            if (!entry.getValue().isArray()) {
                throw new IllegalArgumentException("a row's evidence " + entry.getKey() + " isn't a list: '" + line + "'");
            }
            List<String> values = new ArrayList<>();
            entry.getValue().forEach(v -> values.add(v.asText()));
            evidence.put(entry.getKey(), List.copyOf(values));
        }
        return new Row(text(node, "f_unit", line), text(node, "f_cause", line), count(node.get("n")).orElseThrow(
                () -> new IllegalArgumentException("a row's n isn't a count: '" + line + "'")),
                storeInstant(text(node, "first_ts", line), line), storeInstant(text(node, "last_ts", line), line), Map.copyOf(evidence), line);
    }

    /** The control's count of status rows - a number, or the string ClickHouse quotes a UInt64 as - if it gave one. */
    public Optional<Long> statusRows(String body) {
        String first = body.strip().lines().findFirst().orElse("");
        try {
            JsonNode node = json.readTree(first);
            return node != null && node.isObject() ? count(node.get("status_rows")) : Optional.empty();
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    /** The soldiers {@code GET /status} lists, over its squads. */
    public int soldiers(String status) {
        JsonNode squads = tree(status, "the garrison's status").path("squads");
        if (!squads.isArray()) {
            throw new IllegalArgumentException("a status with no squads: '" + abbreviated(status) + "'");
        }
        int soldiers = 0;
        for (JsonNode squad : squads) {
            JsonNode listed = squad.path("soldiers");
            if (!listed.isArray()) {
                throw new IllegalArgumentException("a squad with no soldiers list: '" + abbreviated(status) + "'");
            }
            soldiers += listed.size();
        }
        return soldiers;
    }

    /**
     * The assistant turns of a Claude Code transcript, a JSON object a line: each entry's message id and its usage's
     * input, cache read, cache write and output, in the order written. Other lines, and API errors, are passed over. A
     * last line with no line ending that isn't JSON is one still being written, and passed over; any other line that
     * isn't JSON, or a turn without its id or a count, is named: the format is Claude Code's, and a reading of it that
     * drifted stops agents.
     */
    public List<Turn> turns(String text) {
        List<Turn> turns = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty()) {
                continue;
            }
            JsonNode node;
            try {
                node = json.readTree(line);
            } catch (JsonProcessingException e) {
                if (i == lines.length - 1) {
                    continue;
                }
                throw new IllegalArgumentException("a transcript's line " + (i + 1) + " isn't JSON: " + e.getOriginalMessage(), e);
            }
            if (node != null && node.path("type").asText().equals("assistant") && !apiError(node)) {
                turns.add(turn(node.path("message"), i + 1));
            }
        }
        return turns;
    }

    /**
     * An API error Claude Code writes as an assistant entry of its own - model {@code <synthetic>}, a fresh id, counts
     * 0 - which no model spent: read as the last entry, it would put a transcript's spend at nothing.
     */
    private static boolean apiError(JsonNode entry) {
        return entry.path("isApiErrorMessage").asBoolean(false) || entry.path("message").path("model").asText().equals("<synthetic>");
    }

    private static Turn turn(JsonNode message, int line) {
        JsonNode id = message.path("id");
        JsonNode usage = message.path("usage");
        if (!id.isTextual() || !usage.isObject()) {
            throw new IllegalArgumentException("a transcript's turn at line " + line + " has no message id or usage");
        }
        return new Turn(id.asText(), usage(usage, "input_tokens", line), usage(usage, "cache_read_input_tokens", line),
                usage(usage, "cache_creation_input_tokens", line), usage(usage, "output_tokens", line));
    }

    private static long usage(JsonNode usage, String field, int line) {
        return count(usage.get(field)).orElseThrow(
                () -> new IllegalArgumentException("a transcript's turn at line " + line + " has no count " + field));
    }

    /** A time as the store's parameters take it: {@code 2026-11-29 10:00:00.000}, UTC. */
    public static String storeTime(Instant at) {
        return STORE_TIME.format(LocalDateTime.ofInstant(at, ZoneOffset.UTC));
    }

    private static Instant storeInstant(String text, String line) {
        try {
            return LocalDateTime.parse(text, STORE_TIME).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("a row's time isn't the store's: '" + text + "' in '" + line + "'", e);
        }
    }

    private static String text(JsonNode node, String field, String line) {
        JsonNode value = node.get(field);
        if (!value.isTextual()) {
            throw new IllegalArgumentException("a row's " + field + " isn't text: '" + line + "'");
        }
        return value.asText();
    }

    private static Optional<Long> count(JsonNode node) {
        if (node == null) {
            return Optional.empty();
        }
        if (node.isIntegralNumber() && node.canConvertToLong() && node.asLong() >= 0) {
            return Optional.of(node.asLong());
        }
        if (node.isTextual() && node.asText().matches("[0-9]{1,18}")) {
            return Optional.of(Long.parseLong(node.asText()));
        }
        return Optional.empty();
    }

    private JsonNode tree(String text, String what) {
        try {
            JsonNode node = json.readTree(text);
            if (node == null || node.isMissingNode()) {
                throw new IllegalArgumentException("not " + what + ": empty");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("not " + what + ": '" + abbreviated(text) + "': " + e.getOriginalMessage(), e);
        }
    }

    private String write(Object value) {
        try {
            return pretty.writeValueAsString(value) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("not written as JSON: " + value, e);
        }
    }

    private <T> T read(String text, TypeReference<T> type, String what) {
        try {
            T value = json.readValue(text, type);
            if (value == null) {
                throw new IllegalArgumentException("not " + what + ": null");
            }
            return value;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("not " + what + ": " + e.getOriginalMessage(), e);
        }
    }

    private static String abbreviated(String text) {
        return text.length() <= 300 ? text : text.substring(0, 300);
    }

    /** An instant from a JSON string only; whether it was written as this codec writes it is the read-back's to say. */
    private static final class InstantText extends JsonDeserializer<Instant> {
        @Override
        public Instant deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.currentToken() != JsonToken.VALUE_STRING) {
                return (Instant) context.handleUnexpectedToken(Instant.class, parser);
            }
            try {
                return Instant.parse(parser.getText());
            } catch (DateTimeParseException e) {
                return (Instant) context.handleWeirdStringValue(Instant.class, parser.getText(), "not an ISO 8601 instant");
            }
        }
    }
}
