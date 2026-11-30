package io.github.jayessdeesea.minecraft.launcher;

/**
 * A finding as one pass saw it: its fingerprint, how many times in the window ({@code n}; a probe's is 1), the key the
 * passes log counts it by - the assertion, or the probe and its unit - and its line in the brief: the row as the store
 * gave it, or what the probe saw.
 */
public record Seen(Fingerprint print, Severity severity, String key, long n, String line) {
}
