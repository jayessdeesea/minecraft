package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.Severity;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The store's queries through tools/ops/telemetry.sh, run by sh: a GET, which ClickHouse serves read-only, so nothing
 * asked here writes. Its exit says the outcome - 0 rows, 22 refused (curl's code for an HTTP error, ClickHouse's own
 * code in the body), anything else no answer.
 */
public final class TelemetryQueries implements Queries {

    private static final int CURL_HTTP_ERROR = 22;
    private static final Pattern CLICKHOUSE_CODE = Pattern.compile("Code: [0-9]+");

    private final Path ops;
    private final String url;
    private final Duration timeout;

    public TelemetryQueries(Path ops, String url, Duration timeout) {
        this.ops = ops;
        this.url = url;
        this.timeout = timeout;
    }

    /** Severity is where the file is: page/ or dig/; a directory not there holds none. */
    @Override
    public List<String> names(Severity severity) {
        String sub = severity.name().toLowerCase(Locale.ROOT);
        Path dir = ops.resolve("telemetry").resolve("assert").resolve(sub);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".sql")).sorted()
                    .map(f -> sub + "/" + f.substring(0, f.length() - ".sql".length())).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("the assertions under " + dir + " not listed", e);
        }
    }

    @Override
    public Reply ask(String name, Map<String, String> params) {
        List<String> command = new ArrayList<>(List.of("sh", ops.resolve("telemetry.sh").toString().replace('\\', '/'), "assert/" + name));
        params.forEach((k, v) -> command.add(k + "=" + v));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("TELEMETRY_URL", url);
        builder.environment().put("TELEMETRY_FORMAT", "JSONEachRow");
        try {
            Process process = builder.start();
            process.getOutputStream().close();
            CompletableFuture<String> read = CompletableFuture.supplyAsync(() -> {
                try (InputStream in = process.getInputStream()) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                return new Reply(Outcome.NO_ANSWER, "", "no answer in " + timeout.toSeconds() + " s");
            }
            String out = read.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            int exit = process.exitValue();
            String oneLine = out.replace('\n', ' ').strip();
            if (exit == 0) {
                return new Reply(Outcome.ROWS, out, "");
            }
            if (exit == CURL_HTTP_ERROR) {
                Matcher code = CLICKHOUSE_CODE.matcher(out);
                return new Reply(Outcome.REFUSED, out, "refused" + (code.find() ? ", " + code.group() : "") + ": " + head(oneLine, 300));
            }
            return new Reply(Outcome.NO_ANSWER, out, "no answer (exit " + exit + "): " + head(oneLine, 200));
        } catch (IOException | ExecutionException | TimeoutException e) {
            return new Reply(Outcome.NO_ANSWER, "", "no answer: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted asking " + name, e);
        }
    }

    private static String head(String text, int most) {
        return text.length() <= most ? text : text.substring(0, most);
    }
}
