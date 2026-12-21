package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.domain.CardReview;

class CardReviewTest {
    private static final Set<String> FIELDS = Set.of("identity.title", "identity.applicant");
    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");
    private CardReview.Change set(String key, String value) { return new CardReview.Change(key, CardReview.Operation.SET, value); }

    @Test void savesExplicitEmptyValueAndResetWhilePreservingPriorRevisions() {
        var empty = CardReview.empty();
        var first = empty.change(0, FIELDS, List.of(set("identity.title", "Исправленная тема"), set("identity.applicant", "")), " Проверка ", NOW);
        assertThat(first.values()).containsEntry("identity.applicant", "");
        assertThat(first.history().getFirst().comment()).isEqualTo("Проверка");
        assertThat(first.history().getFirst().changes().getFirst().previousOverride()).isNull();
        var second = first.change(1, FIELDS, List.of(new CardReview.Change("identity.title", CardReview.Operation.RESET, null)), "", NOW.plusSeconds(1));
        assertThat(second.revision()).isEqualTo(2);
        assertThat(second.values()).doesNotContainKey("identity.title").containsEntry("identity.applicant", "");
        assertThat(second.history().getLast().changes().getFirst().previousOverride()).isEqualTo("Исправленная тема");
        assertThat(first.values()).containsEntry("identity.title", "Исправленная тема");
        assertThat(empty.values()).isEmpty();
    }
    @Test void rejectsStaleEditsAndDoesNotCreateRevisionForRepeatedValue() {
        var first = CardReview.empty().change(0, FIELDS, List.of(set("identity.title", "Тема")), "", NOW);
        assertThatThrownBy(() -> first.change(0, FIELDS, List.of(set("identity.title", "Устаревшая")), "", NOW))
                .isInstanceOf(CardReview.Conflict.class);
        assertThat(first.change(1, FIELDS, List.of(set("identity.title", "Тема")), "", NOW)).isSameAs(first);
    }
    @Test void rejectsUnknownDuplicateAndOversizedFieldsWithoutPartialUpdate() {
        var empty = CardReview.empty();
        assertThatThrownBy(() -> empty.change(0, FIELDS, List.of(set("identity.title", "Тема"), set("unknown", "Текст")), "", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> empty.change(0, FIELDS, List.of(set("identity.title", "Тема"), set("identity.title", "Другая")), "", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> empty.change(0, FIELDS, List.of(set(null, "Текст")), "", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> empty.change(0, FIELDS, List.of(set("identity.title", "x".repeat(10001))), "", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(empty.values()).isEmpty();
        assertThat(empty.history()).isEmpty();
    }
}
