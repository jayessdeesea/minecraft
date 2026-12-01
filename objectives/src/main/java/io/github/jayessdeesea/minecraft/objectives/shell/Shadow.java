package io.github.jayessdeesea.minecraft.objectives.shell;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.github.jayessdeesea.minecraft.objectives.Briefs;
import io.github.jayessdeesea.minecraft.objectives.Digest;
import io.github.jayessdeesea.minecraft.objectives.Dispatch;
import io.github.jayessdeesea.minecraft.objectives.Dispatcher;
import io.github.jayessdeesea.minecraft.objectives.ItemFacts;
import io.github.jayessdeesea.minecraft.objectives.ItemPath;
import io.github.jayessdeesea.minecraft.objectives.Said;
import io.github.jayessdeesea.minecraft.objectives.Setting;
import io.github.jayessdeesea.minecraft.objectives.Start;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A pass in shadow (backlog/objective-lifecycle.md, Question 6), under dispatch.lock: decide; make the ref for the next
 * start under refs/dispatch-shadow/ and write the brief it would have started to shadow/; rewrite digest.md whole; say
 * each said line not said last pass to the watch log as {@code [Dispatch]}, its key kept in said.json, so a line said
 * again after it stopped is said again; then one line of dispatch.log.
 */
final class Shadow {

    private static final DateTimeFormatter COMPACT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private static final TypeReference<List<String>> KEYS = new TypeReference<>() {
    };

    private final Places places;
    private final Gather gather;
    private final Refs refs;
    private final Setting setting;
    private final JsonMapper json = JsonMapper.builder().build();

    Shadow(Places places, Gather gather, Refs refs, Setting setting) {
        this.places = places;
        this.gather = gather;
        this.refs = refs;
        this.setting = setting;
    }

    void pass(Instant now) {
        Gathered g = gather.gather();
        Dispatch d = Dispatcher.decide(g.queue(), g.facts(), g.started(), now);
        Map<ItemPath, ItemFacts> facts = g.facts().stream().collect(Collectors.toMap(ItemFacts::path, Function.identity()));
        String brief = "none";
        Start next = d.next();
        if (next != null) {
            if (!refs.create(next, now)) {
                throw new IllegalStateException(next.ref() + " was made by another pass: nothing written");
            }
            brief = "shadow/" + COMPACT.format(now) + "-" + next.kind().name().toLowerCase(Locale.ROOT).replace('_', '-') + "-"
                    + next.items().getFirst().slug() + ".md";
            StateFiles.replace(places.state().resolve(brief), Briefs.body(next, next.items().stream().map(facts::get).toList(),
                    setting));
        }
        StateFiles.replace(places.digest(), Digest.text(d, g.queue(), g.facts(), now));
        Set<String> before = new LinkedHashSet<>(saidBefore());
        List<String> keys = new ArrayList<>();
        StringBuilder fresh = new StringBuilder();
        for (Said s : d.said()) {
            String key = Digest.key(s);
            if (!keys.contains(key)) {
                keys.add(key);
                if (!before.contains(key)) {
                    fresh.append(Digest.bullet(s));
                }
            }
        }
        if (!fresh.isEmpty()) {
            StateFiles.append(places.watchLog(), "\n## " + now + " [Dispatch] the dispatcher, in shadow, says\n" + fresh);
        }
        try {
            StateFiles.replace(places.said(), json.writeValueAsString(keys) + "\n");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("said.json not written", e);
        }
        StateFiles.append(places.log(), now + " next=" + (next == null ? "none" : next.kind() + " " + next.ref()) + " brief=" + brief
                + " starts=" + d.starts().size() + " said=" + d.said().size() + " new=" + fresh.toString().lines().count()
                + " waiting=" + d.questionsWaiting().size() + "\n");
    }

    private List<String> saidBefore() {
        return StateFiles.read(places.said()).map(text -> {
            try {
                return json.readValue(text, KEYS);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(places.said() + " isn't a JSON list of keys: " + e.getOriginalMessage(), e);
            }
        }).orElse(List.of());
    }

    /** Where the dispatcher writes: its state directory, and the garrison's watch log. */
    record Places(Path state, Path watchLog) {

        Path lock() {
            return state.resolve("dispatch.lock");
        }

        Path digest() {
            return state.resolve("digest.md");
        }

        Path said() {
            return state.resolve("said.json");
        }

        Path log() {
            return state.resolve("dispatch.log");
        }
    }
}
