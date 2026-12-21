package ru.mirea.dissertation.defense.application.port;

import java.util.Optional;
import ru.mirea.dissertation.defense.domain.Defense;
import ru.mirea.dissertation.defense.domain.DefenseId;

/** Outgoing storage port. Infrastructure supplies the implementation. */
public interface DefenseRepository {
    /** Inserts a new card; an existing card with the same ID must not be overwritten. */
    void add(Defense defense);

    Optional<Defense> findById(DefenseId id);
    java.util.List<Defense> list(String query, int offset, int limit);
}
