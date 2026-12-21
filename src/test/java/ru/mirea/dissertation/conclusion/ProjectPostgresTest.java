package ru.mirea.dissertation.conclusion;
import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.conclusion.application.api.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${TEST_DB_URL}","pipeline.worker.enabled=false"})
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class ProjectPostgresTest {
    @Autowired ConclusionProjects projects;@Autowired CreateDefenseUseCase defenses;@Autowired ExtractionArchive archive;
    @Autowired JdbcClient jdbc;@Autowired AuditTrail audit;@Autowired ExtractionJobs jobs;@Autowired JobRepository jobRepository;
    @Autowired ru.mirea.dissertation.conclusion.application.port.SynthesisRepository synthesisRepository;
    @Test void storesSemanticInputAndDraftAndClaimsTheJobOnce(){
        var s=fixture();try{
            var source=new Source(s.id(),"doc","sha","test.pdf",2,"Предложен метод обработки сигнала.","PDF_TEXT");
            var input=new SynthesisInput(s.defenseId(),1,s.id(),0,"novelty","Научная новизна",false,List.of(new SynthesisSource("e1","novelty","Новизна",true,source)),"input-hash");
            UUID key=UUID.randomUUID();var j=synthesisRepository.enqueue(s.defenseId(),key,"request-hash",input,"Тест","Проверка");
            assertThat(synthesisRepository.enqueue(s.defenseId(),key,"request-hash",input,"Тест","Проверка").id()).isEqualTo(j.id());
            assertThat(synthesisRepository.find(s.defenseId(),j.id()).orElseThrow().input()).isEqualTo(input);
            assertThat(synthesisRepository.claim().orElseThrow().id()).isEqualTo(j.id());assertThat(synthesisRepository.claim()).isEmpty();
            var draft=new SectionSynthesis.Draft(List.of(new SynthesizedClaim("Предложен метод обработки сигнала.",List.of(new Citation("e1",source.quote())))),List.of(),List.of(new SectionSynthesis.Verification(1,"SUPPORTED","Есть цитата")),List.of(),"local-test","a".repeat(64),"prompt-1",12);
            synthesisRepository.finish(j.id(),"READY",draft,"");assertThat(synthesisRepository.find(s.defenseId(),j.id()).orElseThrow().draft()).isEqualTo(draft);
            synthesisRepository.applied(j.id(),2);assertThat(synthesisRepository.find(s.defenseId(),j.id()).orElseThrow().job().resultVersion()).isEqualTo(2);
        }finally{cleanup(s.defenseId());}
    }
    @Test void onlyOneConcurrentRevisionIsSavedAndJournalIsAtomic()throws Exception{
        var s=fixture();
        try(var pool=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);var tasks=new ArrayList<Future<String>>();
            for(int i=0;i<2;i++)tasks.add(pool.submit(()->{start.await();try{projects.generate(s.defenseId(),s.id(),0,"Проверяющий","Начало");return "saved";}catch(ProjectConflict e){return "conflict";}}));
            start.countDown();assertThat(List.of(tasks.get(0).get(15,TimeUnit.SECONDS),tasks.get(1).get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder("saved","conflict");
            var p=projects.current(s.defenseId());assertThat(projects.version(s.defenseId(),1)).isEqualTo(p);
            assertThat(audit.list(s.defenseId())).hasSize(1);assertThat(audit.list(s.defenseId()).getFirst().actor()).isEqualTo("Проверяющий");
        }finally{cleanup(s.defenseId());}
    }
    @Test void archiveIdempotencyAndStaleGuardAreTransactional(){
        var s=fixture();try{
            UUID operation=UUID.randomUUID();var card=s.card();
            var result=archive.appendOnce(s.defenseId(),operation,s.id(),card,List.of());
            assertThat(archive.appendOnce(s.defenseId(),operation,s.id(),card,List.of()).id()).isEqualTo(result.id());
            assertThatThrownBy(()->archive.appendOnce(s.defenseId(),UUID.randomUUID(),s.id(),card,List.of())).isInstanceOf(StaleDocumentSet.class);
            assertThat(archive.latest(s.defenseId()).orElseThrow().version()).isEqualTo(2);
        }finally{cleanup(s.defenseId());}
    }
    @Test void storesQueuedInputBytesAndReturnsSameJobForSameKey(){
        var s=fixture();try{
            byte[] bytes={1,2,3};var input=new ExtractDocuments.Input("test.pdf","ABSTRACT",bytes);UUID key=UUID.randomUUID();
            var job=jobs.enqueue(s.defenseId(),key,s.id(),List.of(input));
            assertThat(jobs.enqueue(s.defenseId(),key,s.id(),List.of(input)).id()).isEqualTo(job.id());
            var restored=jobRepository.inputs(job.id()).getFirst();assertThat(restored.content()).containsExactly(bytes);assertThat(restored.kind()).isEqualTo("ABSTRACT");
        }finally{cleanup(s.defenseId());}
    }
    @Test void statementEvidenceAndManualActorSurvivePostgresRoundTrip(){
        var s=fixture();try{
            var p=projects.generate(s.defenseId(),s.id(),0,"Проверяющий","Начало");
            p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий утверждений","Разметка",
                    List.of(new FactEdit("identity.applicant","Ручное основание",true)),
                    List.of(new SectionEdit("novelty","Ручной текст",true,List.of("identity.applicant"),
                            List.of(new ClaimEdit("statement","Ручной текст",true,List.of("identity.applicant"))))),
                    p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
            assertThat(projects.current(p.defenseId())).isEqualTo(p);
            var claim=p.sections().stream().filter(section->section.id().equals("novelty")).findFirst().orElseThrow().claims().getFirst();
            assertThat(claim.actor()).isEqualTo("Проверяющий утверждений");assertThat(claim.savedAt()).isNotNull();
            assertThat(claim.bases().getFirst().value()).isEqualTo("Ручное основание");
            assertThat(claim.bases().getFirst().sources()).isEmpty();
        }finally{cleanup(s.defenseId());}
    }
    private DefenseExtractions.Snapshot fixture(){
        var d=defenses.create(new CreateDefenseCommand("test","Проверка проекта",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        return archive.append(d.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of()),List.of());
    }
    private void cleanup(UUID defense){
        jdbc.sql("DELETE FROM extraction_jobs WHERE defense_id=:id").param("id",defense).update();
        jdbc.sql("DELETE FROM conclusion_project_versions WHERE defense_id=:id").param("id",defense).update();
        jdbc.sql("DELETE FROM defense_extractions WHERE defense_id=:id").param("id",defense).update();
        jdbc.sql("DELETE FROM defenses WHERE id=:id").param("id",defense).update();
        jdbc.sql("DELETE FROM local_audit WHERE defense_id=:id").param("id",defense).update();
    }
}
