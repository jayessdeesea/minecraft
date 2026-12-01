package io.github.jayessdeesea.minecraft.objectives;

import java.util.Objects;

/** Where a dispatched session works, as its brief names it: the main checkout its worktree is made from. */
public record Setting(String mainCheckout) {

    public Setting {
        Objects.requireNonNull(mainCheckout, "the main checkout");
    }
}
