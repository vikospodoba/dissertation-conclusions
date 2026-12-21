package ru.mirea.dissertation.conclusion.application.usecase;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.StatementText;

class GroundingRegressionTest {
    @Test void readsNumbersBesideUnitsAsTheSameNumbersWithoutLosingDecimalParts() {
        assertThat(StatementText.numbers("выше 2,5ГГц; 100кбит/с; BER10−1")).containsExactlyInAnyOrder("2,5","100","10−1");
        assertThat(SynthesisGrounding.inspect(input("novelty",source("e1","doc-1","Сигнал передан на частоте 2,5ГГц.")),
                List.of(new SynthesizedClaim("Частота составляет 2,5 ГГц.",List.of(new Citation("e1","Сигнал передан на частоте 2,5ГГц.")))))).isEmpty();
    }
    @Test void allowsWhitespaceBetweenInitialsButRejectsChangedFullNames() {
        String quote="Институт имени академика А.И.Берга; оппонент Журавлева Любовь Михайловна.";
        var input=input("opponents",source("e1","doc-1",quote));
        assertThat(SynthesisGrounding.inspect(input,List.of(new SynthesizedClaim("Институт имени А.И. Берга.",List.of(new Citation("e1",quote)))))).isEmpty();
        assertThat(SynthesisGrounding.inspect(input,List.of(new SynthesizedClaim("Оппонент Журавлев Любовь Михайловна.",List.of(new Citation("e1",quote)))))).anyMatch(i->i.code().equals("UNSUPPORTED_NAME"));
    }
    @Test void doesNotMergeSeparateReviewsEvenWhenPdfFilenameIsTheSame() {
        String first="Первый отзыв содержит замечание к модели.",second="Второй отзыв отмечает недостаток эксперимента.";
        var input=input("reviews",source("e1","doc-1",first),source("e2","doc-2",second));
        var claim=new SynthesizedClaim("Отмечены недостатки модели и эксперимента.",List.of(new Citation("e1",first),new Citation("e2",second)));
        assertThat(SynthesisGrounding.inspect(input,List.of(claim))).anyMatch(i->i.code().equals("MIXED_REVIEWS"));
    }
    @Test void rejectsStrengthenedNegativeReviewAndMissingReviews() {
        String quote="В работе лишь фрагментарно рассмотрены вопросы энергопотребления установки.";
        String other="В отзыве отмечено достоинство метода.";
        var input=input("reviews",source("e1","doc-1",quote),source("e2","doc-2",other));
        var issues=SynthesisGrounding.inspect(input,List.of(new SynthesizedClaim("В работе не рассмотрены вопросы энергопотребления.",List.of(new Citation("e1",quote)))));
        assertThat(issues).extracting(i->i.code()).contains("REVIEW_MODALITY","MISSING_REVIEWS");
        assertThat(SynthesisGrounding.inspect(input,List.of(new SynthesizedClaim("В отзыве отмечено фрагментарное рассмотрение вопросов энергопотребления.",List.of(new Citation("e1",quote))),
                new SynthesizedClaim("В отзыве отмечено достоинство метода.",List.of(new Citation("e2",other)))))).isEmpty();
    }
    @Test void doesNotPresentPublicationTotalsAsPersonalContribution() {
        String quote="По теме диссертации опубликовано десять научных работ.";
        assertThat(SynthesisGrounding.inspect(input("personalContribution",source("e1","doc-1",quote)),List.of(new SynthesizedClaim(quote,List.of(new Citation("e1",quote))))))
                .anyMatch(i->i.code().equals("UNRELATED_PUBLICATIONS"));
    }
    private SynthesisSource source(String id,String doc,String quote){return new SynthesisSource(id,"document."+doc+".remarks","Отзыв",false,new Source(UUID.randomUUID(),doc,"sha","reviews.pdf",1,quote,"OCR_TESSERACT"));}
    private SynthesisInput input(String section,SynthesisSource...sources){return new SynthesisInput(UUID.randomUUID(),1,UUID.randomUUID(),0,section,section,false,List.of(sources),"hash");}
}
