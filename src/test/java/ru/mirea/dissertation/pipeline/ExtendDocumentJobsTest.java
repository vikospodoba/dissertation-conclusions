package ru.mirea.dissertation.pipeline;

import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.defense.application.api.*;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,properties="pipeline.worker.enabled=false")
@ActiveProfiles("dev")
class ExtendDocumentJobsTest {
    @Autowired ExtractionJobs jobs; @Autowired JobRepository repository; @Autowired DefenseExtractions extractions;
    @Autowired CardCorrections corrections; @Autowired CreateDefenseUseCase defenses;

    @Test void appendsPassportAndCopiesManualOverridesOnceWhileKeepingOldSnapshot() throws Exception {
        var base=base();var defense=base.defenseId();var key=UUID.randomUUID();var inputs=addition();
        var oldReview=corrections.save(defense,base.id(),0,List.of(new CardCorrections.Change("identity.applicant","SET","Ручное исправление ФИО")),"Сверено","Секретарь");
        var job=jobs.enqueue(defense,key,base.id(),inputs,List.of("doc-1"));
        assertThat(jobs.enqueue(defense,key,base.id(),inputs,List.of("doc-1")).id()).isEqualTo(job.id());
        jobs.runNext();var done=jobs.find(defense,job.id());assertThat(done.state()).isEqualTo("SUCCEEDED");
        var next=extractions.find(defense,done.resultSnapshotId()).orElseThrow();
        assertThat(next.card().documents()).extracting(ExtractDocuments.Document::id).containsExactly("doc-1","doc-2");
        assertThat(next.card().documents().getFirst()).isEqualTo(base.card().documents().getFirst());
        assertThat(extractions.original(defense,next.id(),"doc-1").orElseThrow().content()).isEqualTo(extractions.original(defense,base.id(),"doc-1").orElseThrow().content());
        var inherited=corrections.find(defense,next.id());
        assertThat(inherited.values()).containsEntry("identity.applicant","Ручное исправление ФИО");
        assertThat(inherited.history()).singleElement().satisfies(r->{assertThat(r.actor()).isEqualTo("SYSTEM_COPY");assertThat(r.comment()).contains(base.id().toString());});
        assertThat(corrections.find(defense,base.id())).isEqualTo(oldReview);
        assertThat(extractions.extendOnce(defense,job.id(),base.id(),List.of("doc-1"),inputs).id()).isEqualTo(next.id());
        assertThat(corrections.inherit(defense,base.id(),next.id(),List.of("doc-1"))).isEqualTo(inherited);
        assertThat(extractions.latest(defense).orElseThrow().version()).isEqualTo(2);
    }
    @Test void staleAppendCannotOverwriteNewerBundle() throws Exception {
        var base=base();var job=jobs.enqueue(base.defenseId(),UUID.randomUUID(),base.id(),addition(),List.of("doc-1"));
        var newer=extractions.save(base.defenseId(),addition());
        jobs.runNext();assertThat(jobs.find(base.defenseId(),job.id()).state()).isEqualTo("STALE");
        assertThat(extractions.latest(base.defenseId()).orElseThrow().id()).isEqualTo(newer.id());
    }
    @Test void retainedPlanSurvivesWorkerRecoveryAndRetry() throws Exception {
        var base=base();var job=jobs.enqueue(base.defenseId(),UUID.randomUUID(),base.id(),addition(),List.of("doc-1"));
        assertThat(repository.claim()).hasValueSatisfying(j->assertThat(j.retainedDocumentIds()).containsExactly("doc-1"));
        jobs.recoverInterrupted();
        var recovered=repository.claim().orElseThrow();assertThat(recovered.retainedDocumentIds()).containsExactly("doc-1");
        repository.finish(recovered.id(),"FAILED",null,"Тестовый сбой");
        assertThat(jobs.retry(base.defenseId(),job.id()).retainedDocumentIds()).containsExactly("doc-1");
        jobs.runNext();var done=jobs.find(base.defenseId(),job.id());assertThat(done.state()).isEqualTo("SUCCEEDED");
        assertThat(done.attempts()).isEqualTo(3);assertThat(done.retainedDocumentIds()).containsExactly("doc-1");
        assertThat(extractions.find(base.defenseId(),done.resultSnapshotId()).orElseThrow().card().documents()).hasSize(2);
    }
    @Test void rejectsForeignIdsDuplicateIdsAndChangedPlanForSameRequestKey() throws Exception {
        var base=base();var inputs=addition();var defense=base.defenseId();var key=UUID.randomUUID();
        assertThatThrownBy(()->jobs.enqueue(defense,key,null,inputs,List.of("doc-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->jobs.enqueue(defense,key,base.id(),inputs,List.of("foreign"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->jobs.enqueue(defense,key,base.id(),inputs,List.of("doc-1","doc-1"))).isInstanceOf(IllegalArgumentException.class);
        var job=jobs.enqueue(defense,key,base.id(),inputs,List.of("doc-1"));
        assertThatThrownBy(()->jobs.enqueue(defense,key,base.id(),inputs,List.of())).isInstanceOf(IllegalStateException.class);
        jobs.runNext();assertThat(jobs.find(defense,job.id()).state()).isEqualTo("SUCCEEDED");
    }
    @Test void explicitReplacementKeepsUnchangedDocumentButDoesNotRebindReplacedOne() throws Exception {
        var defense=defense();var initial=new ArrayList<>(addition());initial.addAll(original());
        var base=extractions.save(defense,initial);
        var job=jobs.enqueue(defense,UUID.randomUUID(),base.id(),addition(),List.of("doc-2"));jobs.runNext();
        var done=jobs.find(defense,job.id());assertThat(done.state()).isEqualTo("SUCCEEDED");
        var next=extractions.find(defense,done.resultSnapshotId()).orElseThrow();
        assertThat(next.card().documents()).extracting(ExtractDocuments.Document::id).containsExactly("doc-2","doc-3");
        assertThat(extractions.find(defense,base.id()).orElseThrow().card().documents()).hasSize(2);
    }
    private UUID defense(){return defenses.create(new CreateDefenseCommand("test","Тест комплекта",Degree.CANDIDATE,LocalDate.of(2027,1,1))).id();}
    private DefenseExtractions.Snapshot base() throws Exception {return extractions.save(defense(),original());}
    private List<ExtractDocuments.Input> original() throws Exception {return List.of(input("abstract.docx","ABSTRACT","Иванов Иван Иванович кандидат технических наук"));}
    private List<ExtractDocuments.Input> addition() throws Exception {return List.of(input("passport.docx","SPECIALTY_PASSPORT","2.2.6. Тестовая специальность\nНаправления исследований:\n1. Обработка сигналов."));}
    private ExtractDocuments.Input input(String filename,String kind,String text) throws Exception {
        var bytes=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(bytes)){zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>"+text+"</w:t></w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
        return new ExtractDocuments.Input(filename,kind,bytes.toByteArray());
    }
}
