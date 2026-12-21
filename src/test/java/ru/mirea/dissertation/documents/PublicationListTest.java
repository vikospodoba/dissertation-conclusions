package ru.mirea.dissertation.documents;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.domain.PublicationList;
class PublicationListTest {
    @Test void carriesCitationAcrossPagesAndKeepsCategorySource(){
        var pages=List.of(new PublicationList.Page(20,"ПУБЛИКАЦИИ АВТОРА ПО ТЕМЕ ДИССЕРТАЦИИ\nВ журналах ВАК по защищаемой специальности\n1. Петров П.П. Модель оптической линии задержки / Журнал. 2026.\n20",true),
                new PublicationList.Page(21,"21\nТ. 5. С. 10–20.\nВ сборниках конференций\n2. Иванов И.И. Другой метод обработки сигналов / Сборник. 2025.",true));
        var items=PublicationList.extract(pages);assertThat(items).hasSize(2);assertThat(items.getFirst().sources()).hasSize(2);
        var quotes=items.getFirst().sources().stream().map(s->pages.stream().filter(p->p.number()==s.page()).findFirst().orElseThrow().text().substring(s.start(),s.end())).toList();
        assertThat(quotes.get(0)).doesNotEndWith("\n20");assertThat(quotes.get(1)).isEqualTo("Т. 5. С. 10–20.");
        assertThat(items.getFirst().category()).hasSize(1);assertThat(items.get(1).number()).isEqualTo(2);
    }
    @Test void recognizesStandalonePublicationHeadingWithoutTreatingProseAsAList() {
        for (String heading : List.of("Публикации", "Публикации:")) {
            String text = heading + "\n1. Иванов И. И. Обработка сигналов. Тестовый журнал. 2026. С. 10–20.";
            var items = PublicationList.extract(List.of(new PublicationList.Page(1, text, true)));
            assertThat(items).hasSize(1);
            var span = items.getFirst().sources().getFirst();
            assertThat(text.substring(span.start(), span.end())).startsWith("1. Иванов");
        }
        assertThat(PublicationList.extract(List.of(new PublicationList.Page(1,
                "Публикации других авторов рассмотрены в обзоре.\n1. Петров П. П. Чужая статья. Журнал. 2026.", true)))).isEmpty();
    }
    @Test void ignoresBibliographiesAndDoesNotJoinThroughUnreadablePages(){
        assertThat(PublicationList.extract(List.of(new PublicationList.Page(1,"СПИСОК ЛИТЕРАТУРЫ\n1. Петров П.П. Метод обработки сигналов / Журнал. 2026.",true)))).isEmpty();
        var result=PublicationList.extract(List.of(new PublicationList.Page(1,"ПУБЛИКАЦИИ АВТОРА\n1. Петров П.П. Очень длинная запись публикации продолжается",true),new PublicationList.Page(2,"",false),new PublicationList.Page(3,"на следующей странице без начала",true)));
        assertThat(result).hasSize(1);assertThat(result.getFirst().partial()).isTrue();assertThat(result.getFirst().sources()).allMatch(s->s.page()==1);
    }
}
