package ru.mirea.dissertation.defense.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.port.DefenseRepository;
import ru.mirea.dissertation.defense.domain.Defense;
import ru.mirea.dissertation.defense.domain.DefenseId;
import ru.mirea.dissertation.defense.domain.DissertationDegree;

@SpringBootTest(classes = DissertationConclusionsApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.datasource.url=${TEST_DB_URL}")
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
@Transactional
class PostgresDefenseRepositoryTest {
    @Autowired
    private DefenseRepository repository;

    @Test
    void storesAndReadsAllFields() {
        Defense defense = newDefense();
        repository.add(defense);
        assertThat(repository.findById(defense.id())).contains(defense);
    }

    @Test
    void returnsEmptyForUnknownDefense() {
        assertThat(repository.findById(new DefenseId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void rejectsDuplicateInsteadOfOverwriting() {
        Defense defense = newDefense();
        repository.add(defense);
        assertThatThrownBy(() -> repository.add(defense)).isInstanceOf(DuplicateKeyException.class);
    }

    private static Defense newDefense() {
        return new Defense(new DefenseId(UUID.randomUUID()), "24.2.326.01",
                "Тестовый Соискатель", DissertationDegree.DOCTOR, LocalDate.of(2027, 1, 15));
    }
}
