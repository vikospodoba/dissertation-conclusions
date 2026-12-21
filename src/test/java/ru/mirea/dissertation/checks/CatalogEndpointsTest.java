package ru.mirea.dissertation.checks;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.nio.charset.StandardCharsets;
import java.util.*;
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
import ru.mirea.dissertation.checks.application.api.CheckRegistry.*;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("dev")
class CatalogEndpointsTest {
    @Autowired WebApplicationContext context;@Autowired JsonMapper json;@Autowired CreateDefenseUseCase defenses;
    @Autowired ExtractionArchive archive;@Autowired ConclusionProjects projects;MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).build();}
    @Test void catalogPageAndBothScriptsAreServed()throws Exception{
        String page=mvc.perform(get("/catalog.html")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("rules-form","template-form","Нормативный образец");
        assertThat(mvc.perform(get("/catalog.js")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("/api/v1/check-registry","/api/v1/conclusion-templates/versions");
    }
    @Test void registryPublicationRoundTripsNestedRulesAndRejectsStaleAndIncompleteRequests()throws Exception{
        var command=SharedCatalogsTest.publish(SharedCatalogsTest.code(),0,List.of(SharedCatalogsTest.required()));
        byte[] body=json.writeValueAsBytes(command);var response=mvc.perform(post("/api/v1/check-registry").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse();var v=json.readValue(response.getContentAsByteArray(),Version.class);
        assertThat(v.rules()).containsExactly(SharedCatalogsTest.required());assertThat(v.version()).isOne();assertThat(v.sha256()).hasSize(64);
        assertThat(mvc.perform(get("/api/v1/check-registry/"+v.id())).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).isEqualTo(response.getContentAsByteArray());
        mvc.perform(post("/api/v1/check-registry").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/check-registry").contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":0}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/check-registry/"+UUID.randomUUID())).andExpect(status().isNotFound());
        assertThat(mvc.perform(get("/api/v1/check-registry")).andExpect(status().isOk()).andReturn().getResponse().getHeader("Cache-Control")).contains("no-store");
    }
    @Test void projectSelectionAndReportExposeThePinnedEditionAndDetachmentIsVersioned()throws Exception{
        var v=json.readValue(mvc.perform(post("/api/v1/check-registry").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(SharedCatalogsTest.publish(SharedCatalogsTest.code(),0,List.of(SharedCatalogsTest.required()))))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(),Version.class);
        var defense=defenses.create(new CreateDefenseCommand("24.2.326.01","Тест API",Degree.CANDIDATE,SharedCatalogsTest.DATE));var s=archive.append(defense.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of()),List.of());var p=projects.generate(defense.id(),s.id(),0,"Тест","Начало");String base="/api/v1/defenses/"+defense.id()+"/conclusion-project";
        String select=json.writeValueAsString(Map.of("registryId",v.id(),"expectedVersion",p.version(),"actor","Тест","reason","Применено"));
        var selected=json.readTree(mvc.perform(post(base+"/registry").contentType(MediaType.APPLICATION_JSON).content(select)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());int revision=selected.path("version").asInt();assertThat(selected.path("policy").path("registryVersion").path("sha256").asText()).isEqualTo(v.sha256());
        mvc.perform(post(base+"/registry").contentType(MediaType.APPLICATION_JSON).content(select)).andExpect(status().isConflict());
        var report=json.readTree(mvc.perform(get(base+"/check-report").param("expectedVersion",String.valueOf(revision))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());assertThat(report.path("registryResults").get(0).path("status").asText()).isEqualTo("INSUFFICIENT_DATA");
        var invalid=json.writeValueAsString(Map.of("expectedVersion",revision,"actor","Тест","reason",""));mvc.perform(post(base+"/registry/detach").contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        var detach=json.writeValueAsString(Map.of("expectedVersion",revision,"actor","Тест","reason","Отдельная настройка"));mvc.perform(post(base+"/registry/detach").contentType(MediaType.APPLICATION_JSON).content(detach)).andExpect(status().isOk());assertThat(projects.current(defense.id()).policy().registryVersion()).isNull();assertThat(projects.version(defense.id(),revision).policy().registryVersion()).isEqualTo(v);
    }
    @Test void multipartTemplateEditionsCanInheritAndRejectMissingMarkers()throws Exception{
        byte[] file=SharedCatalogsTest.docx("{{fact.identity.applicant}}");var root=template(SharedCatalogsTest.definition(SharedCatalogsTest.code(),0,"NORMATIVE",null,null),file);
        var child=template(SharedCatalogsTest.definition(SharedCatalogsTest.code(),0,"UNIVERSITY",root.id(),List.of()),null);
        byte[] inherited=mvc.perform(get("/api/v1/conclusion-templates/"+child.id()+"/original")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();assertThat(inherited).isEqualTo(file);
        var chain=json.readTree(mvc.perform(get("/api/v1/conclusion-templates/"+child.id()+"/chain")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());assertThat(chain.size()).isEqualTo(2);assertThat(chain.get(0).path("id").asText()).isEqualTo(root.id().toString());
        var def=SharedCatalogsTest.definition(SharedCatalogsTest.code(),0,"UNIVERSITY",root.id(),List.of());mvc.perform(multipart("/api/v1/conclusion-templates/versions").file(new MockMultipartFile("definition","","application/json",json.writeValueAsBytes(def))).file(new MockMultipartFile("file","replace.docx","application/octet-stream",SharedCatalogsTest.docx("{{fact.identity.title}}")))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/conclusion-templates/versions").file(new MockMultipartFile("definition","","application/json",json.writeValueAsBytes(SharedCatalogsTest.definition(root.code(),0,"NORMATIVE",null,null)))).file(new MockMultipartFile("file","test.docx","application/octet-stream",inherited))).andExpect(status().isConflict());
    }
    private TemplateCatalog.Entry template(TemplateCatalog.Definition definition,byte[] content)throws Exception{
        var request=multipart("/api/v1/conclusion-templates/versions").file(new MockMultipartFile("definition","","application/json",json.writeValueAsBytes(definition)));if(content!=null)request.file(new MockMultipartFile("file","test.docx","application/octet-stream",content));return json.readValue(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(),TemplateCatalog.Entry.class);
    }
}
