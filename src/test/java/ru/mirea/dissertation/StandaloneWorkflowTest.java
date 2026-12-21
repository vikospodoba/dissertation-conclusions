package ru.mirea.dissertation;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;

/** Real Spring MVC dispatch and application layers without opening network sockets. Synthetic documents only. */
@SpringBootTest(classes=DissertationConclusionsApplication.class, webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("dev")
class StandaloneWorkflowTest {
    @Autowired WebApplicationContext context;
    @Autowired JsonMapper json;
    @Autowired ExtractionJobs jobs;
    @Autowired ConclusionProjects projects;
    MockMvc mvc;
    @BeforeEach void setup() { mvc=MockMvcBuilders.webAppContextSetup(context).build(); }

    @Test void servesBothInterfacePagesAndReadsDocxTranscriptWithClearInputErrors() throws Exception {
        String home=mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getForwardedUrl();
        assertThat(home).isEqualTo("index.html");
        String page=mvc.perform(get("/project.html")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("offline-document","formalize-project","transcript-file").doesNotContain("вход через СИОУД будет добавлен");
        var response=mvc.perform(multipart("/api/v1/document-text/docx").file(new MockMultipartFile("file","transcript.docx","application/octet-stream",docx("Тестовое замечание. Ответ соискателя содержится в сохранённой стенограмме заседания."))))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsByteArray()).path("text").asText()).contains("Тестовое замечание.");
        mvc.perform(multipart("/api/v1/document-text/docx").file(new MockMultipartFile("file","invalid.pdf","application/octet-stream",new byte[]{1,2,3}))).andExpect(status().isBadRequest());
    }

    @Test void serverArchiveIsSearchablePaginatedAndRejectsBadBounds() throws Exception {
        String unique="Архив"+UUID.randomUUID();
        create(unique+" Первый", "2027-01-15"); create(unique+" Второй", "2027-01-16");
        var first=json.readTree(mvc.perform(get("/api/v1/defenses").param("query",unique).param("limit","1")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        var second=json.readTree(mvc.perform(get("/api/v1/defenses").param("query",unique.toLowerCase(Locale.ROOT)).param("limit","1").param("offset","1")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(first.size()).isOne(); assertThat(second.size()).isOne();
        assertThat(first.get(0).path("applicantName").asText()).endsWith("Второй");
        assertThat(second.get(0).path("applicantName").asText()).endsWith("Первый");
        mvc.perform(get("/api/v1/defenses").param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/defenses").param("offset","-1")).andExpect(status().isBadRequest());
        var escaped=json.readTree(mvc.perform(get("/api/v1/defenses").param("query","%_'")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(escaped.size()).isZero();
    }
    @Test void uploadCorrectionAppendProjectOfflineAcceptanceTranscriptAndImmutableExports() throws Exception {
        UUID defense=create("Синтетический Соискатель "+UUID.randomUUID(),"2027-02-01");
        String root="/api/v1/defenses/"+defense;
        byte[] source=docx("Синтетический документ для проверки автономного приложения. Работа выполнена в тестовой организации. Научная новизна: разработана тестовая модель.");
        var manifest=new MockMultipartFile("manifest","manifest.json","application/json",json.writeValueAsBytes(Map.of("requestKey",UUID.randomUUID(),"documents",List.of(Map.of("fileIndex",0,"kind","ABSTRACT")))));
        var upload=mvc.perform(multipart(root+"/extraction-jobs").file(new MockMultipartFile("files","abstract.docx","application/octet-stream",source)).file(manifest))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        UUID jobId=UUID.fromString(json.readTree(upload.getContentAsByteArray()).path("id").asText()); jobs.runNext();
        var job=jobs.find(defense,jobId); assertThat(job.state()).isEqualTo("SUCCEEDED");
        String snapshot=job.resultSnapshotId().toString();
        mvc.perform(put(root+"/document-extractions/"+snapshot+"/corrections").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("expectedRevision",0,"actor","Тестовый секретарь","comment","Сверено","changes",List.of(Map.of("fieldKey","identity.title","operation","SET","value","Ручная тема"))))))
                .andExpect(status().isOk());
        var appendManifest=new MockMultipartFile("manifest","manifest.json","application/json",json.writeValueAsBytes(Map.of("requestKey",UUID.randomUUID(),"expectedSnapshotId",snapshot,"retainedDocumentIds",List.of("doc-1"),"documents",List.of(Map.of("fileIndex",0,"kind","SPECIALTY_PASSPORT")))));
        var appended=mvc.perform(multipart(root+"/extraction-jobs").file(new MockMultipartFile("files","passport.docx","application/octet-stream",docx("Паспорт научной специальности 2.2.6. Тестовая специальность. Направления исследований:\n1. Разработка и исследование тестовых моделей."))).file(appendManifest))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        var appendJobId=UUID.fromString(json.readTree(appended.getContentAsByteArray()).path("id").asText()); jobs.runNext();
        var appendJob=jobs.find(defense,appendJobId); assertThat(appendJob.state()).isEqualTo("SUCCEEDED");
        snapshot=appendJob.resultSnapshotId().toString();
        var review=json.readTree(mvc.perform(get(root+"/document-extractions/"+snapshot+"/corrections")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(review.path("history").get(0).path("inheritedFrom").path("revision").asInt()).isOne();
        assertThat(review.path("history").get(0).path("inheritedFrom").path("snapshotId").asText()).isEqualTo(job.resultSnapshotId().toString());
        String base=root+"/conclusion-project";
        var generated=mvc.perform(post(base+"/generate").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("snapshotId",snapshot,"expectedVersion",0,"actor","Тестовый секретарь","reason","Проверка"))))
                .andExpect(status().isOk()).andReturn().getResponse();
        var p=json.readValue(generated.getContentAsByteArray(),Project.class);
        assertThat(p.facts()).anyMatch(f->f.key().equals("identity.title")&&f.value().equals("Ручная тема"));
        p=projects.save(defense,new Edit(p.version(),"Тестовый секретарь","Сведения заседания",List.of(),List.of(),p.publications(),p.specialtyMappings(),
                new Policy("test",0,2,3,2,3,true,"Только тестовый сценарий, не норматив"),
                new Meeting(List.of(new Member("Первый",true),new Member("Второй",true),new Member("Третий",true)),2,1,0,true,false,"Указано ограничение модели.","Расчёт приведён в приложении.")));
        byte[] acceptedDoc=docx("Тестовое заключение, принятое советом во время недоступности приложения. Этот текст должен выгружаться без изменения исходного DOCX.");
        var accepted=mvc.perform(multipart(base+"/offline-acceptance").file(new MockMultipartFile("file","accepted.docx","application/octet-stream",acceptedDoc))
                .param("expectedVersion",String.valueOf(p.version())).param("actor","Тестовый секретарь").param("reason","Проверка аварийного сценария").param("confirmed","true"))
                .andExpect(status().isOk()).andReturn().getResponse();
        var acceptedProject=json.readValue(accepted.getContentAsByteArray(),Project.class);
        var report=mvc.perform(post(base+"/transcript-comparison").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("text","Указано ограничение модели. Расчёт приведён в приложении. Присутствовали: 3. За — 2, против — 1, недействительных бюллетеней — 0."))))
                .andExpect(status().isOk()).andReturn().getResponse();
        var comparison=json.readValue(report.getContentAsByteArray(),TranscriptReport.class);
        assertThat(comparison.comparisons()).hasSize(6).allMatch(c->c.status().equals("FOUND"));
        var storedText=mvc.perform(get(base+"/transcript-comparison/"+comparison.id()+"/source")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(storedText).startsWith("Указано ограничение модели.");
        for(var item:comparison.comparisons()) for(var fragment:item.fragments()) assertThat(storedText.substring(fragment.start(),fragment.end())).isEqualTo(fragment.quote());
        mvc.perform(get("/api/v1/defenses/"+UUID.randomUUID()+"/conclusion-project/transcript-comparison/"+comparison.id()+"/source")).andExpect(status().isNotFound());
        mvc.perform(post(base+"/transition").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("expectedVersion",acceptedProject.version(),"actor","Тестовый секретарь","reason","Оформлено без ожидания стенограммы","action","FORMALIZE")))).andExpect(status().isOk());
        var done=projects.current(defense); assertThat(done.status()).isEqualTo("FORMALIZED");
        var registry=json.readTree(mvc.perform(get("/api/v1/defense-projects").param("query","Синтетический Соискатель")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(registry).anySatisfy(entry -> { assertThat(entry.path("defense").path("id").asText()).isEqualTo(defense.toString()); assertThat(entry.path("status").asText()).isEqualTo("FORMALIZED"); });
        var exported=mvc.perform(get(base+"/versions/"+done.version()+"/document.docx")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(exported.getContentAsByteArray()).isEqualTo(acceptedDoc);
        var card=json.readTree(mvc.perform(get(base+"/versions/"+done.version()+"/card.json")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(card.path("documents").path("card").path("documents").size()).isEqualTo(2);
        assertThat(card.path("project").path("meeting").path("forVotes").asInt()).isEqualTo(2);
        assertThat(card.path("currentCardCorrections").path("values").path("identity.title").asText()).isEqualTo("Ручная тема");
        mvc.perform(post(base+"/generate").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("snapshotId",snapshot,"expectedVersion",done.version(),"actor","Кто-то","reason","Изменение")))).andExpect(status().isConflict());
        assertThat(projects.version(defense,acceptedProject.version())).isEqualTo(acceptedProject);
    }
    private UUID create(String name,String date) throws Exception {
        var response=mvc.perform(post("/api/v1/defenses").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("councilCode","24.2.326.01","applicantName",name,"degree","CANDIDATE","scheduledDate",date))))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return UUID.fromString(json.readTree(response.getContentAsByteArray()).path("id").asText());
    }
    private static byte[] docx(String text) throws Exception {
        var bytes=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>"+text+"</w:t></w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
