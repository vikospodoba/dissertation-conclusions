package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.*;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;

class ExtendExtractionTest {
    @Test void preservesRetainedObjectsAndReadsOnlyNewInputsWithoutReusingRemovedIds() {
        var reads=new AtomicInteger();
        var service=new ExtractDocumentsService(bytes->{reads.incrementAndGet();assertThat(bytes).containsExactly(9);
            return new ReadDocument.Result(List.of(new ReadDocument.Page(1,"2.2.6. Тест\nНаправления исследований:\n1. Обработка сигналов.","")),"");});
        var kept=document("doc-1"); var removed=document("doc-9");
        var base=new Card("REVIEW",List.of(kept,removed),Map.of(),Map.of());
        var extended=service.extend(base,List.of("doc-1"),List.of(new Input("passport.pdf","SPECIALTY_PASSPORT",new byte[]{9})));
        assertThat(reads.get()).isEqualTo(1);
        assertThat(extended.documents()).extracting(Document::id).containsExactly("doc-1","doc-10");
        assertThat(extended.documents().getFirst()).isSameAs(kept);
        assertThat(base.documents()).containsExactly(kept,removed);
    }
    @Test void rejectsUnknownOrRepeatedRetainedIdsBeforeReadingNewFile() {
        var service=new ExtractDocumentsService(bytes->{throw new AssertionError("Must validate plan before reading");});
        var base=new Card("REVIEW",List.of(document("doc-1")),Map.of(),Map.of());
        for(var ids:List.of(List.of("unknown"),List.of("doc-1","doc-1")))
            assertThatThrownBy(()->service.extend(base,ids,List.of(new Input("new.pdf","ABSTRACT",new byte[]{9})))).isInstanceOf(IllegalArgumentException.class);
    }
    private Document document(String id){return new Document(id,"old.pdf","sha","ABSTRACT","READ",false,List.of(),Map.of(),List.of(new PageText(1,"Сохранённый текст","","OCR_TESSERACT")),List.of());}
}
