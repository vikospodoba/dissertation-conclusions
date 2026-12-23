package ru.mirea.dissertation.councilcards.application.usecase;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.*;
import ru.mirea.dissertation.councilcards.application.port.*;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
class CouncilCardServiceTest {
    final UUID id=UUID.randomUUID(),snapshotId=UUID.randomUUID(),templateId=UUID.randomUUID();
    final CouncilBundle bundle=mock(CouncilBundle.class);final DefenseExtractions documents=mock(DefenseExtractions.class);final GetDefenseUseCase defenses=mock(GetDefenseUseCase.class);final TemplateCatalog templates=mock(TemplateCatalog.class);
    final ru.mirea.dissertation.conclusion.application.api.ConclusionProjects projects=mock(ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.class);
    final List<Card> versions=new ArrayList<>();CouncilCardService service;Profile profile;
    @BeforeEach void setup()throws Exception{
        profile=JsonMapper.builder().build().readValue(getClass().getResourceAsStream("/council/24.2.326.02/profile.json"),Profile.class);
        when(bundle.profile()).thenReturn(profile);when(bundle.template()).thenReturn(getClass().getResourceAsStream("/council/24.2.326.02/template.docx").readAllBytes());
        when(defenses.findById(id)).thenReturn(Optional.of(new DefenseResult(id,"24.2.326.02","Соискатель",Degree.CANDIDATE,LocalDate.of(2027,1,1))));
        when(templates.list()).thenReturn(List.of());when(templates.upload(anyString(),any(),eq("CANDIDATE"),eq("24.2.326.02"),anyString(),eq(""))).thenReturn(new TemplateCatalog.Entry(templateId,"sample.docx","hash","CANDIDATE","24.2.326.02","Секретарь",Instant.now(),"",List.of("fact.F011")));
        var repository=new CouncilCardRepository(){public Optional<Card> current(UUID i){return versions.isEmpty()?Optional.empty():Optional.of(versions.getLast());}public List<Card> history(UUID i){return List.copyOf(versions);}public Card append(Card c,int expected){if(versions.size()!=expected)throw new IllegalStateException("stale");versions.add(c);return c;}};
        service=new CouncilCardService(bundle,repository,documents,defenses,templates,projects);snapshot(List.of());
    }
    void snapshot(List<ExtractDocuments.Document> docs){var s=new DefenseExtractions.Snapshot(snapshotId,id,1,Instant.now(),"test",new ExtractDocuments.Card("READ",docs,Map.of(),Map.of()));when(documents.latest(id)).thenReturn(Optional.of(s));when(documents.find(id,snapshotId)).thenReturn(Optional.of(s));}
    ExtractDocuments.Document doc(String key,String kind,String sha,Map<String,ExtractDocuments.Field> fields){return new ExtractDocuments.Document(key,key+".pdf",sha,kind,"READ",true,List.of(),fields,List.of(new ExtractDocuments.PageText(1,"Тема А. Тема Б. Статья. Точная цитата.","","PDF_TEXT")),List.of());}
    ExtractDocuments.Field found(String value){return new ExtractDocuments.Field("FOUND",List.of(new ExtractDocuments.Evidence(value,1,value,0,value.length(),"PDF_TEXT")));}
    Cell cell(Card c,String code){return c.cells().stream().filter(x->x.code().equals(code)&&!x.detached()).findFirst().orElseThrow();}
    Card create(){return service.generate(id,snapshotId,0,"Секретарь");}
    Card save(Card before,boolean reviews,boolean publications,Change... edits){return service.save(id,new Edit(before.version(),"Секретарь",reviews,publications,List.of(edits)));}
    @Test void importsAll95DefinitionsAndLeavesExamplesAndCountsEmpty(){var c=create();assertThat(c.cells().stream().map(Cell::code).distinct()).hasSize(95);assertThat(profile.sources()).hasSize(15);assertThat(cell(c,"F011").value()).isEmpty();assertThat(cell(c,"F063").value()).isEmpty();assertThat(cell(c,"F076").value()).isEmpty();assertThat(cell(c,"F024").applicability()).isEqualTo("UNKNOWN");assertThat(service.checks(id)).anyMatch(f->f.code().equals("APPLICABILITY"));}
    @Test void preservesBothTitleVariantsAndExactAddresses(){snapshot(List.of(doc("a","ABSTRACT","sha-a",Map.of("title",found("Тема А"))),doc("b","DISSERTATION","sha-b",Map.of("title",found("Тема Б")))));var c=create();var title=cell(c,"F011");assertThat(title.value()).isEmpty();assertThat(title.candidates()).extracting(Candidate::value).containsExactly("Тема А","Тема Б");assertThat(title.candidates().getFirst().sources().getFirst()).satisfies(s->{assertThat(s.documentId()).isEqualTo("a");assertThat(s.snapshotId()).isEqualTo(snapshotId);assertThat(s.page()).isEqualTo(1);assertThat(s.quote()).isEqualTo("Тема А");});}
    @Test void manualValueAndCitationAreValidatedAndVersioned(){snapshot(List.of(doc("a","ABSTRACT","sha",Map.of())));var c=create();var title=cell(c,"F011");var s=new Source(null,"a",null,null,1,"Точная цитата",null,null);var saved=save(c,false,false,new Change(title.key(),"Исправленная тема",true,"YES",List.of(s)));assertThat(saved.version()).isEqualTo(2);assertThat(cell(saved,"F011").manual()).isTrue();assertThat(cell(saved,"F011").candidates().getFirst().sources().getFirst().sha256()).isEqualTo("sha");assertThat(cell(versions.getFirst(),"F011").value()).isEmpty();assertThat(service.generate(id,snapshotId,2,"Секретарь")).isSameAs(saved);}
    @Test void rejectsFabricatedQuotesAndStaleWrites(){snapshot(List.of(doc("a","ABSTRACT","sha",Map.of())));var c=create();var title=cell(c,"F011");assertThatThrownBy(()->save(c,false,false,new Change(title.key(),"Тема",true,"YES",List.of(new Source(null,"a",null,null,1,"Не существующая цитата",null,null))))).isInstanceOf(IllegalArgumentException.class);save(c,false,false);assertThatThrownBy(()->save(c,false,false)).isInstanceOf(IllegalStateException.class);assertThatThrownBy(()->service.generate(id,UUID.randomUUID(),2,"Секретарь")).isInstanceOf(IllegalStateException.class);}
    @Test void countsLogicalReviewsDeduplicatesCopiesAndSeparatesDissertationReviews(){snapshot(List.of(doc("r1","ABSTRACT_REVIEW","same",Map.of()),doc("r2","ABSTRACT_REVIEW","same",Map.of()),doc("r3","DISSERTATION_REVIEW","other",Map.of())));var c=create();assertThat(c.cells().stream().filter(x->x.code().equals("F052"))).hasSize(2);var saved=save(c,true,false);assertThat(cell(saved,"F063").value()).isEqualTo("1");assertThat(cell(saved,"F064").value()).isEqualTo("1");}
    @Test void publicationCountsRequireClassificationAndDoNotReplaceAllWorks(){snapshot(List.of(doc("a","ABSTRACT","sha",Map.of("publication.1",found("Статья")))));var c=create();var unknown=save(c,false,true);assertThat(cell(unknown,"F077").value()).isEmpty();var kind=cell(unknown,"F068");var topic=cell(unknown,"F075");var counted=save(unknown,false,true,new Change(kind.key(),"ARTICLE",true,"YES",List.of()),new Change(topic.key(),"YES",true,"YES",List.of()));assertThat(cell(counted,"F077").value()).isEqualTo("1");assertThat(cell(counted,"F078").value()).isEqualTo("1");assertThat(cell(counted,"F079").value()).isEqualTo("0");assertThat(cell(counted,"F076").value()).isEmpty();}
    @Test void replacedDocumentsKeepManualEditsAsUnconfirmedOldRecords(){var c=create();c=save(c,false,false,new Change(cell(c,"F011").key(),"Ручная тема",true,"YES",List.of()));var replacement=new DefenseExtractions.Snapshot(UUID.randomUUID(),id,2,Instant.now(),"test",new ExtractDocuments.Card("READ",List.of(doc("b","ABSTRACT","sha2",Map.of("title",found("Тема Б")))),Map.of(),Map.of()));when(documents.latest(id)).thenReturn(Optional.of(replacement));var updated=service.generate(id,replacement.id(),c.version(),"Секретарь");assertThat(cell(updated,"F011").value()).isEqualTo("Тема Б");assertThat(updated.cells()).anySatisfy(old->{assertThat(old.detached()).isTrue();assertThat(old.value()).isEqualTo("Ручная тема");assertThat(old.confirmed()).isFalse();});}
    @Test void refusesOtherCouncilAndTamperingWithIdentity(){when(defenses.findById(id)).thenReturn(Optional.of(new DefenseResult(id,"24.2.326.01","Другой совет",Degree.CANDIDATE,LocalDate.now())));assertThatThrownBy(this::create).isInstanceOf(IllegalArgumentException.class);when(defenses.findById(id)).thenReturn(Optional.of(new DefenseResult(id,"24.2.326.02","Соискатель",Degree.CANDIDATE,LocalDate.now())));var c=create();assertThatThrownBy(()->save(c,false,false,new Change(cell(c,"F001").key(),"подмена",true,"YES",List.of()))).isInstanceOf(IllegalArgumentException.class);}
    @Test void excludingRecordKeepsHistoryAndInvalidatesCounts(){snapshot(List.of(doc("r","ABSTRACT_REVIEW","sha",Map.of())));var c=save(create(),true,false);assertThat(cell(c,"F063").value()).isEqualTo("1");var record=cell(c,"F052");var excluded=service.removeRecord(id,c.version(),"Отзывы",record.instance(),"Секретарь");assertThat(excluded.reviewListComplete()).isFalse();assertThat(cell(excluded,"F063").value()).isEmpty();assertThat(excluded.cells()).noneMatch(x->x.instance().equals(record.instance()));assertThat(service.history(id).get(1).cells()).anyMatch(x->x.key().equals(record.key()));}
    @Test void exportUsesExactTemplateAndRecordsWithSources(){snapshot(List.of(doc("a","ABSTRACT","sha",Map.of("title",found("Тема А")))));var c=create();when(templates.fill(eq(templateId),anyMap(),anyList(),anyString())).thenAnswer(inv->{Map<String,String> values=inv.getArgument(1);List<String> notes=inv.getArgument(2);assertThat(values).containsEntry("fact.F011","Тема А");assertThat(values).containsKeys("fact.biography","fact.supervisor","fact.opponent1","fact.opponent2","publications");assertThat(notes).anyMatch(n->n.contains("Тема А")&&n.contains("стр. 1")&&n.contains("sha"));return new byte[]{1};});assertThat(service.docx(id,c.version())).containsExactly((byte)1);}
    @Test void exportKeepsSelectedWorksSeparateAndDoesNotRepeatEmptyReviewFields(){
        snapshot(List.of(doc("r1","ABSTRACT_REVIEW","sha1",Map.of()),doc("r2","ABSTRACT_REVIEW","sha2",Map.of()),doc("a","ABSTRACT","sha3",Map.of("publication.1",found("Статья")))));
        var c=create();c=save(c,false,false,
                new Change(cell(c,"F022").key(),"Иванов",false,"YES",List.of()),
                new Change(cell(c,"F023").key(),"Иван",false,"YES",List.of()),
                new Change(cell(c,"F024").key(),"Иванович",false,"YES",List.of()),
                new Change(cell(c,"F083").key(),"Выбранная работа",false,"YES",List.of()));
        when(templates.fill(eq(templateId),anyMap(),anyList(),anyString())).thenAnswer(inv->{
            Map<String,String> values=inv.getArgument(1);
            assertThat(values).containsEntry("fact.applicant","Иванов Иван Иванович").containsEntry("fact.F060","[не найдено]").containsEntry("publications","Выбранная работа");
            assertThat(values.get("fact.biography")).startsWith("Иванов Иван Иванович, ");
            return new byte[]{1};
        });
        assertThat(service.docx(id,c.version())).containsExactly((byte)1);
    }
    @Test void importsGroundedScientificClaimsWithoutOverwritingManualText(){
        snapshot(List.of(doc("a","ABSTRACT","sha",Map.of())));var c=create();
        var source=new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Source(snapshotId,"a","sha","a.pdf",1,"Точная цитата","PDF_TEXT");
        var basis=new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.ClaimBasis("novelty","fp","Точная цитата",List.of(source));
        var claim=new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Claim("claim","Предложен новый метод.","MODEL",false,List.of(basis),"Секретарь",Instant.now(),"model");
        var section=new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Section("novelty","Новизна","Предложен новый метод.",false,false,List.of("novelty"),List.of(claim));
        var p=new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project(id,snapshotId,0,1,"DRAFT","Секретарь",Instant.now(),"","",List.of(),List.of(section),List.of(),List.of(),null,null);
        when(projects.current(id)).thenReturn(p);var imported=service.importSections(id,c.version(),"Секретарь");assertThat(cell(imported,"F088").value()).isEqualTo("Предложен новый метод.");assertThat(cell(imported,"F088").confirmed()).isFalse();assertThat(cell(imported,"F088").candidates().getFirst().sources()).hasSize(1);
        assertThatThrownBy(()->service.importSections(id,imported.version(),"Секретарь")).isInstanceOf(IllegalArgumentException.class);
        when(projects.current(id)).thenReturn(new ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project(id,UUID.randomUUID(),0,1,"DRAFT","Секретарь",Instant.now(),"","",List.of(),List.of(section),List.of(),List.of(),null,null));
        assertThatThrownBy(()->service.importSections(id,imported.version(),"Секретарь")).isInstanceOf(IllegalStateException.class);
    }
}
