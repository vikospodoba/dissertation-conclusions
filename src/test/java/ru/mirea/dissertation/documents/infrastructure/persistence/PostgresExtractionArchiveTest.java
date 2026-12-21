package ru.mirea.dissertation.documents.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.api.CreateDefenseCommand;
import ru.mirea.dissertation.defense.application.api.CreateDefenseUseCase;
import ru.mirea.dissertation.defense.application.api.Degree;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Original;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;

@SpringBootTest(classes = DissertationConclusionsApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.datasource.url=${TEST_DB_URL}")
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class PostgresExtractionArchiveTest {
    @Autowired private ExtractionArchive archive;
    @Autowired private CreateDefenseUseCase defenses;
    @Autowired private JdbcClient jdbc;

    @Test @Transactional
    void roundTripsVersionsEvidenceOriginalAndOcrAndScopesLookupsToDefense() {
        UUID defense = defense();
        var firstCard = card("ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ");
        var ocr = new ExtractDocuments.OcrSupplement("source.pdf", 1, null,
                List.of(new ExtractDocuments.OcrPage(1, "OCR transcript")));
        var source = new Original("doc-1", "source.pdf", new byte[]{1, 2, 3}, ocr);
        var first = archive.append(defense, firstCard, List.of(source));
        var second = archive.append(defense, card("ДРУГАЯ ФОРМУЛИРОВКА ТЕМЫ"), List.of(source));
        assertThat(second.version()).isEqualTo(2);
        assertThat(archive.find(defense, first.id()).orElseThrow().card()).isEqualTo(firstCard);
        assertThat(archive.find(defense, first.id()).orElseThrow().createdAt()).isEqualTo(first.createdAt());
        assertThat(archive.latest(defense).orElseThrow().id()).isEqualTo(second.id());
        var original = archive.original(defense, first.id(), "doc-1").orElseThrow();
        assertThat(original.content()).containsExactly(1, 2, 3);
        assertThat(original.ocr()).isEqualTo(ocr);
        UUID another = UUID.randomUUID();
        assertThat(archive.find(another, first.id())).isEmpty();
        assertThat(archive.original(another, first.id(), "doc-1")).isEmpty();
    }
    @Test @Transactional
    void rejectsUnknownDefenseBeforeWritingAnything() {
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> archive.append(missing, card("ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ"), List.of()))
                .isInstanceOf(NoSuchElementException.class);
        assertThat(archive.latest(missing)).isEmpty();
    }
    @Test @Transactional
    void roundTripsRemarkWithSourcesOnDifferentPages() {
        UUID defense = defense();
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(
                new ReadDocument.Page(1, "Замечания:\n1. Начало замечания.", "", "PDF_TEXT"),
                new ReadDocument.Page(2, "Продолжение замечания.\nЗаключение\nРабота рекомендуется.", "", "OCR_TESSERACT")), "");
        var card = new ExtractDocumentsService(reader).extract(List.of(
                new ExtractDocuments.Input("review.pdf", "OPPONENT_REVIEW", new byte[]{1})));
        var saved = archive.append(defense, card, List.of());
        var loaded = archive.find(defense, saved.id()).orElseThrow().card();
        assertThat(loaded).isEqualTo(card);
        assertThat(loaded.documents().getFirst().remarks()).hasSize(1);
        assertThat(loaded.documents().getFirst().remarks().getFirst().sources())
                .extracting(source -> source.page()).containsExactly(1, 2);
    }
    @Test @Transactional
    void readsOldCardWithoutRemarksProperty() {
        UUID defense = defense();
        var firstCard = card("ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ");
        var saved = archive.append(defense, firstCard, List.of());
        jdbc.sql("""
                UPDATE defense_extractions
                SET card_json = jsonb_set(card_json, '{documents}',
                    (SELECT jsonb_agg(document - 'remarks') FROM jsonb_array_elements(card_json->'documents') document))
                WHERE id = :id
                """).param("id", saved.id()).update();
        assertThat(archive.find(defense, saved.id()).orElseThrow().card()).isEqualTo(firstCard);
        assertThat(archive.latest(defense).orElseThrow().card().documents().getFirst().remarks()).isEmpty();
    }
    @Test void concurrentUploadsAllocateDistinctConsecutiveVersions() throws Exception {
        UUID defense = defense();
        try (var workers = Executors.newFixedThreadPool(3)) {
            var results = new ArrayList<Future<Snapshot>>();
            for (int i = 0; i < 3; i++) results.add(workers.submit(() -> archive.append(defense, card("ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ"), List.of())));
            var versions = new ArrayList<Integer>();
            for (var result : results) versions.add(result.get(15, java.util.concurrent.TimeUnit.SECONDS).version());
            assertThat(versions).containsExactlyInAnyOrder(1, 2, 3);
            assertThat(archive.latest(defense).orElseThrow().version()).isEqualTo(3);
        } finally {
            jdbc.sql("DELETE FROM defense_extractions WHERE defense_id = :id").param("id", defense).update();
            jdbc.sql("DELETE FROM defenses WHERE id = :id").param("id", defense).update();
        }
    }
    private UUID defense() {
        return defenses.create(new CreateDefenseCommand("test-council", "Тестовый Соискатель", Degree.CANDIDATE,
                LocalDate.of(2027, 1, 1))).id();
    }
    private static ExtractDocuments.Card card(String text) {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(new ReadDocument.Page(1, text, "")), "");
        return new ExtractDocumentsService(reader).extract(List.of(new ExtractDocuments.Input("source.pdf", "ABSTRACT", new byte[]{1})));
    }
}
