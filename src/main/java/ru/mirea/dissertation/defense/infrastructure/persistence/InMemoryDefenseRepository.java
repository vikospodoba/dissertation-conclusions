package ru.mirea.dissertation.defense.infrastructure.persistence;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.defense.application.port.DefenseRepository;
import ru.mirea.dissertation.defense.domain.Defense;
import ru.mirea.dissertation.defense.domain.DefenseId;

/** Development adapter. Data is intentionally lost when the process stops. */
@Repository
@Profile("dev")
class InMemoryDefenseRepository implements DefenseRepository {
    private final Map<DefenseId, Defense> defenses = new ConcurrentHashMap<>();

    @Override
    public void add(Defense defense) {
        Defense existing = defenses.putIfAbsent(defense.id(), defense);
        if (existing != null) {
            throw new IllegalStateException("Defense ID already exists");
        }
    }

    @Override
    public Optional<Defense> findById(DefenseId id) {
        return Optional.ofNullable(defenses.get(id));
    }

    public java.util.List<Defense> list(String query, int offset, int limit) {
        String term = query.toLowerCase(java.util.Locale.ROOT);
        return defenses.values().stream().filter(d -> d.applicantName().toLowerCase(java.util.Locale.ROOT).contains(term)
                        || d.councilCode().toLowerCase(java.util.Locale.ROOT).contains(term))
                .sorted(java.util.Comparator.comparing(Defense::scheduledDate).reversed().thenComparing(d -> d.id().value()))
                .skip(offset).limit(limit).toList();
    }
}
