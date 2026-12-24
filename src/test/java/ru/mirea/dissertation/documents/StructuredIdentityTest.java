package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;

class StructuredIdentityTest {
    private final ExtractDocumentsService extraction = new ExtractDocumentsService(bytes ->
            new ReadDocument.Result(List.of(new ReadDocument.Page(1, new String(bytes, StandardCharsets.UTF_8), "")), ""));

    @Test void exposesSupervisorAndWorkplaceConflictsWithoutTreatingReviewerEmploymentAsApplicantsWorkplace() {
        var card = extraction.extract(List.of(input("ABSTRACT", "Работа выполнена в Институте связи.\nНаучный руководитель:\nСидоров Сидор Сидорович\nМосква 2026"),
                input("DISSERTATION", "Работа выполнена в Другом институте.\nНаучный руководитель:\nСидоров Сидор Сидорович\nМосква 2026")));
        assertThat(card.canonicalFields().get("workplace").status()).isEqualTo("CONFLICT");
        assertThat(card.canonicalFields().get("workplace").candidates()).hasSize(2);
        assertThat(card.canonicalFields().get("supervisor").suggestedValue()).isEqualTo("Сидоров Сидор Сидорович");
        assertThat(card.conflicts()).containsKey("workplace");
    }

    @Test void excludesInstitutionAboveApplicantAndReadsSpecialtyAcrossBlankLine() {
        String text = "ФЕДЕРАЛЬНОЕ ГОСУДАРСТВЕННОЕ УЧРЕЖДЕНИЕ\nТЕХНОЛОГИЧЕСКИЙ УНИВЕРСИТЕТ\n\n"
                + "Иванов Иван Иванович\n\nСИСТЕМА ОБРАБОТКИ СИГНАЛОВ\n"
                + "Научная специальность 2.2.13. Радиотехника, в том числе системы\n\nи устройства телевидения\n\n"
                + "кандидата технических наук";
        var card = extraction.extract(List.of(input("DISSERTATION", text)));
        var fields = card.documents().getFirst().fields();
        assertThat(fields.get("title").values()).extracting(source -> source.value()).containsExactly("СИСТЕМА ОБРАБОТКИ СИГНАЛОВ");
        assertThat(card.canonicalFields().get("title").status()).isEqualTo("REQUIRES_REVIEW");
        assertThat(fields.get("specialty").values()).extracting(source -> source.value())
                .containsExactly("2.2.13. Радиотехника, в том числе системы и устройства телевидения");
        for (String field : List.of("title", "specialty")) for (var source : fields.get(field).values())
            assertThat(text.substring(source.start(), source.end())).isEqualTo(source.quote());
    }

    @Test void supervisorEvidenceExcludesCoverCityAndNextParticipantsSection() {
        for (String ending : List.of("Москва 2026", "Москва\n2026", "Официальные оппоненты\nПетров Петр Петрович")) {
            String text = "Научный руководитель:\nд.т.н., профессор Легкий Н.М.\n" + ending;
            var values = extraction.extract(List.of(input("ABSTRACT", text))).documents().getFirst().fields().get("supervisor").values();
            assertThat(values).hasSize(1);
            var source = values.getFirst();
            assertThat(source.value()).isEqualTo("д.т.н., профессор Легкий Н.М.");
            assertThat(text.substring(source.start(), source.end())).isEqualTo(source.quote());
        }
    }

    @Test void joinsCrlfCoverLinesAndRetainsExactEvidence() {
        String text = "Иванов Иван Иванович\r\nСИСТЕМА ОБРАБОТКИ СИГНАЛОВ \r\nРАДИОЭЛЕКТРОННЫМИ СРЕДСТВАМИ \r\n"
                + "Научная специальность 2.2.13. Радиотехника\r\nкандидата технических наук";
        var card = extraction.extract(List.of(input("ABSTRACT", text)));
        var title = card.documents().getFirst().fields().get("title").values();
        assertThat(title).hasSize(1);
        assertThat(title.getFirst().value()).isEqualTo("СИСТЕМА ОБРАБОТКИ СИГНАЛОВ РАДИОЭЛЕКТРОННЫМИ СРЕДСТВАМИ");
        assertThat(text.substring(title.getFirst().start(), title.getFirst().end())).isEqualTo(title.getFirst().quote());
        assertThat(card.conflicts()).doesNotContainKey("title");
        assertThat(card.canonicalFields().get("title").status()).isEqualTo("REQUIRES_REVIEW");
    }
    @Test void doesNotCompareApplicantsDegreeWithOtherParticipants() {
        var card = extraction.extract(List.of(input("ABSTRACT", "кандидата технических наук"),
                input("PARTICIPANTS", "Доктор технических наук"), input("SUPERVISOR_REVIEW", "доктора технических наук")));
        assertThat(card.conflicts()).doesNotContainKey("degree");
        assertThat(card.canonicalFields().get("degree").candidates()).hasSize(1);
    }
    @Test void distinguishesAmbiguityInsideOneSourceFromConflictAcrossSources() {
        var ambiguous = extraction.extract(List.of(input("ABSTRACT", "ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ\nобычный текст\nДРУГАЯ ФОРМУЛИРОВКА ТЕМЫ")));
        assertThat(ambiguous.canonicalFields().get("title").status()).isEqualTo("AMBIGUOUS");
        assertThat(ambiguous.conflicts()).doesNotContainKey("title");
        var conflict = extraction.extract(List.of(input("ABSTRACT", "ПЕРВАЯ ФОРМУЛИРОВКА ТЕМЫ"),
                input("DISSERTATION", "ДРУГАЯ ФОРМУЛИРОВКА ТЕМЫ")));
        assertThat(conflict.canonicalFields().get("title").status()).isEqualTo("CONFLICT");
        assertThat(conflict.canonicalFields().get("title").suggestedValue()).isEmpty();
        assertThat(conflict.conflicts().get("title")).hasSize(2);
    }
    @Test void normalizesFormattingWithoutDiscardingSourceSpellings() {
        var card = extraction.extract(List.of(input("ABSTRACT", "на тему «Система обработки сигналов»\nкандидата технических наук\n2.2.13. Радиотехника"),
                input("DISSERTATION", "СИСТЕМА ОБРАБОТКИ СИГНАЛОВ\nкандидата технических наук\n2.2.13. Радиотехника, в том числе телевидение")));
        assertThat(card.conflicts()).isEmpty();
        assertThat(card.canonicalFields().get("title").candidates()).hasSize(2);
        assertThat(card.canonicalFields().get("specialty").candidates()).allMatch(c -> c.normalized().equals("2.2.13"));
    }
    @Test void bindsLabelledTableValuesToOnePersonAndKeepsRolesAcrossPages() {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(
                new ReadDocument.Page(1, "Сведения об официальных оппонентах\r\nФамилии, имя,\r\nотчество Иванов Иван Иванович\r\nУченая степень Доктор технических наук\r\nПолное наименование Институт первый\r\nВедомственная принадлежность\r\n", ""),
                new ReadDocument.Page(2, "Фамилия Петров Петр Петрович\nУченая степень Кандидат технических наук\n", ""),
                new ReadDocument.Page(3, "Сведения о научном руководителе\nФамилия Сидоров Сидор Сидорович\nУченая степень Доктор технических наук\nСведения о ведущей организации\nПолное наименование Институт второй\nВедомственная принадлежность", "")), "");
        var card = new ExtractDocumentsService(reader).extract(List.of(input("PARTICIPANTS", "source")));
        var people = card.documents().getFirst().participants();
        assertThat(people).extracting(p -> p.role()).containsExactly("OPPONENT", "OPPONENT", "SUPERVISOR", "LEADING_ORGANIZATION");
        assertThat(people.get(1).fields().get("name").values().getFirst().value()).isEqualTo("Петров Петр Петрович");
        assertThat(people.get(1).fields().get("degree").values().getFirst().value()).isEqualTo("Кандидат технических наук");
        assertThat(people.get(1).fields().get("name").values().getFirst().page()).isEqualTo(2);
        assertThat(people.get(3).fields()).doesNotContainKey("degree");
    }
    private static Input input(String kind, String text) { return new Input(kind + ".pdf", kind, text.getBytes(StandardCharsets.UTF_8)); }

    @Test void missingIdentitySourceDoesNotAssertThatApplicantDataIsAbsent() {
        var card = extraction.extract(List.of(input("PARTICIPANTS", "Доктор технических наук")));
        assertThat(card.canonicalFields().values()).allMatch(f -> f.status().equals("INSUFFICIENT_DATA"));
    }
    @Test void doesNotCarryARoleAcrossAnUnreadablePage() {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(
                new ReadDocument.Page(1, "Сведения об официальных оппонентах\nФамилия Иванов Иван Иванович", ""),
                new ReadDocument.Page(2, "", "OCR unavailable"),
                new ReadDocument.Page(3, "Фамилия Петров Петр Петрович\nУченая степень Кандидат технических наук", "")), "");
        var people = new ExtractDocumentsService(reader).extract(List.of(input("PARTICIPANTS", "source")))
                .documents().getFirst().participants();
        assertThat(people).extracting(p -> p.role()).containsExactly("OPPONENT", "UNKNOWN");
    }
}
