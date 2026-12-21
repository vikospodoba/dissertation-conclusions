package ru.mirea.dissertation.defense.application.api;

import java.util.Optional;
import java.util.UUID;

public interface GetDefenseUseCase {
    Optional<DefenseResult> findById(UUID id);
    java.util.List<DefenseResult> list(String query, int offset, int limit);
}
