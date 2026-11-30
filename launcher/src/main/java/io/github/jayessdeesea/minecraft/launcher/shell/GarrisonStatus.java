package io.github.jayessdeesea.minecraft.launcher.shell;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * {@code GET /status}: a 200 within the timeout, asked again after {@code retry} before the garrison is called down -
 * a restart in its first seconds isn't a garrison down.
 */
public final class GarrisonStatus {

    private final URI url;
    private final Duration retry;
    private final Duration timeout;

    public GarrisonStatus(URI url, Duration retry, Duration timeout) {
        this.url = url;
        this.retry = retry;
        this.timeout = timeout;
    }

    public URI url() {
        return url;
    }

    /** Its body when it answered 200, and the URL that did; else none, and what was had of the two tries. */
    public record Status(Optional<String> body, String said) {
    }

    public Status ask() {
        Status first = once();
        if (first.body().isPresent()) {
            return first;
        }
        sleep();
        Status second = once();
        return second.body().isPresent() ? second
                : new Status(Optional.empty(), "no answer from " + url + " twice, " + retry.toSeconds() + " s apart (" + second.said() + ")");
    }

    /** One try: the body of a 200 and the URL said, or none and what was had instead. */
    private Status once() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.toURL().openConnection();
            connection.setConnectTimeout((int) timeout.toMillis());
            connection.setReadTimeout((int) timeout.toMillis());
            int code = connection.getResponseCode();
            if (code != 200) {
                return new Status(Optional.empty(), "HTTP " + code);
            }
            try (InputStream in = connection.getInputStream()) {
                return new Status(Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8)), url.toString());
            }
        } catch (IOException e) {
            String said = e.getClass().getSimpleName() + ": " + e.getMessage();
            return new Status(Optional.empty(), said.length() <= 200 ? said : said.substring(0, 200));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void sleep() {
        try {
            Thread.sleep(retry);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted between the garrison's two tries", e);
        }
    }
}
