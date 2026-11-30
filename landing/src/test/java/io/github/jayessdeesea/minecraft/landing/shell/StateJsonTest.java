package io.github.jayessdeesea.minecraft.landing.shell;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code landing state --json [<id>]} through the shell (backlog/objective-lifecycle.md, 3b): each entry's
 * {@code Backlog-Item} values read from {@code refs/queue/<id>} while it is queued, from main's commit once landed, from
 * its settle record once failed, bounced or withdrawn - the record written with them before the refs go; the journal
 * read without the lock, a half-written last line not read; stdout JSON only, an error on stderr and 6.
 */
@Tag("slow")
class StateJsonTest {

    @TempDir
    Path dir;

    private final ObjectMapper json = new ObjectMapper();

    private static final String TWO_ITEMS = "A edits x\n\nBacklog-Item: backlog/b.md\nBacklog-Item: backlog/a.md";

    /** What one {@code state --json} said on each stream, and its exit. */
    private record Said(int exit, String out, String err) {
    }

    private static Said state(ScratchRepo s, String... rest) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<String> args = new ArrayList<>(List.of("state", "--json"));
        args.addAll(List.of(rest));
        int exit = new Landing(s.config(), s.tool(), s.clock, s.random, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), s.a, s.clock::advance, s.steps, Poke.NONE,
                java.util.Optional.empty(), java.util.Optional.empty()).run(args.toArray(String[]::new));
        return new Said(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private JsonNode view(ScratchRepo s, String... rest) {
        Said said = state(s, rest);
        assertEquals(0, said.exit(), said.out() + said.err() + s.printed());
        assertEquals("", said.err());
        try {
            return json.readTree(said.out());
        } catch (IOException e) {
            throw new UncheckedIOException("not JSON: " + said.out(), e);
        }
    }

    private static JsonNode entry(JsonNode view, String id) {
        for (JsonNode e : view.get("entries")) {
            if (e.get("id").asText().equals(id)) {
                return e;
            }
        }
        return fail("no entry " + id + " in " + view);
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(n -> texts.add(n.asText()));
        return texts;
    }

    private static String journalText(ScratchRepo s) {
        try {
            return Files.readString(s.state.resolve("journal.jsonl"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** V1, V15: queued, its items its request's trailers, in their order; the view's head is main and no halt. */
    @Test
    void aQueuedEntrysItemsAreItsRequestsInOrder() {
        ScratchRepo s = new ScratchRepo(dir, 701);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(5, s.queue(s.a, TWO_ITEMS), s.printed());
        String id = s.lastQueued();
        JsonNode view = view(s);
        assertEquals(1, view.get("version").asInt());
        assertEquals(s.init.value(), view.get("main").asText());
        assertTrue(view.get("halted").isNull(), view.toString());
        JsonNode e = entry(view, id);
        assertEquals("QUEUED", e.get("state").asText());
        assertEquals(EntryId.parse(id).submitted().toString(), e.get("submitted").asText());
        assertEquals(List.of("backlog/b.md", "backlog/a.md"), texts(e.get("items")));
        assertTrue(e.get("culprit").isNull() && e.get("candidate").isNull() && e.get("builtOn").isNull(), e.toString());
    }

    /** V3: landed, its items read from main's commit, its candidate that commit, built on the main it was stacked on. */
    @Test
    void aLandedEntrysItemsAreMainsCommits() {
        ScratchRepo s = new ScratchRepo(dir, 702);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, TWO_ITEMS, s.inline()), s.printed());
        String id = s.lastQueued();
        JsonNode e = entry(view(s, id), id);
        assertEquals("LANDED", e.get("state").asText());
        assertEquals(s.mainTip().value(), e.get("candidate").asText());
        assertEquals(s.init.value(), e.get("builtOn").asText());
        assertEquals(List.of("backlog/b.md", "backlog/a.md"), texts(e.get("items")));
    }

    /** V5 through the shell: charged alone, red naming no class; its items kept in its Failed, written before its refs went. */
    @Test
    void aChargedEntryKeepsItsItemsInItsFailed() {
        ScratchRepo s = new ScratchRepo(dir, 703);
        s.write(s.a.resolve("fail"), "\n");
        s.git(s.a).ok("add", "fail");
        assertEquals(1, s.land(s.a, TWO_ITEMS, s.inline()), s.printed());
        String id = s.lastQueued();
        assertTrue(s.requestRefs().isEmpty(), s.requestRefs().toString());
        assertTrue(journalText(s).contains(",\"items\":[\"backlog/b.md\",\"backlog/a.md\"]}"), journalText(s));
        JsonNode e = entry(view(s), id);
        assertEquals("FAILED", e.get("state").asText());
        assertEquals("BUILD_FAILED", e.get("reason").asText());
        assertEquals(List.of("backlog/b.md", "backlog/a.md"), texts(e.get("items")));
        JsonNode culprit = e.get("culprit");
        assertEquals(e.get("candidate").asText(), culprit.get("candidate").asText());
        assertEquals(List.of(), texts(culprit.get("failing")));
        assertTrue(culprit.get("reproduce").asText().startsWith("git checkout " + e.get("candidate").asText() + " && "
                + "VERIFY_SCOPE=build "), culprit.toString());
    }

    /** V8 through the shell: a malformed request bounces naming no item, though its message carries one. */
    @Test
    void aMalformedRequestBouncesWithNoItems() {
        ScratchRepo s = new ScratchRepo(dir, 704);
        String id = "20261126T120000Z-0000aaa1";
        io.github.jayessdeesea.minecraft.landing.Sha other = io.github.jayessdeesea.minecraft.landing.Sha.parse(
                s.git(s.a).run(List.of("commit-tree", s.git(s.a).tree(s.init).value(), "-p", s.init.value(), "-m",
                        "another parent")).line());
        s.rawRequest(id, List.of(s.init, other), "Backlog-Item: backlog/a.md\nLanding-Id: " + id + "\nLanding-Source: "
                + s.init);
        assertEquals(0, s.integrate(), s.printed());
        JsonNode e = entry(view(s), id);
        assertEquals("BOUNCED", e.get("state").asText());
        assertEquals("MALFORMED", e.get("reason").asText());
        assertEquals(List.of(), texts(e.get("items")));
        assertFalse(journalText(s).contains("\"items\""), journalText(s));
    }

    /** V9 through the shell: withdrawn, its items kept in its Withdrawn. */
    @Test
    void aWithdrawnEntryKeepsItsItems() {
        ScratchRepo s = new ScratchRepo(dir, 705);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(5, s.queue(s.a, TWO_ITEMS), s.printed());
        String id = s.lastQueued();
        assertEquals(0, s.run(s.a, Poke.NONE, "withdraw", id), s.printed());
        assertEquals(0, s.integrate(), s.printed());
        JsonNode e = entry(view(s), id);
        assertEquals("WITHDRAWN", e.get("state").asText());
        assertEquals(List.of("backlog/b.md", "backlog/a.md"), texts(e.get("items")));
    }

    /** Read without the lock, as {@code state <id>} is: a half-written last line is no record, and is not read. */
    @Test
    void aHalfWrittenLastLineIsNotRead() throws IOException {
        ScratchRepo s = new ScratchRepo(dir, 706);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(5, s.queue(s.a, TWO_ITEMS), s.printed());
        String id = s.lastQueued();
        Files.writeString(s.state.resolve("journal.jsonl"), "{\"type\":\"Failed\",\"run\":\"00", StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);
        assertEquals("QUEUED", entry(view(s), id).get("state").asText());
    }

    /** Stdout is JSON only: a journal that does not read is said on stderr, and is 6. */
    @Test
    void anErrorIsSaidOnStderrAndIsSix() throws IOException {
        ScratchRepo s = new ScratchRepo(dir, 707);
        Files.writeString(s.state.resolve("journal.jsonl"), "not a record\n", StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);
        Said said = state(s);
        assertEquals(6, said.exit(), said.out() + said.err());
        assertEquals("", said.out());
        assertTrue(said.err().contains("not a journal record"), said.err());
    }

    /** More than one argument after {@code --json} is usage, said on stderr. */
    @Test
    void twoIdsAreUsage() {
        ScratchRepo s = new ScratchRepo(dir, 708);
        Said said = state(s, "20261126T120000Z-0000aaa1", "20261126T120000Z-0000aaa2");
        assertEquals(2, said.exit(), said.out() + said.err());
        assertEquals("", said.out());
    }
}
