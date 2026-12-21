package ru.mirea.dissertation.pipeline;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.simple.JdbcClient;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.defense.application.api.*;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${TEST_DB_URL}","pipeline.worker.enabled=false"})
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class ExtractionJobPlanPostgresTest {
    @Autowired JobRepository jobs; @Autowired CreateDefenseUseCase defenses; @Autowired JdbcClient jdbc;
    @Test @Transactional void persistsRetainedPlanAcrossReadsAndRetryWithoutTouchingOtherJobs() {
        var defense=defenses.create(new CreateDefenseCommand("test","Тест плана",Degree.CANDIDATE,LocalDate.of(2027,1,1))).id();
        var input=new ExtractDocuments.Input("new.pdf","ABSTRACT",new byte[]{1,2,3});var key=UUID.randomUUID();
        var job=jobs.enqueue(defense,key,null,"test-digest",List.of(input),List.of("doc-1","doc-2"));
        assertThat(jobs.find(defense,job.id()).orElseThrow().retainedDocumentIds()).containsExactly("doc-1","doc-2");
        assertThat(jobs.enqueue(defense,key,null,"test-digest",List.of(input),List.of("doc-1","doc-2")).id()).isEqualTo(job.id());
        jdbc.sql("UPDATE extraction_jobs SET state='FAILED',attempts=1 WHERE id=:id").param("id",job.id()).update();
        assertThat(jobs.retry(defense,job.id()).retainedDocumentIds()).containsExactly("doc-1","doc-2");
        assertThat(jobs.inputs(job.id()).getFirst().content()).containsExactly(1,2,3);
    }
}
