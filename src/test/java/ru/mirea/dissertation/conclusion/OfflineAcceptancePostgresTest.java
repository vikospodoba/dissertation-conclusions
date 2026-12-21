package ru.mirea.dissertation.conclusion;

import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.conclusion.application.port.ProjectRepository;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${TEST_DB_URL}","pipeline.worker.enabled=false","synthesis.worker.enabled=false"})
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class OfflineAcceptancePostgresTest {
    @Autowired ConclusionProjects projects;
    @Autowired CreateDefenseUseCase defenses;
    @Autowired ExtractionArchive archive;
    @Autowired ProjectRepository repository;
    @Test @Transactional void archivesOriginalBytesAndRetrievesTranscriptOnlyWithinItsDefense() throws Exception {
        var d=defenses.create(new CreateDefenseCommand("test","Тест аварийного принятия",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        var s=archive.append(d.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of()),List.of());
        var p=projects.generate(d.id(),s.id(),0,"Тест","");
        p=projects.save(d.id(),new Edit(p.version(),"Тест","Протокол заседания",List.of(),List.of(),List.of(),List.of(),
                new Policy("test",0,2,3,2,3,true,"Тестовые правила"),new Meeting(List.of(new Member("Один",true)),1,0,0,true,false,"Тестовое замечание.","Тестовый ответ.")));
        var bytes=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>Текст синтетического заключения для проверки хранения оригинала без изменения файла.</w:t></w:r></w:p></w:body></w:document>".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
        var accepted=projects.acceptOffline(d.id(),p.version(),"Тест","Принят вне приложения","accepted.docx",bytes.toByteArray(),true);
        assertThat(projects.current(d.id())).isEqualTo(accepted);
        assertThat(repository.offlineDocument(d.id(),accepted.version()).orElseThrow().content()).isEqualTo(bytes.toByteArray());
        assertThat(projects.docx(d.id(),accepted.version())).isEqualTo(bytes.toByteArray());
        String text="Тестовое замечание. Тестовый ответ. За — 1, против — 0, недействительных — 0. Присутствовали: 1.";
        var report=projects.compareTranscript(d.id(),text);
        assertThat(projects.transcriptReports(d.id())).contains(report);
        assertThat(projects.transcriptSource(d.id(),report.id())).isEqualTo(text);
        assertThatThrownBy(()->projects.transcriptSource(UUID.randomUUID(),report.id())).isInstanceOf(NoSuchElementException.class);
    }
}
