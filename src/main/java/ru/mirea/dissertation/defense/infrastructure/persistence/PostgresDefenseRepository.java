package ru.mirea.dissertation.defense.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.defense.application.port.DefenseRepository;
import ru.mirea.dissertation.defense.domain.Defense;
import ru.mirea.dissertation.defense.domain.DefenseId;
import ru.mirea.dissertation.defense.domain.DissertationDegree;

/** PostgreSQL adapter; inserts never overwrite an existing defense. */
@Repository
@Profile("postgres & !dev")
class PostgresDefenseRepository implements DefenseRepository {
    private final JdbcClient jdbc;

    PostgresDefenseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(Defense defense) {
        jdbc.sql("""
                INSERT INTO defenses (id, council_code, applicant_name, degree, scheduled_date)
                VALUES (:id, :councilCode, :applicantName, :degree, :scheduledDate)
                """)
                .param("id", defense.id().value())
                .param("councilCode", defense.councilCode())
                .param("applicantName", defense.applicantName())
                .param("degree", defense.degree().name())
                .param("scheduledDate", defense.scheduledDate())
                .update();
    }

    @Override
    public Optional<Defense> findById(DefenseId id) {
        return jdbc.sql("""
                SELECT id, council_code, applicant_name, degree, scheduled_date
                FROM defenses WHERE id = :id
                """)
                .param("id", id.value())
                .query((row, rowNumber) -> new Defense(
                        new DefenseId(row.getObject("id", UUID.class)),
                        row.getString("council_code"),
                        row.getString("applicant_name"),
                        DissertationDegree.valueOf(row.getString("degree")),
                        row.getObject("scheduled_date", LocalDate.class)))
                .optional();
    }

    public java.util.List<Defense> list(String query, int offset, int limit) {
        return jdbc.sql("""
                SELECT id, council_code, applicant_name, degree, scheduled_date FROM defenses
                WHERE strpos(lower(applicant_name), lower(:query)) > 0 OR strpos(lower(council_code), lower(:query)) > 0
                ORDER BY scheduled_date DESC, id LIMIT :limit OFFSET :offset
                """).param("query", query).param("offset", offset).param("limit", limit)
                .query((row, n) -> new Defense(new DefenseId(row.getObject("id", UUID.class)), row.getString("council_code"),
                        row.getString("applicant_name"), DissertationDegree.valueOf(row.getString("degree")),
                        row.getObject("scheduled_date", LocalDate.class))).list();
    }
}
