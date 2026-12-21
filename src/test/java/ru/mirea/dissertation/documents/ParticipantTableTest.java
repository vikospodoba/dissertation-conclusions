package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;
import ru.mirea.dissertation.documents.domain.ParticipantTable;

class ParticipantTableTest {
    @Test void doesNotCreateAPersonFromAnEmptyNameCellOrAPosition() {
        String text = "Сведения об официальных оппонентах\nФамилия, имя, отчество\n"
                + "Должность Главный Научный Сотрудник\nПолное наименование Институт\n"
                + "Фамилия Иванов Иван Иванович\nДолжность Начальник Отдела Кадров";
        var people = extract(text);
        assertThat(people).hasSize(1);
        assertThat(people.getFirst().fields().get("name").values().getFirst().value()).isEqualTo("Иванов Иван Иванович");
        assertThat(people.getFirst().fields().get("position").values().getFirst().value()).isEqualTo("Начальник Отдела Кадров");
    }

    @Test void rejectsThreeCapitalizedJobWordsEvenWithoutARecognizedPositionLabel() {
        assertThat(extract("Фамилия, имя, отчество\nГлавный Научный Сотрудник")).isEmpty();
        assertThat(extract("Фамилия, имя, отчество\nНачальник Отдела Кадров")).isEmpty();
    }

    @Test void acceptsFioLabelsInitialsAndUppercaseNamesWithoutPromotingAttributes() {
        for (String name : List.of("Иванов И.И.", "И. И. Иванов", "ИВАНОВ ИВАН ИВАНОВИЧ")) {
            String text = "Сведения об официальных оппонентах\r\nФ.И.О.: " + name
                    + "\r\nДолжность Главный специалист\r\nТелефон -";
            var people = extract(text);
            assertThat(people).hasSize(1);
            var evidence = people.getFirst().fields().get("name").values().getFirst();
            assertThat(evidence.value()).isEqualTo(name);
            assertThat(text.substring(evidence.start(), evidence.end())).isEqualTo(evidence.quote());
        }
    }

    @Test void doesNotTreatAnInlineMentionOfTheSurnameLabelAsANewRecord() {
        String text = "Фамилия Иванов Иван Иванович\nДолжность Начальник отдела\n"
                + "Примечание: фамилия указана в публикации: Петров Петр Петрович";
        assertThat(extract(text)).hasSize(1);
    }

    @Test void separatesInterleavedLabelsFromValuesAndRetainsExactEvidence() {
        String text = "Сведения об официальных оппонентах\r\nФамилия Иванов Иван Иванович\r\n"
                + "Полное ФГАОУ ВО Университет транспорта\r\nнаименование (УТ), г. Москва\r\n"
                + "организации\r\nместа работы\r\nВедомственная Министерство транспорта\r\n"
                + "Должность с профессор кафедры «Автоматика, телемеханика и связь на\r\n"
                + "указанием железнодорожном транспорте»\r\nструктурного\r\nподразделения\r\nТелефон 123";
        var person = extract(text).getFirst();
        var organization = person.fields().get("organization").values().getFirst();
        var position = person.fields().get("position").values().getFirst();
        assertThat(organization.value()).isEqualTo("ФГАОУ ВО Университет транспорта (УТ), г. Москва");
        assertThat(position.value()).isEqualTo("профессор кафедры «Автоматика, телемеханика и связь на железнодорожном транспорте»");
        assertThat(organization.quote()).contains("наименование", "организации");
        assertThat(position.quote()).contains("указанием", "подразделения");
        for (var field : person.fields().values()) for (var evidence : field.values()) {
            assertThat(text.substring(evidence.start(), evidence.end())).isEqualTo(evidence.quote());
            assertThat(evidence.page()).isEqualTo(1);
            assertThat(evidence.method()).isEqualTo("PDF_TEXT");
        }
    }

    @Test void cleansLeadingOrganizationWithoutInventingMissingPunctuation() {
        String text = "Сведения о ведущей организации\n"
                + "Полное и АО «Центральный научно-исследовательский\n"
                + "сокращенное институт имени академика А.И. Берга», г. Москва (АО «Институт\n"
                + "наименование имени академика А.И. Берга»\nВедомственная Концерн";
        var person = extract(text).getFirst();
        assertThat(person.role()).isEqualTo("LEADING_ORGANIZATION");
        assertThat(person.fields().get("organization").values().getFirst().value()).isEqualTo(
                "АО «Центральный научно-исследовательский институт имени академика А.И. Берга», г. Москва (АО «Институт имени академика А.И. Берга»");
    }

    @Test void handlesInlineAndShortLabelsWithoutRemovingWordsInsideTheValue() {
        assertThat(ParticipantTable.value("organization", "Полное наименование организации места работы Институт организации производства"))
                .isEqualTo("Институт организации производства");
        assertThat(ParticipantTable.value("organization", "Полное наименование Полное товарищество «Сокращенное имя»"))
                .isEqualTo("Полное товарищество «Сокращенное имя»");
        assertThat(ParticipantTable.value("position", "Должность Начальник\nструктурного подразделения"))
                .isEqualTo("Начальник структурного подразделения");
        assertThat(ParticipantTable.value("position", "Должность с указанием структурного подразделения Главный специалист"))
                .isEqualTo("Главный специалист");
    }

    @Test void keepsUnknownLabelsAndDoesNotInventValuesForEmptyCells() {
        assertThat(ParticipantTable.value("organization", "Полное товарищество «Пример»"))
                .isEqualTo("Полное товарищество «Пример»");
        assertThat(ParticipantTable.value("position", "Должность с неизвестной подписью"))
                .isEqualTo("Должность с неизвестной подписью");
        var person = extract("Фамилия Иванов Иван Иванович\nПолное наименование\nВедомственная -\n"
                + "Должность с\nуказанием\nструктурного\nподразделения\nТелефон -").getFirst();
        assertThat(person.fields().get("organization").values()).isEmpty();
        assertThat(person.fields().get("position").values()).isEmpty();
    }

    private static List<ExtractDocuments.Participant> extract(String text) {
        ReadDocument reader = bytes -> new ReadDocument.Result(
                List.of(new ReadDocument.Page(1, new String(bytes, StandardCharsets.UTF_8), "")), "");
        return new ExtractDocumentsService(reader).extract(List.of(new ExtractDocuments.Input(
                "participants.pdf", "PARTICIPANTS", text.getBytes(StandardCharsets.UTF_8)))).documents().getFirst().participants();
    }
}
