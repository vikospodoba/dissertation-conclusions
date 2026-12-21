package ru.mirea.dissertation.documents.infrastructure.persistence;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.CardReviewRepository;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.documents.domain.CardReview;

@SpringBootTest(classes = DissertationConclusionsApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.datasource.url=${TEST_DB_URL}")
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class PostgresCardReviewRepositoryTest {
    @Autowired private CardReviewRepository reviews;
    @Autowired private ExtractionArchive archive;
    @Autowired private CreateDefenseUseCase defenses;
    @Autowired private JdbcClient jdbc;
    private static final Set<String> FIELDS = Set.of("identity.title");
    @Test @Transactional void transferMetadataRoundTripsAndEmptyTransferCannotApplyLaterSourceValues() {
        var target = fixture(); var source = UUID.randomUUID();
        var first = reviews.inherit(target.defenseId(), target.id(), 0, FIELDS, List.of(), source, 0, "Проверка переноса", Instant.now().truncatedTo(ChronoUnit.MICROS));
        var saved = reviews.find(target.defenseId(), target.id()).orElseThrow();
        assertThat(saved).isEqualTo(first);
        assertThat(saved.history()).singleElement().satisfies(r -> assertThat(r.inheritedFrom().snapshotId()).isEqualTo(source));
        assertThat(reviews.inherit(target.defenseId(), target.id(), saved.revision(), FIELDS,
                List.of(new CardReview.Change("identity.title", CardReview.Operation.SET, "Новое позднее значение")), source, 1, "Повтор", Instant.now())).isEqualTo(saved);
    }

    @Test @Transactional void roundTripsHistoryAndResetAndScopesByDefense() {
        var snapshot = fixture(); var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var first = reviews.save(snapshot.defenseId(), snapshot.id(), 0, FIELDS,
                List.of(new CardReview.Change("identity.title", CardReview.Operation.SET, "Исправление")), "Основание", now);
        assertThat(reviews.find(snapshot.defenseId(), snapshot.id()).orElseThrow()).isEqualTo(first);
        var second = reviews.save(snapshot.defenseId(), snapshot.id(), 1, FIELDS,
                List.of(new CardReview.Change("identity.title", CardReview.Operation.RESET, null)), "Возврат", now.plusSeconds(1));
        assertThat(second.values()).isEmpty();
        assertThat(second.history()).hasSize(2);
        assertThat(reviews.find(snapshot.defenseId(), snapshot.id()).orElseThrow()).isEqualTo(second);
        var wrong = UUID.randomUUID();
        assertThat(reviews.find(wrong, snapshot.id())).isEmpty();
        assertThatThrownBy(() -> reviews.save(wrong, snapshot.id(), 2, FIELDS,
                List.of(new CardReview.Change("identity.title", CardReview.Operation.SET, "Текст")), "", now))
                .isInstanceOf(java.util.NoSuchElementException.class);
    }
    @Test void concurrentSavesWithSameRevisionCannotLoseChanges() throws Exception {
        var snapshot = fixture(); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(index -> workers.submit(() -> {
                start.await();
                try {
                    reviews.save(snapshot.defenseId(), snapshot.id(), 0, FIELDS,
                            List.of(new CardReview.Change("identity.title", CardReview.Operation.SET, "Правка " + index)), "", Instant.now());
                    return "saved";
                } catch (CardReview.Conflict e) { return "conflict"; }
            })).toList();
            start.countDown();
            assertThat(List.of(tasks.get(0).get(15, TimeUnit.SECONDS), tasks.get(1).get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("saved", "conflict");
            assertThat(reviews.find(snapshot.defenseId(), snapshot.id()).orElseThrow().history()).hasSize(1);
        } finally {
            jdbc.sql("DELETE FROM extraction_card_revisions WHERE extraction_id = :id").param("id", snapshot.id()).update();
            jdbc.sql("DELETE FROM defense_extractions WHERE id = :id").param("id", snapshot.id()).update();
            jdbc.sql("DELETE FROM defenses WHERE id = :id").param("id", snapshot.defenseId()).update();
        }
    }
    private DefenseExtractions.Snapshot fixture() {
        var defense = defenses.create(new CreateDefenseCommand("test", "Проверка правок", Degree.CANDIDATE, LocalDate.of(2027, 1, 1)));
        return archive.append(defense.id(), new ExtractDocuments.Card("REQUIRES_REVIEW", List.of(), Map.of(), Map.of()), List.of());
    }
}
