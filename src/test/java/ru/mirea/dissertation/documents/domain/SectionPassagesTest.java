package ru.mirea.dissertation.documents.domain;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class SectionPassagesTest {
    @Test void separatesSectionsAndKeepsExactSpansAcrossPagesWithoutPageNumbers() {
        String first = "4\r\nДостоверность полученных результатов основана на эксперименте.\r\n";
        String second = "5\r\nСовпадение подтверждено измерениями.\r\nНаучная новизна:\r\n1. Предложена модель.\r\nПрактическая значимость работы состоит в применении модели.\r\nАпробация работы.\r\nКонференция.\r\n";
        var found = SectionPassages.extract(List.of(new SectionPassages.Page(4, first, true),new SectionPassages.Page(5, second, true)));
        assertThat(found).extracting(SectionPassages.Passage::field).containsExactly("reliability","novelty","practicalSignificance");
        assertThat(found).noneMatch(SectionPassages.Passage::incomplete);
        assertThat(found.getFirst().spans()).hasSize(2);
        var continuation = found.getFirst().spans().get(1);
        assertThat(second.substring(continuation.start(),continuation.end())).isEqualTo("Совпадение подтверждено измерениями.");
        var novelty = found.get(1).spans().getFirst();
        assertThat(second.substring(novelty.start(),novelty.end())).isEqualTo("Научная новизна:\r\n1. Предложена модель.");
    }
    @Test void doesNotReadThroughGapsOrInferASectionFromMentionsInBodyText() {
        var found = SectionPassages.extract(List.of(new SectionPassages.Page(1,"В работе обсуждалась практическая значимость.\nЛичное участие автора в получении результатов\nАвтор выполнил расчёты.",true),
                new SectionPassages.Page(2,"непрочитано",false),new SectionPassages.Page(3,"Не приписывать эту строку автору.\nАпробация работы",true)));
        assertThat(found).hasSize(1); assertThat(found.getFirst().field()).isEqualTo("personalContribution");
        assertThat(found.getFirst().incomplete()).isTrue(); assertThat(found.getFirst().spans()).allMatch(s->s.page()==1);
    }
}
