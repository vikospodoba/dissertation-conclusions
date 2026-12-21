package ru.mirea.dissertation.defense.domain;

import java.util.Objects;
import java.util.UUID;

/** Stable identifier of a defense. */
public record DefenseId(UUID value) {
    public DefenseId {
        Objects.requireNonNull(value, "Defense ID is required");
    }
}
