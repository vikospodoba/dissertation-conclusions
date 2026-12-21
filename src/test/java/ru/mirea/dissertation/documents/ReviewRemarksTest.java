package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import java.util.List;
import ru.mirea.dissertation.documents.domain.ReviewRemarks;

class ReviewRemarksTest {
    @Test void joinsOneRemarkAcrossPagesWithSeparateExactSources() {
        String first = "Замечания по работе:\n1. Не указан\nдиапазон частот.";
        String second = "Продолжение первого замечания.\n2. Требуется сравнение.\nУказанные замечания не снижают оценку.";
        var remarks = ReviewRemarks.extract(List.of(new ReviewRemarks.Page(4, first, true), new ReviewRemarks.Page(5, second, true)));
        assertThat(remarks).hasSize(2);
        assertThat(remarks.getFirst().sources()).extracting(ReviewRemarks.Segment::page).containsExactly(4, 5);
        assertThat(remarks).noneMatch(ReviewRemarks.Item::incomplete);
        var continuation = remarks.getFirst().sources().get(1);
        assertThat(second.substring(continuation.start(), continuation.end())).isEqualTo("Продолжение первого замечания.");
        var last = remarks.get(1).sources().getFirst();
        assertThat(second.substring(last.start(), last.end())).isEqualTo("2. Требуется сравнение.");
    }

    @Test void doesNotJoinThroughUnreadablePagesOrRangeGaps() {
        String heading = "Замечания:\n1. Начало замечания.";
        for (var pages : List.of(
                List.of(new ReviewRemarks.Page(1, heading, true), new ReviewRemarks.Page(2, "", false), new ReviewRemarks.Page(3, "Продолжение.\n2. Другое.", true)),
                List.of(new ReviewRemarks.Page(1, heading, true), new ReviewRemarks.Page(3, "Продолжение.\n2. Другое.", true)))) {
            var remarks = ReviewRemarks.extract(pages);
            assertThat(remarks).hasSize(1);
            assertThat(remarks.getFirst().incomplete()).isTrue();
            assertThat(remarks.getFirst().sources()).extracting(ReviewRemarks.Segment::page).containsExactly(1);
        }
    }

    @Test void keepsNewListsSeparateAndFlagsUnconfirmedEnd() {
        var remarks = ReviewRemarks.extract(List.of(new ReviewRemarks.Page(1, "Замечания:\n1. Первый отзыв.", true),
                new ReviewRemarks.Page(2, "Замечания по диссертации\n1. Другой отзыв.\n2 Продолжение списка.\nВ целом работа положительная.", true)));
        assertThat(remarks).extracting(ReviewRemarks.Item::number).containsExactly(1, 1, 2);
        assertThat(remarks.getFirst().incomplete()).isTrue();
        assertThat(remarks.get(1).incomplete()).isFalse();
        assertThat(remarks.get(2).incomplete()).isFalse();
    }

    @Test void doesNotTreatPublicationListsAsRemarksAndFlagsBrokenNumbering() {
        assertThat(ReviewRemarks.extract(List.of(new ReviewRemarks.Page(1, "Публикации:\n1. Статья.\n2. Другая статья.", true)))).isEmpty();
        var remarks = ReviewRemarks.extract(List.of(new ReviewRemarks.Page(1, "Замечания:\n1. Текст.\n4. Возможно, пропущены пункты.\nЗаключение", true)));
        assertThat(remarks).extracting(ReviewRemarks.Item::number).containsExactly(1, 4);
        assertThat(remarks).allMatch(ReviewRemarks.Item::incomplete);
    }
    @Test void acceptsMissingSpaceAfterNumberButNotDecimalReferences() {
        String text = "Замечания:\n1.Первое замечание.\n2.Второе замечание с ссылкой\n2.5 ГГц.\nОтмеченные недостатки не снижают оценку.";
        var remarks = ReviewRemarks.extract(List.of(new ReviewRemarks.Page(1, text, true)));
        assertThat(remarks).extracting(ReviewRemarks.Item::number).containsExactly(1, 2);
        assertThat(remarks).noneMatch(ReviewRemarks.Item::incomplete);
        var last = remarks.getLast().sources().getFirst();
        assertThat(text.substring(last.start(), last.end())).contains("2.5 ГГц.").doesNotContain("Отмеченные недостатки");
    }
    @Test void separatesRemarksAndExcludesTheOverallAssessment() {
        String text = "Публикации: 1. Статья\nЗамечания по содержанию и оформлению работы:\n"
                + "1. Не указан диапазон.\nПродолжение замечания.\n2. Требуется сравнение.\n\n"
                + "Выявленные замечания не снижают значимости.\nЗаключение\nПоложительная оценка.";
        var spans = ReviewRemarks.numbered(text);
        assertThat(spans).hasSize(2);
        assertThat(text.substring(spans.getFirst().start(), spans.getFirst().end())).contains("Продолжение");
        assertThat(text.substring(spans.get(1).start(), spans.get(1).end())).isEqualTo("2. Требуется сравнение.");
    }
}
