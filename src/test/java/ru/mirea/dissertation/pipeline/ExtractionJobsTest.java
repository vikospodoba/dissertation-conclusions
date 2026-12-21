package ru.mirea.dissertation.pipeline;
import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayOutputStream;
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
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.defense.application.api.*;
@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties="pipeline.worker.enabled=false")
@ActiveProfiles("dev")
class ExtractionJobsTest {
    @Autowired ExtractionJobs jobs;@Autowired JobRepository repository;@Autowired ExtractionArchive archive;
    @Autowired DefenseExtractions extractions;@Autowired CreateDefenseUseCase defenses;
    @Test void duplicateRequestHasOneJobAndDuplicateResultHasOneSnapshot()throws Exception{
        UUID defense=defense(),key=UUID.randomUUID();var inputs=inputs();var job=jobs.enqueue(defense,key,null,inputs);
        assertThat(jobs.enqueue(defense,key,null,inputs).id()).isEqualTo(job.id());
        jobs.runNext();var done=jobs.find(defense,job.id());assertThat(done.state()).isEqualTo("SUCCEEDED");
        var snapshot=extractions.latest(defense).orElseThrow();assertThat(snapshot.version()).isEqualTo(1);
        assertThat(extractions.saveOnce(defense,job.id(),null,inputs).id()).isEqualTo(snapshot.id());
        assertThat(extractions.latest(defense).orElseThrow().version()).isEqualTo(1);
        assertThatThrownBy(()->jobs.enqueue(defense,key,snapshot.id(),inputs)).isInstanceOf(IllegalStateException.class);
    }
    @Test void staleInputCannotBecomeLatest()throws Exception{
        UUID defense=defense();var j=jobs.enqueue(defense,UUID.randomUUID(),null,inputs());
        var external=archive.append(defense,new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of()),List.of());
        jobs.runNext();assertThat(jobs.find(defense,j.id()).state()).isEqualTo("STALE");
        assertThat(extractions.latest(defense).orElseThrow().id()).isEqualTo(external.id());
    }
    @Test void interruptedJobResumesFromStoredInput()throws Exception{
        UUID defense=defense();var j=jobs.enqueue(defense,UUID.randomUUID(),null,inputs());
        assertThat(repository.claim()).isPresent();jobs.recoverInterrupted();jobs.runNext();
        var done=jobs.find(defense,j.id());assertThat(done.state()).isEqualTo("SUCCEEDED");assertThat(done.attempts()).isEqualTo(2);
    }
    private UUID defense(){return defenses.create(new CreateDefenseCommand("test","Тест очереди",Degree.CANDIDATE,LocalDate.of(2027,1,1))).id();}
    private List<ExtractDocuments.Input> inputs()throws Exception{
        var bytes=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(bytes)){zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>Тюренков Алексей Алексеевич кандидат технических наук</w:t></w:r></w:p></w:body></w:document>".getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
        return List.of(new ExtractDocuments.Input("test.docx","ABSTRACT",bytes.toByteArray()));
    }
}
