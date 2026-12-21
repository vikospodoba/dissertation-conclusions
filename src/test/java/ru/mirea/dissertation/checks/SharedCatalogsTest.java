package ru.mirea.dissertation.checks;

import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.checks.application.api.CheckRegistry;
import ru.mirea.dissertation.checks.application.api.CheckRegistry.*;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("dev")
class SharedCatalogsTest {
    @Autowired CheckRegistry registry;@Autowired TemplateCatalog templates;@Autowired ConclusionProjects projects;
    @Autowired CreateDefenseUseCase defenses;@Autowired ExtractionArchive archive;@Autowired JsonMapper json;
    static final LocalDate FROM=LocalDate.of(2026,1,1),DATE=LocalDate.of(2027,1,1),TO=LocalDate.of(2028,1,1);
    static String code(){return "test-"+UUID.randomUUID();}
    static Rule required(){return new Rule("applicant","Соискатель","REQUIRED","identity.applicant","","",List.of(),"EXACT",null,null,"Тестовое требование",true,false);}
    static Publish publish(String code,int expected,List<Rule> rules){return new Publish(code,expected,"Тестовые проверки","Тест","Тестовое основание",FROM,TO,"CANDIDATE","24.2.326.01","",rules,new PublicationPolicy(0,List.of()),new Voting(2,3,2,3));}
    static TemplateCatalog.Definition definition(String code,int expected,String level,UUID parent,List<String> required){return new TemplateCatalog.Definition(code,expected,level,parent,"CANDIDATE",level.equals("COUNCIL")?"24.2.326.01":"",FROM,TO,"Тест","Тестовое основание",required);}
    public static byte[] docx(String text)throws IOException{var out=new ByteArrayOutputStream();try(var z=new ZipOutputStream(out)){z.putNextEntry(new ZipEntry("word/document.xml"));z.write(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>"+text+"</w:t></w:r></w:p><w:sectPr/></w:body></w:document>").getBytes(StandardCharsets.UTF_8));z.closeEntry();}return out.toByteArray();}
    @Test void legacyTemplateMetadataWithoutHierarchyFieldsStillLoads()throws Exception{
        var flat=templates.upload("legacy-json.docx",docx("{{fact.identity.applicant}}"),"CANDIDATE","","Test","");
        var original=Map.of("id",flat.id(),"filename",flat.filename(),"sha256",flat.sha256(),"degree",flat.degree(),"council",flat.council(),"actor",flat.actor(),"createdAt",flat.createdAt(),"approvalBasis",flat.approvalBasis(),"placeholders",flat.placeholders());
        assertThat(json.readValue(json.writeValueAsBytes(original),TemplateCatalog.Entry.class)).isEqualTo(flat);
    }
    Project project(){var d=defenses.create(new CreateDefenseCommand("24.2.326.01","Тестовый Соискатель",Degree.CANDIDATE,DATE));var c=new ExtractDocuments.CanonicalField("MATCHED","Иванов Иван Иванович","test",List.of());var s=archive.append(d.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of("applicant",c)),List.of());return projects.generate(d.id(),s.id(),0,"Тест","Начало");}
    @Test void registryEditionsAreImmutableAndConcurrentPublicationHasOneWinner()throws Exception{
        var v=registry.publish(publish(code(),0,List.of(required())));assertThat(v.sha256()).hasSize(64);
        try(var pool=Executors.newFixedThreadPool(2)){var start=new CountDownLatch(1);var results=new ArrayList<Future<String>>();for(int i=0;i<2;i++)results.add(pool.submit(()->{start.await();try{registry.publish(publish(v.code(),1,List.of()));return "saved";}catch(IllegalStateException e){return "conflict";}}));start.countDown();assertThat(List.of(results.get(0).get(10,TimeUnit.SECONDS),results.get(1).get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder("saved","conflict");}
        assertThat(registry.find(v.id())).isEqualTo(v);assertThat(registry.find(v.id()).rules()).containsExactly(required());
    }
    @Test void pinnedRegistrySurvivesNewEditionAndDetachingRequiresAnExplicitReason(){
        var v=registry.publish(publish(code(),0,List.of(required())));var p=project();p=projects.selectRegistry(p.defenseId(),v.id(),p.version(),"Тест","Выбраны правила");
        assertThat(p.policy().registryVersion()).isEqualTo(v);assertThat(p.policy().confirmed()).isFalse();assertThat(p.meeting().openVoteConfirmed()).isFalse();
        registry.publish(publish(v.code(),1,List.of()));var pinned=p;assertThat(projects.current(p.defenseId()).policy().registryVersion()).isEqualTo(v);
        var report=projects.checkReport(p.defenseId(),p.version());assertThat(report.registryResults()).singleElement().satisfies(r->{assertThat(r.status()).isEqualTo("INSUFFICIENT_DATA");assertThat(r.registryVersion()).contains(v.sha256());});
        var altered=new Policy("",9,2,3,2,3,false,p.policy().basis(),p.policy().publicationRules(),false,v);
        assertThatThrownBy(()->projects.save(pinned.defenseId(),new Edit(pinned.version(),"Тест","Подмена",List.of(),List.of(),pinned.publications(),pinned.specialtyMappings(),altered,pinned.meeting()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->projects.detachRegistry(pinned.defenseId(),pinned.version(),"Тест","")).isInstanceOf(IllegalArgumentException.class);
        var detached=projects.detachRegistry(p.defenseId(),p.version(),"Тест","Отдельная настройка");assertThat(detached.policy().registryVersion()).isNull();assertThat(detached.policy().minimumPublications()).isEqualTo(v.publications().minimumPublications());assertThat(projects.version(p.defenseId(),p.version()).policy().registryVersion()).isEqualTo(v);
    }
    @Test void confirmationOfPinnedRulesCanBeSavedWithoutChangingTheRegistry(){
        var v=registry.publish(publish(code(),0,List.of(required())));var p=project();p=projects.selectRegistry(p.defenseId(),v.id(),p.version(),"Тест","Выбраны правила");var old=p.policy();
        var confirmed=new Policy(old.version(),old.minimumPublications(),old.quorumNumerator(),old.quorumDenominator(),old.voteNumerator(),old.voteDenominator(),true,old.basis(),old.publicationRules(),true,v);
        var saved=projects.save(p.defenseId(),new Edit(p.version(),"Тест","Проверены основания",List.of(new FactEdit("identity.applicant","Иванов Иван Иванович",true)),List.of(),p.publications(),p.specialtyMappings(),confirmed,p.meeting()));
        assertThat(saved.policy().confirmed()).isTrue();assertThat(projects.checkReport(saved.defenseId(),saved.version()).registryResults().getFirst().status()).isEqualTo("PASS");assertThat(registry.find(v.id())).isEqualTo(v);
    }
    @Test void scopeAndDatesAreCheckedBeforeBinding(){
        var v=registry.publish(new Publish(code(),0,"Иная область","Тест","Тест",FROM,TO,"DOCTOR","Другой совет","2.2.6",List.of(),new PublicationPolicy(0,List.of()),new Voting(2,3,2,3)));var p=project();
        assertThatThrownBy(()->projects.selectRegistry(p.defenseId(),v.id(),p.version(),"Тест","Выбор")).isInstanceOf(IllegalArgumentException.class);assertThat(projects.current(p.defenseId())).isEqualTo(p);
        var context=new Context("DOCTOR","Другой совет","2.2.6",TO.plusDays(1),List.of(),List.of(),List.of());assertThat(registry.applicability(v,context)).anyMatch(s->s.contains("дату"));
    }
    @Test void sourceDisagreementRetainsAllQuotesAndOnlyExplicitManualChoiceResolvesIt(){
        var r=new Rule("title","Тема","SOURCE_AGREEMENT","","","title",List.of("ABSTRACT","DISSERTATION"),"EXACT",null,null,"Тест",true,false);var v=registry.publish(publish(code(),0,List.of(r)));UUID s=UUID.randomUUID();
        var a=new Observation("title","a","ABSTRACT","a.pdf","Тема А","Цитата А",1,"a",s,"PDF_TEXT");var b=new Observation("title","b","DISSERTATION","b.pdf","Тема Б","Цитата Б",2,"b",s,"PDF_TEXT");
        var docs=List.of(new CheckRegistry.Document("a","ABSTRACT"),new CheckRegistry.Document("b","DISSERTATION"));
        var c=new Context("CANDIDATE","24.2.326.01","",DATE,List.of(new Value("identity.title","Тема А",true,List.of(a,b))),List.of(a,b),docs);
        assertThat(registry.evaluate(v,c).getFirst().status()).isEqualTo("FAIL");
        c=new Context(c.degree(),c.council(),c.specialty(),c.date(),List.of(new Value("identity.title","Тема А",true,List.of(a,b),true,"Секретарь",Instant.now())),c.originalValues(),docs);
        assertThat(registry.evaluate(v,c).getFirst()).satisfies(result->{assertThat(result.status()).isEqualTo("PASS");assertThat(result.message()).contains("Выбрано вручную","Секретарь");assertThat(result.inputs()).containsExactly(a,b);});
        c=new Context(c.degree(),c.council(),c.specialty(),c.date(),c.facts(),List.of(a),docs);assertThat(registry.evaluate(v,c).getFirst().status()).isEqualTo("INSUFFICIENT_DATA");
    }
    @Test void templateChainPinsParentsAndInheritsExactFileBytes()throws Exception{
        byte[] file=docx("{{fact.identity.applicant}} {{fact.identity.title}}");var root=templates.publish(definition(code(),0,"NORMATIVE",null,null),"test.docx",file);
        var university=templates.publish(definition(code(),0,"UNIVERSITY",root.id(),List.of()),null,null);var council=templates.publish(definition(code(),0,"COUNCIL",university.id(),List.of()),null,null);
        assertThat(templates.original(council.id())).isEqualTo(file);assertThat(council.requiredPlaceholders()).containsExactlyElementsOf(root.requiredPlaceholders());assertThat(templates.chain(council.id())).containsExactly(root,university,council);
        templates.publish(definition(root.code(),1,"NORMATIVE",null,null),"changed.docx",docx("{{fact.identity.applicant}}"));assertThat(templates.chain(council.id())).containsExactly(root,university,council);
        var p=project();p=projects.selectTemplate(p.defenseId(),council.id(),p.version(),"Тест","Цепочка");assertThat(projects.checkReport(p.defenseId(),p.version()).templateChain()).containsExactly(root,university,council);assertThat(projects.exportCard(p.defenseId(),p.version()).templateChain()).containsExactly(root,university,council);
    }
    @Test void replacementCannotDropParentMarkersAndHierarchyCannotSkipLevels()throws Exception{
        var root=templates.publish(definition(code(),0,"NORMATIVE",null,null),"base.docx",docx("{{fact.identity.applicant}}"));
        assertThatThrownBy(()->templates.publish(definition(code(),0,"UNIVERSITY",root.id(),List.of()),"replace.docx",docx("{{fact.identity.title}}"))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("метки");
        assertThatThrownBy(()->templates.publish(definition(code(),0,"COUNCIL",root.id(),null),null,null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Иерархия");
        assertThatThrownBy(()->templates.publish(definition(root.code(),0,"NORMATIVE",null,null),"test.docx",docx("{{fact.identity.applicant}}"))).isInstanceOf(IllegalStateException.class);
        var wrongDates=new TemplateCatalog.Definition(code(),0,"UNIVERSITY",root.id(),"CANDIDATE","",FROM.minusDays(1),TO,"Тест","Тест",null);
        assertThatThrownBy(()->templates.publish(wrongDates,null,null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void unapprovedAncestorBlocksCheckedProjectAndLegacyJsonIsStillReadable()throws Exception{
        var d=definition(code(),0,"NORMATIVE",null,null);var root=templates.publish(new TemplateCatalog.Definition(d.code(),0,d.level(),null,d.degree(),d.council(),FROM,TO,"Тест","",null),"test.docx",docx("{{fact.identity.applicant}}"));
        var child=templates.publish(definition(code(),0,"UNIVERSITY",root.id(),null),null,null);var p=project();p=projects.selectTemplate(p.defenseId(),child.id(),p.version(),"Тест","Рабочий образец");
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().startsWith("TEMPLATE_")&&f.status().equals("BLOCK"));
        String old=json.writeValueAsString(p.policy()).replace(",\"registryVersion\":null","");assertThat(json.readValue(old,Policy.class).registryVersion()).isNull();
        var flat=templates.upload("legacy.docx",docx("{{fact.identity.applicant}}"),"CANDIDATE","","Тест","");String oldTemplate=json.writeValueAsString(flat);var tree=json.readTree(oldTemplate);assertThat(tree.get("level").asText()).isEqualTo("LEGACY");
    }
}
