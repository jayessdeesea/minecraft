package io.github.jayessdeesea.minecraft.landing;

/**
 * The operator's decisions on batching, as a value (backlog/landing-batches.md, recommendations 1 and 3): {@code max}
 * the largest batch - 1 turns batching off - and {@code confirm} whether a whole red naming failing classes is rerun on
 * them before anyone is charged, so a flake charges no one.
 */
public record Policy(int max, boolean confirm) {

    public Policy {
        if (max < 1) {
            throw new IllegalArgumentException("a largest batch of " + max + ": 1 turns batching off, less is none");
        }
    }
}
