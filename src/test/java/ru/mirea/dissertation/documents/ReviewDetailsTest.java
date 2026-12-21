package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.domain.ReviewDetails;

class ReviewDetailsTest {
    @Test void extractsOrganizationWithoutCertifierAndPreservesNamesake(){
        String text="Отзыв составил Петров Петр Петрович\nАО «Институт имени Н.Э. Баумана»\nПодпись заверяю\nРТУ МИРЭА";
        assertThat(values(text,"reviewOrganization")).containsExactly("АО «Институт имени Н.Э. Баумана»");
    }
    @Test void readsMonthNamesButRejectsConsentDatesAndImpossibleDates(){
        String text="Дата отзыва: «18» декабря 2026 г.\nДата отзыва: 31 февраля 2026\nДата отзыва: 4 несуществября 2026\nДата согласия: 18 декабря 2026";
        assertThat(values(text,"reviewDate")).containsExactly("«18» декабря 2026");
    }
    @Test void degreeComesFromTheSignatureAndSurnameCanPrecedeInitials(){
        String text="Соискатель кандидат технических наук\nОфициальный оппонент:\nдоктор физико-математических наук\nПетров П.П.\nПодпись заверяю\nкандидат экономических наук";
        assertThat(values(text,"reviewDegree")).containsExactly("доктор физико-математических наук");
        assertThat(values(text,"reviewAuthor")).containsExactly("Петров П.П.");
    }
    @Test void excludesApplicantConsentAndCertifyingPerson() {
        String text = "Соискатель Иванов Иван Иванович заслуживает степени.\nОфициальный оппонент:\n"
                + "профессор Института\nП.П. Петров\nЯ, Петров Петр Петрович, даю согласие\n"
                + "Подпись заверяю\nСидоров Сидор Сидорович\n01.12.2026";
        assertThat(values(text, "reviewAuthor")).containsExactly("П.П. Петров");
        assertThat(values(text, "reviewSignature").getFirst()).doesNotContain("даю согласие", "Сидоров");
        assertThat(values(text, "reviewDate")).isEmpty();
    }
    @Test void findsExplicitAuthorWithoutAssumingThatAnyNameIsAnAuthor() {
        assertThat(values("Отзыв составил кандидат технических наук, Петров Петр Петрович,\nначальник отдела\nАдрес: Москва", "reviewAuthor"))
                .containsExactly("Петров Петр Петрович");
        assertThat(values("Диссертация Иванова Ивана Ивановича\nПодпись Петров Петр Петрович заверяю", "reviewAuthor")).isEmpty();
    }
    @Test void acceptsOnlyExplicitAndCalendarValidReviewDates() {
        String text = "Дата отзыва: 29.02.2024\nДата составления отзыва 03.12.2026\n"
                + "Дата отзыва: 31.02.2026\nДата отзыва: 03.44.4026\nДата заверения: 02.12.2026\n15.11.2026";
        assertThat(values(text, "reviewDate")).containsExactly("29.02.2024", "03.12.2026");
    }
    @Test void preservesMultipleAuthorsAndExactCrlfSpans() {
        String text = "Научный руководитель,\r\nд.т.н. И.И. Иванов\r\nП.П. Петров\r\ne-mail: test@example.org";
        assertThat(values(text, "reviewAuthor")).containsExactly("И.И. Иванов", "П.П. Петров");
        assertThat(values(text, "reviewSignature").getFirst()).contains("\r\n").doesNotContain("test@example.org");
    }
    @Test void doesNotTreatAnInstitutionsNamesakeAsTheReviewer() {
        String text = "Официальный оппонент:\nглавный специалист\nАО «Институт имени. М.Ф. Стельмаха» А.А. Емельянов\nЯ, Емельянов Андрей Александрович, даю согласие";
        assertThat(values(text, "reviewAuthor")).containsExactly("А.А. Емельянов");
    }
    private static List<String> values(String text, String field) {
        return ReviewDetails.extract(text).stream().filter(value -> value.field().equals(field))
                .map(value -> text.substring(value.start(), value.end())).toList();
    }
}
