package ru.mirea.dissertation.conclusion;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipInputStream;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.conclusion.application.api.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("dev")
class ConclusionProjectsTest {
    @Autowired ConclusionProjects projects;
    @Autowired CreateDefenseUseCase defenses;
    @Autowired ExtractionArchive archive;
    @Autowired CardCorrections corrections;
    @Autowired ru.mirea.dissertation.templates.application.api.TemplateCatalog templates;

    @Test void comparesExtractedSupervisorValuesInsteadOfDifferentSurroundingQuotesAndAcceptsCardCorrection() {
        var s = workplaceFixture(false);
        var p = projects.generate(s.defenseId(), s.id(), 0, "Проверяющий", "Источники");
        assertThat(p.facts()).filteredOn(f -> f.key().equals("supervisor")).singleElement().satisfies(f -> {
            assertThat(f.value()).isEqualTo("Сидоров Сидор Сидорович");
            assertThat(f.sources()).hasSize(2);
            assertThat(f.sources()).extracting(Source::quote).doesNotHaveDuplicates();
        });
        assertThat(p.facts()).filteredOn(f -> f.key().equals("workplace")).singleElement().extracting(Fact::value).isEqualTo("Институт связи");
        corrections.save(s.defenseId(), s.id(), 0, List.of(new CardCorrections.Change("identity.supervisor", "SET", "Сидоров С. С.")), "Сверено");
        p = projects.generate(s.defenseId(), s.id(), p.version(), "Проверяющий", "Ручной выбор в карточке");
        assertThat(p.facts()).filteredOn(f -> f.key().equals("supervisor")).singleElement().satisfies(f -> {
            assertThat(f.value()).isEqualTo("Сидоров С. С."); assertThat(f.manual()).isTrue(); assertThat(f.sources()).hasSize(2);
        });
    }

    @Test void preservesConflictingWorkplacesAsAddressableCandidatesUntilAReviewerChooses() {
        var s = workplaceFixture(true);
        var p = projects.generate(s.defenseId(), s.id(), 0, "Проверяющий", "Конфликт");
        assertThat(p.facts()).filteredOn(f -> f.key().equals("workplace")).singleElement().satisfies(f -> {
            assertThat(f.value()).isEmpty(); assertThat(f.sources()).hasSize(2);
        });
        assertThat(p.facts()).filteredOn(f -> f.key().startsWith("document.") && f.key().endsWith(".workplace"))
                .extracting(Fact::value).containsExactly("Институт связи", "Другой институт");
        corrections.save(s.defenseId(), s.id(), 0, List.of(new CardCorrections.Change("identity.workplace", "SET", "Институт связи")), "Выбор по оригиналу");
        p = projects.generate(s.defenseId(), s.id(), p.version(), "Проверяющий", "Проверка");
        assertThat(p.facts()).filteredOn(f -> f.key().equals("workplace")).singleElement().extracting(Fact::value).isEqualTo("Институт связи");
        assertThat(projects.version(p.defenseId(), 1).facts()).filteredOn(f -> f.key().equals("workplace")).singleElement().extracting(Fact::value).isEqualTo("");
    }

    private DefenseExtractions.Snapshot workplaceFixture(boolean conflict) {
        var base = fixture(); var docs = new ArrayList<ExtractDocuments.Document>();
        for (String kind : List.of("ABSTRACT", "DISSERTATION")) {
            String workplace = conflict && kind.equals("DISSERTATION") ? "Другой институт" : "Институт связи";
            String supervisor = kind.equals("ABSTRACT") ? "Сидоров Сидор Сидорович" : "Сидоров\nСидор Сидорович";
            var fields = new LinkedHashMap<String, ExtractDocuments.Field>();
            for (var entry : Map.of("workplace", workplace, "supervisor", supervisor).entrySet()) {
                String quote = kind + ": " + entry.getValue() + ". Исходный контекст.";
                fields.put(entry.getKey(), new ExtractDocuments.Field("найдено", List.of(new ExtractDocuments.Evidence(entry.getValue(), 1, quote, 0, quote.length(), "PDF_TEXT"))));
            }
            docs.add(new ExtractDocuments.Document(kind, kind + ".pdf", "sha-" + kind, kind, "READ", false, List.of(), fields,
                    List.of(new ExtractDocuments.PageText(1, "Текст", "", "PDF_TEXT")), List.of()));
        }
        return archive.append(base.defenseId(), new ExtractDocuments.Card("REVIEW", docs, Map.of(), base.card().canonicalFields()), List.of());
    }

    @Test void distinguishesMissingMeetingRosterFromAnActualZeroAttendanceInUploadedTemplate() throws Exception {
        var snapshot=fixture();var p=projects.generate(snapshot.defenseId(),snapshot.id(),0,"Автор","Черновик");
        var bytes=new java.io.ByteArrayOutputStream();
        try(var zip=new java.util.zip.ZipOutputStream(bytes)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
            zip.write(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body>"
                    +"<w:p><w:r><w:t>Совет: {{meeting.total}}. Присутствовали: {{meeting.present}}.</w:t></w:r></w:p><w:sectPr/></w:body></w:document>").getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
        }
        var template=templates.upload("working.docx",bytes.toByteArray(),"CANDIDATE","24.2.326.01","Автор","");
        p=projects.selectTemplate(p.defenseId(),template.id(),p.version(),"Автор","Рабочая форма");
        String text;
        try(var zip=new ZipInputStream(new ByteArrayInputStream(projects.docx(p.defenseId(),p.version())))) {zip.getNextEntry();text=new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
        assertThat(text).contains("Совет: [не введено]. Присутствовали: [не введено].");
        var meeting=new Meeting(List.of(new Member("Участник",false)),null,null,null,false,false,"","");
        p=projects.save(p.defenseId(),new Edit(p.version(),"Автор","Введён состав",List.of(),List.of(),p.publications(),p.specialtyMappings(),p.policy(),meeting));
        try(var zip=new ZipInputStream(new ByteArrayInputStream(projects.docx(p.defenseId(),p.version())))) {zip.getNextEntry();text=new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
        assertThat(text).contains("Совет: 1. Присутствовали: 0.");
    }

    @Test void preservesManualTextAndInvalidatesConfirmationsOnChangedInput() {
        var snapshot=fixture(); var p=projects.generate(snapshot.defenseId(),snapshot.id(),0,"Секретарь","Начало");
        var facts=p.facts().stream().map(f->new FactEdit(f.key(),f.key().equals("identity.title")?"Ручная тема":f.value(),!f.value().isBlank())).toList();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Секретарь","Правка",facts,
                List.of(new SectionEdit("novelty","Ручной абзац",true,List.of("identity.title"))),List.of(),List.of(),p.policy(),p.meeting()));
        assertThat(p.sections().stream().filter(s->s.id().equals("novelty")).findFirst().orElseThrow().confirmed()).isTrue();
        corrections.save(p.defenseId(),p.snapshotId(),0,List.of(new CardCorrections.Change("identity.title","SET","Новая тема в карточке")),"Проверено");
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("STALE_INPUTS"));
        p=projects.generate(p.defenseId(),p.snapshotId(),p.version(),"Секретарь","Новая карточка");
        var title=p.facts().stream().filter(f->f.key().equals("identity.title")).findFirst().orElseThrow();
        assertThat(title.value()).isEqualTo("Ручная тема"); assertThat(title.inputValue()).isEqualTo("Новая тема в карточке"); assertThat(title.confirmed()).isFalse();
        var section=p.sections().stream().filter(s->s.id().equals("novelty")).findFirst().orElseThrow();
        assertThat(section.text()).isEqualTo("Ручной абзац"); assertThat(section.confirmed()).isFalse();
        assertThat(projects.history(p.defenseId())).hasSize(3);
    }
    @Test void acceptedVersionIsImmutableAndReopeningRequiresReasonAndResetsBallot() {
        var p=ready();
        p=projects.transition(p.defenseId(),p.version(),"CHECK","Проверяющий","Проверено");
        var m=p.meeting();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Открытое голосование",List.of(),List.of(),p.publications(),p.specialtyMappings(),p.policy(),
                new Meeting(m.members(),m.forVotes(),m.againstVotes(),m.invalidVotes(),true,true,m.remarks(),m.responses())));
        assertThat(p.status()).isEqualTo("PROJECT_CHECKED");assertThat(p.meeting().openVoteConfirmed()).isTrue();
        var accepted=projects.transition(p.defenseId(),p.version(),"ACCEPT","Проверяющий","Решение принято");
        var report=projects.compareTranscript(p.defenseId(),"Текст стенограммы: Исходное значение applicant");
        assertThat(report.acceptedVersion()).isEqualTo(accepted.version());
        assertThat(projects.transcriptReports(p.defenseId())).contains(report);
        assertThat(projects.current(p.defenseId())).isEqualTo(accepted);
        assertThat(report.findings()).anyMatch(f->f.status().equals("REQUIRES_REVIEW"));
        assertThatThrownBy(()->projects.generate(accepted.defenseId(),accepted.snapshotId(),accepted.version(),"Кто-то","Обновить")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->projects.mappingSuggestions(accepted.defenseId(),accepted.version(),"passport")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->projects.transition(accepted.defenseId(),accepted.version(),"REOPEN","Проверяющий","")).isInstanceOf(IllegalArgumentException.class);
        var reopened=projects.transition(p.defenseId(),accepted.version(),"REOPEN","Проверяющий","Исправление после заседания");
        assertThat(reopened.status()).isEqualTo("DRAFT");assertThat(reopened.meeting().members()).isEmpty();
        assertThat(projects.version(p.defenseId(),accepted.version())).isEqualTo(accepted);
    }
    @Test void refusesIncompleteAcceptanceAndConcurrentSave() {
        var s=fixture();var p=projects.generate(s.defenseId(),s.id(),0,"Проверяющий","");
        assertThatThrownBy(()->projects.transition(p.defenseId(),p.version(),"CHECK","Проверяющий","")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->projects.transition(p.defenseId(),p.version(),"ACCEPT","Проверяющий","Принято")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->projects.generate(p.defenseId(),p.snapshotId(),0,"Проверяющий","")).isInstanceOf(ProjectConflict.class);
    }
    @Test void duplicatePublicationsAreBlockedAndEvenOtherCategoryNeedsTraceableSource() {
        var p=ready();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Публикации",List.of(),List.of(),List.of(
                new Publication("a","Статья А, 2026","QUALIFYING","identity.title",true),
                new Publication("b","статья а 2026","QUALIFYING","identity.title",true)),p.specialtyMappings(),p.policy(),p.meeting()));
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("DUPLICATE_PUBLICATION"));
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Прочие",List.of(),List.of(),List.of(
                new Publication("a","Прочая публикация","OTHER","identity.title",true)),p.specialtyMappings(),p.policy(),p.meeting()));
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("PUBLICATION_REVIEW"));
        assertThat(projects.checks(p.defenseId())).filteredOn(f->f.calculation()!=null).allSatisfy(f->{
            assertThat(f.calculation().counted()).isZero();
            assertThat(f.calculation().uncertainPublicationIds()).containsExactly("a");
        });
    }
    @Test void docxContainsNativeStylesFootnotesAndEscapedUserText() throws Exception {
        var p=ready();byte[] data=projects.docx(p.defenseId(),p.version());
        var parts=new HashMap<String,String>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(data))) { for(var e=zip.getNextEntry();e!=null;e=zip.getNextEntry()) parts.put(e.getName(),new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)); }
        assertThat(parts).containsKeys("word/document.xml","word/styles.xml","word/footnotes.xml");
        assertThat(parts.get("word/document.xml")).contains("Рабочий проект заключения","w:footnoteReference","&amp;");
        assertThat(parts.get("word/footnotes.xml")).contains("Проверяющий");
    }
    @Test void negativeVoteStopsEditingAndDoesNotLoseCard() {
        var p=ready();var m=p.meeting();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Отрицательное голосование",List.of(),List.of(),p.publications(),p.specialtyMappings(),p.policy(),
                new Meeting(m.members(),1,2,0,true,false,"","")));
        var negative=projects.transition(p.defenseId(),p.version(),"RECORD_BALLOT","Проверяющий","Порог не достигнут");
        assertThat(negative.status()).isEqualTo("NEGATIVE_VOTE");
        assertThatThrownBy(()->projects.generate(negative.defenseId(),negative.snapshotId(),negative.version(),"Проверяющий","")).isInstanceOf(IllegalStateException.class);
        assertThat(corrections.find(negative.defenseId(),negative.snapshotId()).originalValues()).containsKey("identity.title");
    }
    @Test void changingConfirmedBasisInvalidatesUntouchedConfirmedParagraph() {
        var p=ready();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Изменено основание",List.of(new FactEdit("identity.title","Новая проверенная тема",true)),
                p.sections().stream().map(s->new SectionEdit(s.id(),s.text(),s.confirmed(),s.bases())).toList(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
        assertThat(p.sections()).allMatch(s->!s.confirmed());
    }
    @Test void formalizationFreezesTextAndDoesNotRequireTranscript() {
        var draft=ready(); var bytes=projects.docx(draft.defenseId(),draft.version());
        var accepted=projects.acceptOffline(draft.defenseId(),draft.version(),"Секретарь","Принят вне приложения", "accepted.docx",bytes,true);
        var done=projects.transition(accepted.defenseId(),accepted.version(),"FORMALIZE","Секретарь","Подготовлено к подписанию");
        assertThat(done.status()).isEqualTo("FORMALIZED");
        assertThat(done.sections()).isEqualTo(accepted.sections());
        assertThat(projects.docx(done.defenseId(),done.version())).isEqualTo(bytes);
        assertThat(projects.compareTranscript(done.defenseId(),"За — 2, против — 1, недействительных — 0.").acceptedVersion()).isEqualTo(accepted.version());
        assertThat(projects.current(done.defenseId())).isEqualTo(done);
        assertThatThrownBy(()->projects.save(done.defenseId(),new Edit(done.version(),"Секретарь","",List.of(),List.of(),done.publications(),done.specialtyMappings(),done.policy(),done.meeting()))).isInstanceOf(IllegalStateException.class);
    }
    @Test void offlineAcceptancePreservesExactFileAndRequiresExplicitDecisionAndCorrectBallot() {
        var draft=ready(); byte[] file=projects.docx(draft.defenseId(),draft.version());
        assertThatThrownBy(()->projects.acceptOffline(draft.defenseId(),draft.version(),"Секретарь","Принят вне приложения","accepted.docx",file,false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->projects.acceptOffline(draft.defenseId(),draft.version(),"Секретарь","Принят вне приложения","accepted.docx",new byte[]{1,2,3},true)).isInstanceOf(IllegalArgumentException.class);
        assertThat(projects.current(draft.defenseId())).isEqualTo(draft);
        var accepted=projects.acceptOffline(draft.defenseId(),draft.version(),"Секретарь","Принят вне приложения","accepted.docx",file,true);
        assertThat(accepted.status()).isEqualTo("ACCEPTED");
        assertThat(accepted.reason()).contains("SHA-256", "accepted.docx");
        assertThat(projects.docx(accepted.defenseId(),accepted.version())).isEqualTo(file);
        assertThat(projects.version(draft.defenseId(),draft.version())).isEqualTo(draft);
        assertThat(projects.exportCard(accepted.defenseId(),accepted.version()).project()).isEqualTo(accepted);
        assertThatThrownBy(()->projects.acceptOffline(accepted.defenseId(),accepted.version(),"Секретарь","Повтор","accepted.docx",file,true)).isInstanceOf(IllegalStateException.class);
        var empty=fixture();var missing=projects.generate(empty.defenseId(),empty.id(),0,"Секретарь","");
        assertThatThrownBy(()->projects.acceptOffline(missing.defenseId(),missing.version(),"Секретарь","Принят вне приложения","accepted.docx",file,true)).isInstanceOf(IllegalStateException.class);
    }
    private Project ready() {
        var s=fixtureWithPassport();var p=projects.generate(s.defenseId(),s.id(),0,"Проверяющий","");
        var facts=p.facts().stream().map(f->new FactEdit(f.key(),f.value().isBlank()?"Проверенное значение":f.value(),true)).toList();
        var sections=p.sections().stream().map(sec->new SectionEdit(sec.id(),"Проверенный текст & исходные основания",true,List.of("identity.title"))).toList();
        var a=p.facts().stream().filter(f->f.key().equals("document.abstract.propositions")).findFirst().orElseThrow();
        var b=p.facts().stream().filter(f->f.key().equals("document.passport.passportPoint.1")).findFirst().orElseThrow();
        return projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Сверка",facts,sections,List.of(),
                List.of(new Mapping(a.value(),a.key(),b.value(),b.key(),a.value(),a.fingerprint(),b.fingerprint(),true)),
                new Policy("ignored",0,2,3,2,3,true,"Тестовое правило, только для проверки сценария"),
                new Meeting(List.of(new Member("Один",true),new Member("Два",true),new Member("Три",true)),2,1,0,true,false,"","")));
    }
    private DefenseExtractions.Snapshot fixtureWithPassport() {
        var base=fixture();var canonical=new LinkedHashMap<>(base.card().canonicalFields());
        canonical.put("specialty",new ExtractDocuments.CanonicalField("MATCHED","2.2.6. Тестовая специальность","test",List.of()));
        String text="1. Обработка сигналов антенных решёток";
        var evidence=new ExtractDocuments.Evidence(text,1,text,0,text.length(),"PDF_TEXT");
        var fields=new LinkedHashMap<String,ExtractDocuments.Field>();
        fields.put("passportPoint.1",new ExtractDocuments.Field("найдено",List.of(evidence)));
        String code="2.2.6. Тестовая специальность";
        fields.put("passportSpecialty",new ExtractDocuments.Field("найдено",List.of(new ExtractDocuments.Evidence(code,1,code,text.length()+1,text.length()+1+code.length(),"PDF_TEXT"))));
        var abstractDoc=new ExtractDocuments.Document("abstract","abstract.pdf","sha-a","ABSTRACT","READ",false,List.of(),Map.of("propositions",new ExtractDocuments.Field("найдено",List.of(evidence))),List.of(new ExtractDocuments.PageText(1,text,"","PDF_TEXT")),List.of());
        var passport=new ExtractDocuments.Document("passport","passport.pdf","sha-p","SPECIALTY_PASSPORT","READ",false,List.of(),fields,List.of(new ExtractDocuments.PageText(1,text+"\n"+code,"","PDF_TEXT")),List.of());
        return archive.append(base.defenseId(),new ExtractDocuments.Card("REVIEW",List.of(abstractDoc,passport),Map.of(),canonical),List.of());
    }
    @Test void suggestionsDoNotSaveOrApproveMappingsAndManualChangeInvalidatesPinnedLink() {
        var p=ready();int historySize=projects.history(p.defenseId()).size();
        var report=projects.mappingSuggestions(p.defenseId(),p.version(),"passport");
        assertThat(report.suggestions()).isNotEmpty();
        assertThat(report.suggestions()).allMatch(s->!s.mapping().confirmed());
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
        assertThat(projects.history(p.defenseId())).hasSize(historySize);
        var original=p;String source=p.specialtyMappings().getFirst().sourceKey();
        p=projects.save(p.defenseId(),new Edit(p.version(),"Автор","Исправлено положение",List.of(new FactEdit(source,"Исправленное положение",true)),List.of(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
        assertThat(p.specialtyMappings().getFirst().confirmed()).isFalse();
        assertThat(projects.version(p.defenseId(),original.version()).specialtyMappings().getFirst().confirmed()).isTrue();
        assertThat(projects.checkReport(p.defenseId(),p.version()).specialtyMappings()).containsExactlyElementsOf(p.specialtyMappings());
        var id=p.defenseId();
        assertThatThrownBy(()->projects.mappingSuggestions(id,original.version(),"passport")).isInstanceOf(ProjectConflict.class);
    }
    @Test void publicationRuleChangesCreateNewVersionAndInvalidateCheckedProject() {
        var p=ready();var legacy=p;
        var rule=new PublicationRule("test-only","Тестовый минимум",List.of("JOURNAL"),0,"APPLIES","Тестовая защита","Тестовая таблица, не норматив");
        var policy=new Policy("client-version-ignored",null,2,3,2,3,true,"Тестовое основание",List.of(rule),true);
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Таблица правил",List.of(),List.of(),p.publications(),p.specialtyMappings(),policy,p.meeting()));
        var pinned=p;
        var report=projects.checkReport(p.defenseId(),p.version());
        assertThat(report.projectVersion()).isEqualTo(p.version());
        assertThat(report.policy()).isEqualTo(p.policy());
        assertThat(report.snapshotId()).isEqualTo(p.snapshotId());
        assertThat(report.facts()).extracting(Fact::key).contains("identity.specialty","document.passport.passportSpecialty","document.abstract.propositions","document.passport.passportPoint.1");
        assertThat(p.policy().version()).startsWith("local-");
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("PUBLICATIONS_test-only")&&f.status().equals("PASS"));
        p=projects.transition(p.defenseId(),p.version(),"CHECK","Проверяющий","");
        var changed=new PublicationRule(rule.id(),rule.label(),rule.categories(),2,rule.applicability(),rule.applicabilityReason(),rule.basis());
        policy=new Policy(p.policy().version(),null,2,3,2,3,true,"Тестовое основание",List.of(changed),true);
        p=projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Новая редакция таблицы",List.of(),List.of(),p.publications(),p.specialtyMappings(),policy,p.meeting()));
        assertThat(p.status()).isEqualTo("DRAFT");
        var updatedId=p.defenseId();
        assertThatThrownBy(()->projects.checkReport(updatedId,pinned.version())).isInstanceOf(ProjectConflict.class);
        assertThat(p.policy().version()).isNotEqualTo(pinned.policy().version());
        assertThat(projects.version(p.defenseId(),pinned.version()).policy()).isEqualTo(pinned.policy());
        assertThat(projects.version(p.defenseId(),legacy.version()).policy().publicationRules()).isEmpty();
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("PUBLICATIONS_test-only")&&f.status().equals("FAIL"));
        var id=p.defenseId();int version=p.version();
        assertThatThrownBy(()->projects.transition(id,version,"CHECK","Проверяющий","")).isInstanceOf(IllegalStateException.class);
    }
    @Test void replacingBundleBlocksOldProjectUntilInputsAreRefreshed() {
        var p = ready();
        var old = archive.find(p.defenseId(), p.snapshotId()).orElseThrow();
        var newer = archive.append(p.defenseId(), old.card(), List.of());
        assertThat(projects.checks(p.defenseId())).anyMatch(f -> f.code().equals("STALE_INPUTS") && f.status().equals("BLOCK"));
        assertThatThrownBy(() -> projects.transition(p.defenseId(), p.version(), "CHECK", "Секретарь", "Проверено"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> projects.synthesisInput(p.defenseId(), "novelty", p.version()))
                .isInstanceOf(ProjectConflict.class);
        assertThatThrownBy(() -> projects.mappingSuggestions(p.defenseId(), p.version(), "passport"))
                .isInstanceOf(ProjectConflict.class);
        assertThatThrownBy(() -> projects.generate(p.defenseId(), p.snapshotId(), p.version(), "Секретарь", "Старая карточка"))
                .isInstanceOf(ProjectConflict.class);
        var refreshed = projects.generate(p.defenseId(), newer.id(), p.version(), "Секретарь", "Обновлено");
        assertThat(refreshed.snapshotId()).isEqualTo(newer.id());
        assertThat(projects.checks(p.defenseId())).noneMatch(f -> f.code().equals("STALE_INPUTS"));
        assertThat(projects.version(p.defenseId(), p.version())).isEqualTo(p);
    }
    @Test void acceptedVersionKeepsItsPinnedBundleWhenNewDocumentsArrive() {
        var p = ready(); var m = p.meeting();
        p = projects.save(p.defenseId(), new Edit(p.version(), "Секретарь", "Открытое голосование", List.of(), List.of(), p.publications(), p.specialtyMappings(), p.policy(),
                new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), true, true, m.remarks(), m.responses())));
        p = projects.transition(p.defenseId(), p.version(), "CHECK", "Секретарь", "Проверено");
        p = projects.transition(p.defenseId(), p.version(), "ACCEPT", "Секретарь", "Принято");
        var old = archive.find(p.defenseId(), p.snapshotId()).orElseThrow();
        archive.append(p.defenseId(), old.card(), List.of());
        assertThat(projects.checks(p.defenseId())).noneMatch(f -> f.code().equals("STALE_INPUTS"));
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
        assertThat(projects.transition(p.defenseId(), p.version(), "FORMALIZE", "Секретарь", "Оформлено").status()).isEqualTo("FORMALIZED");
    }
    @Test void changedPublicationKeepsItsOldEvidenceRatherThanReusingAPositionalKey() {
        var base=fixture();
        var first=publicationSnapshot(base, "Первая статья. Журнал. 2026.");
        var p=projects.generate(first.defenseId(),first.id(),0,"Секретарь","Начало");
        var saved=p.publications().getFirst();
        var newer=publicationSnapshot(first, "Другая статья. Журнал. 2025.");
        var refreshed=projects.generate(p.defenseId(),newer.id(),p.version(),"Секретарь","Новый комплект");
        assertThat(refreshed.publications()).hasSize(2);
        var old=refreshed.publications().stream().filter(pub->pub.id().equals(saved.id())).findFirst().orElseThrow();
        assertThat(old.sourceKey()).startsWith("retained.");
        var fact=refreshed.facts().stream().filter(f->f.key().equals(old.sourceKey())).findFirst().orElseThrow();
        assertThat(fact.sources().getFirst().snapshotId()).isEqualTo(first.id());
        assertThat(fact.value()).contains("Первая статья");
        assertThat(refreshed.publications().stream().filter(pub->!pub.id().equals(saved.id())).findFirst().orElseThrow().sourceKey())
                .isEqualTo("document.abstract.publication.1");
        var persisted=projects.save(p.defenseId(),new Edit(refreshed.version(),"Секретарь","Сохранено",List.of(),List.of(),refreshed.publications(),refreshed.specialtyMappings(),refreshed.policy(),refreshed.meeting()));
        assertThat(persisted.publications()).isEqualTo(refreshed.publications());
    }

    private DefenseExtractions.Snapshot publicationSnapshot(DefenseExtractions.Snapshot base,String citation) {
        String text="1. Иванов И.И. "+citation;
        var evidence=new ExtractDocuments.Evidence(text,1,text,0,text.length(),"PDF_TEXT");
        var doc=new ExtractDocuments.Document("abstract","abstract.pdf","sha-"+citation,"ABSTRACT","READ",false,List.of(),
                Map.of("publication.1",new ExtractDocuments.Field("найдено",List.of(evidence))),
                List.of(new ExtractDocuments.PageText(1,text,"","PDF_TEXT")),List.of());
        return archive.append(base.defenseId(),new ExtractDocuments.Card("REVIEW",List.of(doc),Map.of(),base.card().canonicalFields()),List.of());
    }

    private DefenseExtractions.Snapshot fixture() {
        var d=defenses.create(new CreateDefenseCommand("24.2.326.01","Тестовый Соискатель",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        var canonical=new LinkedHashMap<String,ExtractDocuments.CanonicalField>();
        for(String field:List.of("applicant","title","degree","specialty")) canonical.put(field,new ExtractDocuments.CanonicalField("MATCHED","Исходное значение "+field,"test",List.of()));
        return archive.append(d.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),canonical),List.of());
    }
}
