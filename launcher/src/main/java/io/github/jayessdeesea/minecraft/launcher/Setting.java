package io.github.jayessdeesea.minecraft.launcher;

/**
 * Where a pass runs, as its brief names it: the launcher's worktree, the main checkout a restart runs from, the
 * garrison's status URL, and why the tree may be behind main - empty when it isn't (launch.sh's fetch).
 */
public record Setting(String launcher, String mainCheckout, String statusUrl, String stale) {
}
