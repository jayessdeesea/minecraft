package io.github.jayessdeesea.minecraft.objectives;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An item's text read as the dispatcher needs it (backlog/README.md, "Item format"). The front matter is the lines after
 * a first line {@code ---} up to the next, as {@code commit.sh} bounds it, read as YAML with a key given twice refused;
 * of it only {@code status:} and {@code stream:}, each a scalar. Under the level-two heading {@code Questions}, each item
 * of every ordered list is a {@link Question}: numbered from its list's start, its {@code returns-to:} the one stage it
 * names, answered when text other than empty quotes follows its last {@code answer:}, backticked or not. It never throws: an item it can't
 * read has no status and says why, and nothing else of it is judged.
 */
public final class ItemReader {

    private static final String FENCE = "---";
    private static final Pattern RETURNS_TO = Pattern.compile("returns-to:\\s*(triage|design|build)\\b(?!\\s*\\|)");
    private static final String ANSWER = "answer:";
    /** What after {@code answer:} is no answer: nothing, or empty quotes. */
    private static final List<String> EMPTY = List.of("", "\"\"", "''");

    private final YAMLMapper yaml = YAMLMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private final Parser markdown = Parser.builder().build();

    public ItemView read(ItemPath path, String text) {
        List<String> lines = List.of(text.replace("\r", "").split("\n", -1));
        int close = lines.isEmpty() || !lines.getFirst().equals(FENCE) ? -1 : lines.subList(1, lines.size()).indexOf(FENCE);
        if (close < 0) {
            return ItemView.unreadable(path, "no front matter: a first line --- and a closing ---");
        }
        JsonNode front;
        try {
            front = yaml.readTree(String.join("\n", lines.subList(1, close + 1)));
        } catch (JsonProcessingException e) {
            return ItemView.unreadable(path, "its front matter isn't YAML: " + e.getOriginalMessage());
        }
        if (front == null || !front.isObject()) {
            return ItemView.unreadable(path, "its front matter isn't a map of keys");
        }
        Optional<String> word;
        Optional<String> stream;
        try {
            word = scalar(front, "status");
            stream = scalar(front, "stream");
        } catch (IllegalArgumentException e) {
            return ItemView.unreadable(path, e.getMessage());
        }
        Optional<Status> status = word.flatMap(Status::of);
        if (status.isEmpty()) {
            return ItemView.unreadable(path, word.map(w -> "status: " + w + " is none of the lifecycle's")
                    .orElse("no status:"));
        }
        String body = String.join("\n", lines.subList(close + 2, lines.size()));
        return new ItemView(path, status.get(), stream.orElse(null), questions(markdown.parse(body)), null);
    }

    /** A key's value as text, none when absent or null; a list or a map is no scalar. */
    private static Optional<String> scalar(JsonNode front, String key) {
        JsonNode value = front.get(key);
        if (value == null || value.isNull()) {
            return Optional.empty();
        }
        if (!value.isValueNode()) {
            throw new IllegalArgumentException(key + ": is a list or a map, not one word");
        }
        String text = value.asText().strip();
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    private static List<Question> questions(Node document) {
        List<Question> questions = new ArrayList<>();
        boolean under = false;
        for (Node node = document.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof Heading heading && heading.getLevel() <= 2) {
                under = heading.getLevel() == 2 && text(heading).strip().equals("Questions");
            } else if (under && node instanceof OrderedList list) {
                questions(list, questions);
            }
        }
        return questions;
    }

    /** A list's items as Questions, numbered from its start: prose between two questions makes a second list. */
    private static void questions(OrderedList list, List<Question> questions) {
        int n = list.getMarkerStartNumber() == null ? 1 : list.getMarkerStartNumber();
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (item instanceof ListItem) {
                String said = text(item);
                Matcher stage = RETURNS_TO.matcher(said);
                ReturnsTo returnsTo = !stage.find() ? null : switch (stage.group(1)) {
                    case "triage" -> ReturnsTo.TRIAGE;
                    case "design" -> ReturnsTo.DESIGN;
                    case "build" -> ReturnsTo.BUILD;
                    default -> throw new IllegalStateException("returns-to: " + stage.group(1) + " past its pattern");
                };
                int answer = said.lastIndexOf(ANSWER);
                String given = answer < 0 ? "" : said.substring(answer + ANSWER.length()).strip();
                questions.add(new Question(n++, returnsTo, !EMPTY.contains(given)));
            }
        }
    }

    /** A node's text, code spans as their text and line breaks as spaces. */
    private static String text(Node node) {
        StringBuilder text = new StringBuilder();
        node.accept(new AbstractVisitor() {
            @Override
            public void visit(Text t) {
                text.append(t.getLiteral());
            }

            @Override
            public void visit(Code code) {
                text.append(code.getLiteral());
            }

            @Override
            public void visit(SoftLineBreak br) {
                text.append(' ');
            }

            @Override
            public void visit(HardLineBreak br) {
                text.append(' ');
            }
        });
        return text.toString();
    }
}
