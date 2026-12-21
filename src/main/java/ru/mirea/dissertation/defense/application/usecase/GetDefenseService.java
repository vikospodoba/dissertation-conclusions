package ru.mirea.dissertation.defense.application.usecase;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;
import ru.mirea.dissertation.defense.application.port.DefenseRepository;
import ru.mirea.dissertation.defense.domain.DefenseId;

@Service
final class GetDefenseService implements GetDefenseUseCase {
    private final DefenseRepository repository;

    GetDefenseService(DefenseRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<DefenseResult> findById(UUID id) {
        Objects.requireNonNull(id, "Defense ID is required");
        return repository.findById(new DefenseId(id)).map(DefenseResultMapper::toResult);
    }

    public java.util.List<DefenseResult> list(String query, int offset, int limit) {
        String text = query == null ? "" : query.strip();
        if (text.length() > 300 || offset < 0 || limit < 1 || limit > 100)
            throw new IllegalArgumentException("Поиск: до 300 символов; размер страницы от 1 до 100");
        return repository.list(text, offset, limit).stream().map(DefenseResultMapper::toResult).toList();
    }
}
