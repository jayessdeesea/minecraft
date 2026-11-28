package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which paths land without the suite (Exemption): a list of what is exempt, anything it does not name verified. */
class ExemptionTest {

    @ParameterizedTest(name = "{0} exempt: {1}")
    @CsvSource({
            "docs/conventions.md, true",
            "docs/echelons/soldier/README.md, true",
            "backlog/landing-queue.md, true",
            ".claude/agents/designer.md, true",
            ".claude/settings.json, true",
            "AGENTS.md, true",
            "CLAUDE.md, true",
            "README.md, true",
            "LICENSE, true",
            // what is built, run or tested
            "pom.xml, false",
            "landing/pom.xml, false",
            "app/src/main/resources/prompts/squad-leader-system-prompt.md, false",
            "command/README.md, false",
            "tools/ops/verify.sh, false",
            "tools/ops/test-map.py, false",
            "compose.yaml, false",
            "docker/Dockerfile, false",
            ".gitattributes, false",
            ".gitignore, false",
            // a name like an exempt one is not one
            "docs, false",
            "Docs/conventions.md, false",
            "mydocs/a.md, false",
            "LICENSE.txt, false",
            "README.MD, false"})
    void aPath(String path, boolean exempt) {
        assertEquals(exempt, Exemption.exempt(path));
    }

    @Test
    void everyPathExemptIsNoVerify() {
        assertEquals(Optional.of("no verify: 2 paths, none built, run or tested"),
                Exemption.of(List.of("docs/a.md", "backlog/b.md")));
        assertEquals(Optional.of("no verify: 1 path, none built, run or tested"), Exemption.of(List.of("AGENTS.md")));
    }

    @Test
    void onePathThatRunsIsTheSuite() {
        assertEquals(Optional.empty(), Exemption.of(List.of("docs/a.md", "landing/src/main/java/X.java", "backlog/b.md")));
    }

    @Test
    void noPathsIsTheSuite() {
        assertEquals(Optional.empty(), Exemption.of(List.of()));
    }
}
