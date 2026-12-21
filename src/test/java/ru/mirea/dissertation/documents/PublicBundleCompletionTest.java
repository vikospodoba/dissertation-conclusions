package ru.mirea.dissertation.documents;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;
class PublicBundleCompletionTest {
    @Test void reanalyzesArchivedPublicTextAndChecksEveryNewCitationAgainstItsPage() throws Exception {
        Path path=Path.of("target/sample/tz-iteration-2-card.json");assumeTrue(Files.exists(path),"Public materials are not committed");
        var json=JsonMapper.builder().build();var root=json.readTree(Files.readString(path).replace("\uFEFF",""));
        var old=json.treeToValue(root.path("card"),ExtractDocuments.Card.class);
        var result=new ExtractDocumentsService(bytes->{throw new AssertionError("Reanalysis must not run OCR");}).reanalyze(old);
        var abstracts=result.documents().stream().filter(d->d.kind().equals("ABSTRACT")).toList();
        assertThat(abstracts).hasSize(1);assertThat(abstracts.getFirst().fields().keySet().stream().filter(k->k.matches("publication\\.\\d+")).count()).isEqualTo(10);
        for(String key:List.of("novelty","propositions","practicalSignificance","reliability","personalContribution"))
            assertThat(abstracts.getFirst().fields().get(key).values()).as(key).isNotEmpty();
        assertThat(abstracts.getFirst().fields().get("novelty").values()).allMatch(e->!e.quote().contains("Практическая значимость"));
        assertThat(abstracts.getFirst().fields().get("workplace").values()).isNotEmpty().allMatch(e->!e.quote().contains("Научный руководитель"));
        assertThat(result.documents().get(1).fields().get("personalContribution").values()).allMatch(e->!e.quote().contains("Апробация"));
        assertThat(result.documents().get(2).status()).isEqualTo("READ");
        assertThat(result.documents().get(2).fields().get("reviewDate").status()).isEqualTo("требуется ручная проверка");
        assertThat(result.documents().get(2).fields()).doesNotContainKeys("author","degree","position","organization");
        var report=new ArrayList<Map<String,Object>>();int count=0;
        for(var d:result.documents()) {
            for(var field:d.fields().values())for(var e:field.values()) {
                var p=d.pages().stream().filter(page->page.number()==e.page()).findFirst().orElseThrow();
                assertThat(p.text().substring(e.start(),e.end())).isEqualTo(e.quote());assertThat(e.method()).isEqualTo(p.method());count++;
            }
            report.add(Map.of("document",d.filename(),"id",d.id(),"status",d.status(),"missing",d.fields().entrySet().stream().filter(e->e.getValue().values().isEmpty()).map(Map.Entry::getKey).toList()));
        }
        Files.writeString(Path.of("target/sample/card-completion-report.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("documents",report,"checkedCitations",count,"card",result)));
        assertThat(result.documents().get(2).fields().get("reviewAuthor").values()).noneMatch(e->e.value().contains("Буханова")||e.value().contains("Тюренков"));
        assertThat(result.documents().get(7).fields().get("reviewAuthor").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("Михаил Ефимович Замарин");
        assertThat(result.documents().get(12).fields().get("reviewAuthor").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("Павлов Григорий Львович");
    }
}
