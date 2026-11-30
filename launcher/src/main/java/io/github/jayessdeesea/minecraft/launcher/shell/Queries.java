package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Answer;
import io.github.jayessdeesea.minecraft.launcher.Severity;

import java.util.List;
import java.util.Map;

/** The store's queries under tools/ops/telemetry/assert/, as the pass asks them. */
public interface Queries {

    /** The assertions of {@code severity}, by their path under assert/ less .sql - {@code page/death} - in order. */
    List<String> names(Severity severity);

    /** One query - an assertion, or {@code live}, the control - given every parameter of the contract. */
    Reply ask(String name, Map<String, String> params);

    /** What the store gave: its body when it answered, what was said when it didn't or refused. */
    record Reply(Answer.Outcome outcome, String body, String said) {
    }
}
