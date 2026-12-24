package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.defense.application.api.*;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,properties="pipeline.worker.enabled=false")
@ActiveProfiles("dev")
class CardCorrectionInheritanceTest {
    @Autowired CardCorrections corrections; @Autowired ExtractionArchive archive; @Autowired CreateDefenseUseCase defenses;

    @Test void reparsingSameFilesCarriesManualFactsAndReviewButNeverAChangedParticipant() {
        var f = fixture(false); var original = correct(f);
        var docs = f.source.card().documents().stream().map(d -> d.id().equals("doc-1")
                ? new ExtractDocuments.Document(d.id(), d.filename(), d.sha256(), d.kind(), d.status(), d.manualReview(), d.reasons(), d.fields(), d.pages(),
                    List.of(new ExtractDocuments.Participant("p1", "UNKNOWN", "REVIEW", Map.of())), d.remarks()) : d).toList();
        var next = archive.append(f.defense, card(docs, "Новая извлечённая тема"), List.of());
        var result = corrections.inheritReanalysis(f.defense, f.source.id(), next.id());
        assertThat(result.values()).containsEntry("identity.title", "Ручная тема").containsEntry("review.doc-1.reviewAuthor", "Исправленный автор");
        assertThat(result.values()).doesNotContainKey("participant.p1.name");
        assertThat(result.originalValues()).containsEntry("identity.title", "Новая извлечённая тема");
        assertThat(result.history()).singleElement().satisfies(r -> assertThat(r.inheritedFrom().snapshotId()).isEqualTo(f.source.id()));
        assertThat(corrections.inheritReanalysis(f.defense, f.source.id(), next.id())).isEqualTo(result);
        assertThat(corrections.find(f.defense, f.source.id())).isEqualTo(original);
    }

    @Test void reanalysisCannotTransferOverridesToReplacedFiles() {
        var f = fixture(false); correct(f);
        assertThatThrownBy(() -> corrections.inheritReanalysis(f.defense, f.source.id(), f.target.id())).isInstanceOf(IllegalArgumentException.class);
        assertThat(corrections.find(f.defense, f.target.id()).values()).isEmpty();
    }

    @Test void copiesOnlyUnchangedSourcesAndKeepsSourceJournalWithItsHumanAuthor() {
        var f=fixture(false);var old=correct(f);
        var inherited=corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"));
        assertThat(inherited.values()).containsEntry("identity.title","Ручная тема").containsEntry("participant.p1.name","Исправленное имя").containsEntry("review.doc-1.reviewAuthor","Исправленный автор");
        assertThat(inherited.values()).doesNotContainKeys("review.doc-3.reviewAuthor","participant.p3.name","participant.p4.name");
        assertThat(corrections.find(f.defense,f.source.id())).isEqualTo(old);
        assertThat(inherited.history()).singleElement().satisfies(r->{assertThat(r.actor()).isEqualTo("SYSTEM_COPY");assertThat(r.comment()).contains(f.source.id().toString(),"1");});
        assertThat(corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"))).isEqualTo(inherited);
    }
    @Test void laterHumanSetAndResetAreNeverOverwrittenByInheritanceOrItsRetry() {
        var f=fixture(false);correct(f);
        var edits=corrections.save(f.defense,f.target.id(),0,List.of(new CardCorrections.Change("review.doc-1.reviewAuthor","SET","Новый ручной автор"),new CardCorrections.Change("identity.title","SET","Новая ручная тема")),"Новые правки","Другой секретарь");
        corrections.save(f.defense,f.target.id(),edits.revision(),List.of(new CardCorrections.Change("identity.title","RESET",null)),"Отменена тема","Другой секретарь");
        var inherited=corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"));
        assertThat(inherited.values()).containsEntry("review.doc-1.reviewAuthor","Новый ручной автор").containsEntry("participant.p1.name","Исправленное имя").doesNotContainKey("identity.title");
        assertThat(corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"))).isEqualTo(inherited);
    }
    @Test void changedIdentitySourceDoesNotReceiveOldIdentityOverride() {
        var f=fixture(true);correct(f);
        var inherited=corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1"));
        assertThat(inherited.values()).containsEntry("participant.p1.name","Исправленное имя").doesNotContainKey("identity.title");
    }
    @Test void rejectsPretendingAChangedDocumentWasRetained() {
        var f=fixture(false);correct(f);
        assertThatThrownBy(()->corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-3"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(corrections.find(f.defense,f.target.id()).values()).isEmpty();
    }
    @Test void anEmptyTransferIsPinnedAndLaterSourceEditsCannotChangeAReplay() {
        var f=fixture(false);
        var first=corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"));
        assertThat(first.values()).isEmpty();
        assertThat(first.history()).singleElement().satisfies(r->{assertThat(r.changes()).isEmpty();assertThat(r.inheritedFrom().revision()).isZero();});
        correct(f);
        assertThat(corrections.inherit(f.defense,f.source.id(),f.target.id(),List.of("doc-1","doc-2"))).isEqualTo(first);
    }
    @Test void aLargeTransferHasOneAtomicRevisionAndDoesNotAdvanceOnReplay() {
        var fields=new HashSet<String>();var changes=new ArrayList<ru.mirea.dissertation.documents.domain.CardReview.Change>();
        for(int i=0;i<320;i++){String key="field-"+i;fields.add(key);changes.add(new ru.mirea.dissertation.documents.domain.CardReview.Change(key,ru.mirea.dissertation.documents.domain.CardReview.Operation.SET,"value-"+i));}
        var source=UUID.randomUUID();var review=ru.mirea.dissertation.documents.domain.CardReview.empty().inherit(0,fields,changes,source,3,"Перенос",java.time.Instant.EPOCH);
        assertThat(review.revision()).isEqualTo(1);assertThat(review.values()).hasSize(320);
        assertThat(review.history()).singleElement().satisfies(r->assertThat(r.changes()).hasSize(320));
        assertThat(review.inherit(1,fields,List.of(),source,9,"Повтор",java.time.Instant.EPOCH)).isSameAs(review);
    }
    private CardCorrections.Result correct(Fixture f){return corrections.save(f.defense,f.source.id(),0,List.of(
            new CardCorrections.Change("identity.title","SET","Ручная тема"),new CardCorrections.Change("participant.p1.name","SET","Исправленное имя"),
            new CardCorrections.Change("review.doc-1.reviewAuthor","SET","Исправленный автор"),new CardCorrections.Change("review.doc-3.reviewAuthor","SET","Старый заменённый автор"),
            new CardCorrections.Change("participant.p3.name","SET","Имя из заменённого документа")),"Сверено с оригиналом","Секретарь");}
    private Fixture fixture(boolean replaceIdentity) {
        var defense=defenses.create(new CreateDefenseCommand("test","Тест переноса",Degree.CANDIDATE,LocalDate.of(2027,1,1))).id();
        var review=doc("doc-1","SUPERVISOR_REVIEW","p1");var identity=doc("doc-2","ABSTRACT","");var removed=doc("doc-3","OPPONENT_REVIEW","p3");
        var base=archive.append(defense,card(List.of(review,identity,removed),"Исходная тема"),List.of());
        var next=archive.append(defense,card(replaceIdentity?List.of(review,doc("doc-4","ABSTRACT","")):List.of(review,identity,doc("doc-4","OPPONENT_REVIEW","p4")),replaceIdentity?"Иная тема":"Исходная тема"),List.of());
        return new Fixture(defense,base,next);
    }
    private ExtractDocuments.Card card(List<ExtractDocuments.Document> docs,String title){return new ExtractDocuments.Card("REVIEW",docs,Map.of(),Map.of("title",new ExtractDocuments.CanonicalField("MATCHED",title,"test",List.of())));}
    private ExtractDocuments.Document doc(String id,String kind,String person){var participants=person.isBlank()?List.<ExtractDocuments.Participant>of():List.of(new ExtractDocuments.Participant(person,"SUPERVISOR","REVIEW",Map.of()));
        return new ExtractDocuments.Document(id,id+".pdf",id+"-sha",kind,"READ",false,List.of(),Map.of(),List.of(new ExtractDocuments.PageText(1,"Исходный текст","","PDF_TEXT")),participants);}
    private record Fixture(UUID defense,DefenseExtractions.Snapshot source,DefenseExtractions.Snapshot target){}
}
