package io.github.jayessdeesea.minecraft.launcher.shell;

import com.sun.net.httpserver.HttpServer;
import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.Severity;
import io.github.jayessdeesea.minecraft.launcher.shell.Queries.Reply;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The store's queries as the pass asks them, through tools/ops/telemetry.sh run by sh against a store of the test's
 * own on loopback - never the store: what it answered, refused, or gave no answer to.
 */
class TelemetryQueriesTest {

    private static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();

    private HttpServer server;
    private volatile int code = 200;
    private volatile String body = "";
    private final Map<String, String> asked = new ConcurrentHashMap<>();

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            for (String pair : exchange.getRequestURI().getRawQuery().split("&")) {
                int eq = pair.indexOf('=');
                asked.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private TelemetryQueries queries(String url) {
        return new TelemetryQueries(OPS, url, Duration.ofSeconds(20));
    }

    private TelemetryQueries queries() {
        return queries("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private static final Map<String, String> PARAMS = Map.of("run", "field2", "started", "2026-11-29 09:00:00.000",
            "since", "2026-11-29 09:30:00.000", "at", "2026-11-29 10:00:00.000", "soldiers", "2");

    @Test
    void theAssertionsAreTheFilesOfTheirSeverity() {
        assertEquals(List.of("page/death", "page/fault", "page/sink-stopped"), queries().names(Severity.PAGE));
        assertEquals(List.of("dig/churning", "dig/disconnect-repeat", "dig/idle-with-work-open", "dig/stuck", "dig/table-silent", "dig/task-overdue"),
                queries().names(Severity.DIG));
    }

    @Test
    void anAnswerIsItsRowsAndEveryParameterIsGiven() {
        body = "{\"f_unit\":\"Alpha\"}\n";
        assertEquals(new Reply(Outcome.ROWS, "{\"f_unit\":\"Alpha\"}\n", ""), queries().ask("page/death", PARAMS));
        assertEquals("JSONEachRow", asked.get("default_format"));
        PARAMS.forEach((k, v) -> assertEquals(v, asked.get("param_" + k), k));
        assertTrue(asked.get("query").startsWith("-- PAGE: "), asked.get("query"));
    }

    @Test
    void aRefusalNamesClickHousesCode() {
        code = 404;
        body = "Code: 47. DB::Exception: Unknown expression identifier `phase`. (UNKNOWN_IDENTIFIER)";
        Reply reply = queries().ask("page/fault", PARAMS);
        assertEquals(Outcome.REFUSED, reply.outcome());
        assertTrue(reply.said().startsWith("refused, Code: 47: Code: 47. DB::Exception"), reply.said());
    }

    @Test
    void aStoreNotListeningIsNoAnswer() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        Reply reply = queries("http://127.0.0.1:" + port).ask("live", PARAMS);
        assertEquals(Outcome.NO_ANSWER, reply.outcome());
        assertTrue(reply.said().startsWith("no answer (exit 7): "), reply.said());
    }
}
