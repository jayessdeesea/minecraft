package io.github.jayessdeesea.minecraft.objectives;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * {@code landing state --json}'s line read as a {@link Queue}: version 1 only, every field of the form present - null
 * where there is none - and each of its kind; an entry's state one of the six. Anything else throws
 * {@link IllegalArgumentException} naming it: the dispatcher never acts on a queue it read in part.
 */
public final class QueueCodec {

    public static final int VERSION = 1;
    private static final List<String> QUEUE = List.of("version", "at", "main", "halted", "entries");
    private static final List<String> ENTRY = List.of("id", "submitted", "state", "reason", "detail", "named", "culprit",
            "candidate", "builtOn", "items");
    private static final List<String> CHARGE = List.of("batch", "candidate", "failing", "reproduce");
    /** A commit, as a brief names it and a ref is made on it: 40 hex digits. */
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");
    /** An entry's or a batch's id, as landing stamps it ({@code StampedId}): a key's last part, so never a path. */
    private static final Pattern ID = Pattern.compile("\\d{8}T\\d{6}Z-[0-9a-f]{8}");

    private final JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    public Queue read(String text) {
        JsonNode root;
        try {
            root = json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("the queue's state is not JSON: " + e.getOriginalMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("the queue's state is not a JSON object: '" + text + "'");
        }
        only(root, QUEUE, "the queue");
        JsonNode version = field(root, "version", "the queue");
        if (!version.isInt() || version.intValue() != VERSION) {
            throw new IllegalArgumentException("the queue's state is version " + version + ", not " + VERSION);
        }
        List<Queue.Entry> entries = new ArrayList<>();
        for (JsonNode entry : array(root, "entries", "the queue")) {
            entries.add(entry(entry));
        }
        return new Queue(instant(root, "at", "the queue"), formed(text(root, "main", "the queue"), SHA, "the queue's main"),
                textOrNull(root, "halted", "the queue"), entries);
    }

    /** {@code value}, or none, when of its form; else loud. */
    private static String formed(String value, Pattern form, String what) {
        if (value != null && !form.matcher(value).matches()) {
            throw new IllegalArgumentException(what + " '" + value + "' is not of its form " + form.pattern());
        }
        return value;
    }

    private Queue.Entry entry(JsonNode node) {
        if (!node.isObject()) {
            throw new IllegalArgumentException("an entry that isn't an object: " + node);
        }
        String id = formed(text(node, "id", "an entry"), ID, "an entry's id");
        String of = "entry " + id;
        only(node, ENTRY, of);
        String word = text(node, "state", of);
        EntryState state = Arrays.stream(EntryState.values()).filter(s -> s.name().equals(word)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(of + ": state " + word + " is none of "
                        + Arrays.toString(EntryState.values())));
        JsonNode culprit = field(node, "culprit", of);
        return new Queue.Entry(id, instant(node, "submitted", of), state, textOrNull(node, "reason", of),
                textOrNull(node, "detail", of), texts(node, "named", of), culprit.isNull() ? null : charge(culprit, of),
                formed(textOrNull(node, "candidate", of), SHA, of + "'s candidate"),
                formed(textOrNull(node, "builtOn", of), SHA, of + "'s builtOn"), texts(node, "items", of));
    }

    private Queue.Charge charge(JsonNode node, String of) {
        String culprit = of + "'s culprit";
        if (!node.isObject()) {
            throw new IllegalArgumentException(culprit + " isn't an object: " + node);
        }
        only(node, CHARGE, culprit);
        return new Queue.Charge(formed(text(node, "batch", culprit), ID, culprit + "'s batch"),
                formed(text(node, "candidate", culprit), SHA, culprit + "'s candidate"),
                texts(node, "failing", culprit), textOrNull(node, "reproduce", culprit));
    }

    /** A field the form doesn't have is refused as a missing one is: another form is another version. */
    private static void only(JsonNode node, List<String> fields, String of) {
        List<String> unknown = node.properties().stream().map(Map.Entry::getKey).filter(k -> !fields.contains(k)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(of + " has fields the form doesn't: " + unknown);
        }
    }

    private static JsonNode field(JsonNode node, String name, String of) {
        JsonNode value = node.get(name);
        if (value == null) {
            throw new IllegalArgumentException(of + " has no field " + name);
        }
        return value;
    }

    private static String text(JsonNode node, String name, String of) {
        String value = textOrNull(node, name, of);
        if (value == null) {
            throw new IllegalArgumentException(of + "'s " + name + " is null");
        }
        return value;
    }

    private static String textOrNull(JsonNode node, String name, String of) {
        JsonNode value = field(node, name, of);
        if (value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(of + "'s " + name + " isn't text: " + value);
        }
        return value.textValue();
    }

    private static Instant instant(JsonNode node, String name, String of) {
        String value = text(node, name, of);
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(of + "'s " + name + " isn't an instant: " + value, e);
        }
    }

    private static JsonNode array(JsonNode node, String name, String of) {
        JsonNode value = field(node, name, of);
        if (!value.isArray()) {
            throw new IllegalArgumentException(of + "'s " + name + " isn't a list: " + value);
        }
        return value;
    }

    private static List<String> texts(JsonNode node, String name, String of) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array(node, name, of)) {
            if (!value.isTextual()) {
                throw new IllegalArgumentException(of + "'s " + name + " holds what isn't text: " + value);
            }
            values.add(value.textValue());
        }
        return values;
    }
}
