package ru.mirea.dissertation.conclusion.infrastructure;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SynthesisFailure;

class SourceQuoteCatalogTest {
    @Test void preservesAllOriginalCharactersAndStableAddresses(){
        String text="Научная новизна:\r\n1. "+"Разработан метод обработки сигналов с использованием оптической линии задержки. ".repeat(10);
        var catalog=catalog(text);var fragments=catalog.fragments("e1");
        assertThat(String.join("",fragments.stream().map(SourceQuoteCatalog.Fragment::quote).toList())).isEqualTo(text);
        assertThat(fragments).hasSizeGreaterThan(1);
        for(var f:fragments)assertThat(catalog.resolve("e1",f.quoteId())).isEqualTo(f.quote());
        assertThat(catalog.quoteIds()).isEqualTo(catalog(text).quoteIds());
    }
    @Test void boundsLongSentencesWithoutChangingTheirText(){
        String text="Длинный фрагмент ".repeat(500);var fragments=catalog(text).fragments("e1");
        assertThat(fragments).allMatch(f->f.quote().length()<=1800);
        assertThat(String.join("",fragments.stream().map(SourceQuoteCatalog.Fragment::quote).toList())).isEqualTo(text);
    }
    @Test void rejectsInventedAndCrossSourceIdentifiers(){
        var catalog=catalog("Предложен метод обработки сигнала.");
        assertThatThrownBy(()->catalog.resolve("e1","invented")).isInstanceOf(SynthesisFailure.class);
        assertThatThrownBy(()->catalog.resolve("e2","e1.q1")).isInstanceOf(SynthesisFailure.class);
    }
    @Test void keepsInstitutionNamesAndInitialsTogether(){
        String text="Ведущей организацией назначен Центральный научно-исследовательский радиотехнический институт имени академика А.И. Берга, г. Москва. Следующее предложение посвящено результатам работы.";
        var fragments=catalog(text).fragments("e1");
        assertThat(fragments.getFirst().quote()).contains("А.И. Берга, г. Москва.");
        assertThat(String.join("",fragments.stream().map(SourceQuoteCatalog.Fragment::quote).toList())).isEqualTo(text);
    }
    @Test void keepsOcrFullStopAfterInstitutionNamesakeLabel(){
        String text="Официальным оппонентом назначен главный специалист акционерного общества научно-исследовательского института «Полюс» имени. М.Ф. Стельмаха, г. Москва. Дальнейшие сведения о защите.";
        assertThat(catalog(text).fragments("e1").getFirst().quote()).contains("имени. М.Ф. Стельмаха");
    }
    private SourceQuoteCatalog catalog(String text){return new SourceQuoteCatalog(List.of(new SynthesisSource("e1","novelty","Новизна",true,
            new Source(UUID.randomUUID(),"doc","sha","test.pdf",1,text,"PDF_TEXT"))));}
}
