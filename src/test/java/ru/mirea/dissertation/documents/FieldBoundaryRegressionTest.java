package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;
import ru.mirea.dissertation.documents.domain.PublicationList;
import ru.mirea.dissertation.documents.domain.SectionPassages;

class FieldBoundaryRegressionTest {
    @Test void coverDoesNotPromoteSupervisorOrSpacedDocumentLabelToApplicantOrTitle() {
        String text = "На правах рукописи\nИванов Иван Иванович\nМЕТОДЫ ОБРАБОТКИ СЛОЖНЫХ СИГНАЛОВ\n"
                + "2.2.6. Радиотехника\nА В Т О Р Е Ф Е Р А Т\nкандидата технических наук\n"
                + "Научный руководитель доктор технических наук, профессор\nПетров Петр Петрович\nМосква – 2026";
        for (String kind : List.of("DISSERTATION", "ABSTRACT")) {
            var doc = extract(kind, text);
            assertThat(doc.fields().get("applicant").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("Иванов Иван Иванович");
            assertThat(doc.fields().get("title").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("МЕТОДЫ ОБРАБОТКИ СЛОЖНЫХ СИГНАЛОВ");
            assertThat(doc.fields().get("supervisor").values().getFirst().value()).contains("Петров Петр Петрович").doesNotContain("Москва");
            exactQuotes(doc);
        }
    }

    @Test void numberedResearchResultsAreNotPublicationsAndEnglishEntriesRemainSeparate() {
        String text = "Публикации\nРабота отражена в трех статьях.\nСтруктура и объем диссертации\n"
                + "Заключение\n1. Установлена зависимость параметров сигнала от состава материала.\n"
                + "ОСНОВНЫЕ ПУБЛИКАЦИИ ПО ТЕМЕ ДИССЕРТАЦИИ\nСтатьи в журналах ВАК\n"
                + "1. Smith A.B. A new processing method // Journal. 2025.\n"
                + "2. Brown C.D. Another method // Journal. 2026.\nСтатьи в прочих изданиях\n"
                + "1. Иванов И.И. Технология обработки сигналов // Сборник. 2026. С.\n644\n"
                + "2. Smith A.B. Experimental results // Proceedings. 2026.\nАвтор выражает благодарность кафедре за помощь.";
        var items = PublicationList.extract(List.of(new PublicationList.Page(23, text, true)));
        assertThat(items).hasSize(4);
        assertThat(items).extracting(PublicationList.Item::number).containsExactly(1, 2, 1, 2);
        assertThat(items.get(2).category()).isNotEmpty();
        assertThat(quote(text, items.get(2))).endsWith("644");
        assertThat(quote(text, items.getLast())).doesNotContain("благодарность");
        assertThat(items.stream().map(i -> quote(text, i))).noneMatch(s -> s.contains("Установлена зависимость"));
    }

    @Test void positionStopsBeforeBibliographyEvenWhenItsHeadingWasLostByOcr() {
        String text = "Сведения об официальных оппонентах\nФамилия, имя, отчество\nИванов Иван Иванович\n"
                + "Полное наименование организации места работы\nФГБУ «Институт материалов»\n"
                + "Должность\nстарший научный сотрудник лаборатории «Материалы»\n\n"
                + "1) Петров П.П. Новая публикация // Журнал. 2026.\n2) Иванов И.И. Другая публикация.";
        var doc = extract("PARTICIPANTS", text);
        assertThat(doc.participants()).hasSize(1);
        var field = doc.participants().getFirst().fields().get("position").values().getFirst();
        assertThat(field.value()).isEqualTo("старший научный сотрудник лаборатории «Материалы»");
        assertThat(text.substring(field.start(), field.end())).isEqualTo(field.quote());
    }

    @Test void damagedPositionLabelDoesNotPolluteOrganizationOrCreateAnExtraPerson() {
        String text = "Сведения об официальных оппонентах\nФамилия, имя, отчество\nИванов Иван Иванович\n"
                + "Полное наименование организации места работы\nФГБУ «Институт материалов»\n\nВодлюность\n\n"
                + "ведущий научный сотрудник лаборатории\n«Новые материалы»\nСписок публикаций\n1) Петров П.П. Работа // Журнал. 2026.";
        var doc = extract("PARTICIPANTS", text);
        assertThat(doc.participants()).hasSize(1);
        var fields = doc.participants().getFirst().fields();
        assertThat(fields.get("organization").values().getFirst().value()).isEqualTo("ФГБУ «Институт материалов»");
        assertThat(fields.get("position").values().getFirst().value()).isEqualTo("ведущий научный сотрудник лаборатории «Новые материалы»");
    }

    @Test void separatesLeadingOrganizationFullNameAndShortName() {
        var doc = extract("PARTICIPANTS", "Сведения о ведущей организации\nПолное и сокращенное наименование\n"
                + "Акционерное общество «Институт материалов»\nСокращенное наименование организации\nАО «Институт»\nТелефон 123");
        assertThat(doc.participants().getFirst().fields().get("organization").values().getFirst().value())
                .isEqualTo("Акционерное общество «Институт материалов»");
    }

    @Test void unreadableNameCellRequiresReviewRatherThanSilentlyLosingTheParticipant() {
        var doc = extract("PARTICIPANTS", "Сведения об официальных оппонентах\nФамилия, имя, отчество\n"
                + "Иваіов Иван Иванович\nДолжность\nстарший научный сотрудник\nСписок публикаций\n1) Петров П.П. Работа.");
        assertThat(doc.participants()).isEmpty();
        assertThat(doc.status()).isEqualTo("PARTIAL");
        assertThat(doc.reasons()).anyMatch(reason -> reason.contains("ФИО") && reason.contains("Страница 1"));
    }

    @Test void decisionRequisitesComeFromHeaderNotQuotedGovernmentDecree() {
        String text = "ПРОТОКОЛ\nзаседания диссертационного совета Д 24.2.326.06\n№ 91 от 24 сентября 2026 г.\n"
                + "Присутствовали: 15 членов.\nПостановили: руководствоваться постановлением Правительства РФ № 842 от 24 сентября 2013 г.";
        var doc = extract("ACCEPTANCE_DECISION", text);
        assertThat(doc.fields().get("decisionNumber").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("№ 91");
        assertThat(doc.fields().get("decisionDate").values()).extracting(ExtractDocuments.Evidence::value).containsExactly("24 сентября 2026");
        exactQuotes(doc);
        assertThat(extract("ACCEPTANCE_DECISION", "ПРОТОКОЛ\nПрисутствовали: 15 членов.\nПостановление № 842 от 24 сентября 2013 г.")
                .fields().get("decisionDate").values()).isEmpty();
    }

    @Test void defenseDateRecognizesDateAssignmentFormulation() {
        assertThat(extract("ACCEPTANCE_DECISION", "ПРОТОКОЛ\n№ 91 от 24 сентября 2026 г.\n"
                + "4. Назначить дату защиты на «25» ноября 2026 г.").fields().get("defenseDate").values())
                .extracting(ExtractDocuments.Evidence::value).containsExactly("Назначить дату защиты на «25» ноября 2026 г.");
    }

    @Test void contributionEndsBeforeApprobationAndPublicationSummary() {
        String text = "Личный вклад автора\nАвтор провел эксперименты самостоятельно.\nАпробация результатов\nНа конференции.\nПубликации\nТри статьи.";
        var passages = SectionPassages.extract(List.of(new SectionPassages.Page(1, text, true)));
        assertThat(passages).hasSize(1);
        var span = passages.getFirst().spans().getFirst();
        assertThat(text.substring(span.start(), span.end())).doesNotContain("Апробация", "Публикации");
    }

    private static String quote(String text, PublicationList.Item item) {
        var span = item.sources().getFirst(); return text.substring(span.start(), span.end());
    }
    private static ExtractDocuments.Document extract(String kind, String text) {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(new ReadDocument.Page(1, text, "")), "");
        return new ExtractDocumentsService(reader).extract(List.of(new ExtractDocuments.Input("test.pdf", kind, text.getBytes(StandardCharsets.UTF_8)))).documents().getFirst();
    }
    private static void exactQuotes(ExtractDocuments.Document doc) {
        doc.fields().values().forEach(field -> field.values().forEach(value ->
                assertThat(doc.pages().getFirst().text().substring(value.start(), value.end())).isEqualTo(value.quote())));
    }
}
