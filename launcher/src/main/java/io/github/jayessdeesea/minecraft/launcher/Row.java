package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One row an assertion gave - its six columns (tools/ops/telemetry/assert/README.md) - and the line as the store wrote
 * it, which the brief quotes as data.
 */
public record Row(String unit, String cause, long n, Instant first, Instant last, Map<String, List<String>> evidence,
                  String line) {
}
