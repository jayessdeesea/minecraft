package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Objects;
import java.util.Optional;

/**
 * One entry stacked in a batch: its {@code candidate}, built on {@code parent} - the batch's base for the first member,
 * the member before it for every other. With {@code exempt}, nothing its candidate changes is in what runs
 * ({@link Exemption}) and the text says so; without it - null, and no field on the line - it is verified.
 */
public record Member(EntryId id, Sha candidate, Sha parent, @JsonInclude(JsonInclude.Include.NON_NULL) String exempt) {

    public Member {
        Objects.requireNonNull(id, "a member's entry");
        Objects.requireNonNull(candidate, "a member's candidate");
        Objects.requireNonNull(parent, "a member's parent");
    }

    /** Why it lands with no verify, if it does. */
    public Optional<String> exemption() {
        return Optional.ofNullable(exempt);
    }
}
