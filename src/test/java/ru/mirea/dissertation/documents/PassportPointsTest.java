package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.domain.PassportPoints;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ReadDocument;

class PassportPointsTest {
    @Test void extractsOnlyResearchDirectionsAndKeepsExactCrossPageSpans() {
        String first="2.2.6. Тестовый паспорт\nОтрасли науки:\n1. Технические науки\nНаправления исследований:\n1. Обработка сигналов\nантенных решёток.\n2. Цифровые устройства\n";
        String second="и приёмники сигналов.\n3) Измерение параметров.\nСмежные специальности:\n1. Другой список\n2.2.7. Другая специальность\n";
        var points=PassportPoints.extract(List.of(new PassportPoints.Page(1,first,true),new PassportPoints.Page(2,second,true)));
        assertThat(points).extracting(PassportPoints.Point::number).containsExactly("1","2","3");
        assertThat(points.get(1).spans()).hasSize(2);
        assertThat(points).allMatch(p->!p.partial());
        var service=new ExtractDocumentsService(bytes->new ReadDocument.Result(List.of(new ReadDocument.Page(1,first,""),new ReadDocument.Page(2,second,"")),""));
        var doc=service.extract(List.of(new ExtractDocuments.Input("passport.pdf","SPECIALTY_PASSPORT",new byte[]{1}))).documents().getFirst();
        assertThat(doc.fields()).containsKeys("passportSpecialty","passportPoint.1","passportPoint.2","passportPoint.3");
        assertThat(doc.fields().get("passportSpecialty").values()).hasSize(1);
        assertThat(doc.fields().get("passportPoint.1").values().getFirst().quote()).doesNotContain("Технические науки");
        doc.fields().values().forEach(f->f.values().forEach(e->{
            String original=e.page()==1?first:second;assertThat(original.substring(e.start(),e.end())).isEqualTo(e.quote());
        }));
    }
    @Test void doesNotInventDirectionsOutsideTheHeadingAndDoesNotBridgeUnreadablePages() {
        assertThat(PassportPoints.extract(List.of(new PassportPoints.Page(1,"1. Технические науки\n2. Иной список",true)))).isEmpty();
        var points=PassportPoints.extract(List.of(new PassportPoints.Page(1,"Направления исследований:\n1. Начало",true),new PassportPoints.Page(2,"",false),new PassportPoints.Page(3,"Продолжение\n2. Другой пункт",true)));
        assertThat(points).singleElement().satisfies(p->{assertThat(p.partial()).isTrue();assertThat(p.spans()).singleElement().satisfies(s->assertThat(s.page()).isEqualTo(1));});
    }
    @Test void repeatedPointNumberIsPreservedAsAmbiguousRatherThanOverwritten() {
        String text="Направления исследований:\n1. Первая формулировка\n1. Вторая формулировка\n";
        var service=new ExtractDocumentsService(bytes->new ReadDocument.Result(List.of(new ReadDocument.Page(1,text,"")),""));
        var field=service.extract(List.of(new ExtractDocuments.Input("passport.pdf","SPECIALTY_PASSPORT",new byte[]{1}))).documents().getFirst().fields().get("passportPoint.1");
        assertThat(field.status()).isEqualTo("требуется ручная проверка");assertThat(field.values()).hasSize(2);
    }
    @Test void pageRangeCutCannotMakeAnUnfinishedPointLookComplete() {
        String text="Направления исследований:\n1. Начало направления";
        var service=new ExtractDocumentsService(bytes->new ReadDocument.Result(List.of(new ReadDocument.Page(1,text,""),new ReadDocument.Page(2,"Продолжение направления","")),""));
        var field=service.extract(List.of(new ExtractDocuments.Input("passport.pdf","SPECIALTY_PASSPORT",new byte[]{1},1,1))).documents().getFirst().fields().get("passportPoint.1");
        assertThat(field.status()).isEqualTo("требуется ручная проверка");
        assertThat(field.values()).singleElement().satisfies(e->assertThat(e.page()).isEqualTo(1));
    }
}
