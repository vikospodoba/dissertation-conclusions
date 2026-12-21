package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@SpringBootTest(classes = DissertationConclusionsApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
class CardCorrectionsHttpTest {
    @Autowired private Environment environment;
    @Autowired private CreateDefenseUseCase defenses;
    @Autowired private ExtractionArchive archive;
    @Autowired private JsonMapper json;

    @Test void savesReadsResetsAndKeepsSourceSnapshotAndOtherFieldsUnchanged() throws Exception {
        var snapshot = fixture();
        String path = path(snapshot);
        try (var client = HttpClient.newHttpClient()) {
            var initial = client.send(get(path), HttpResponse.BodyHandlers.ofString());
            assertThat(json.readTree(initial.body()).get("revision").asInt()).isZero();
            String changes = """
                    {"expectedRevision":0,"comment":"Сверено с PDF","changes":[
                      {"fieldKey":"identity.applicant","operation":"SET","value":"Исправленный Соискатель"},
                      {"fieldKey":"participant.p1.organization","operation":"SET","value":"Новая организация"}]}
                    """;
            var saved = client.send(put(path, changes), HttpResponse.BodyHandlers.ofString());
            assertThat(saved.statusCode()).isEqualTo(200);
            var reread = json.readTree(client.send(get(path), HttpResponse.BodyHandlers.ofString()).body());
            assertThat(reread.get("revision").asInt()).isEqualTo(1);
            assertThat(reread.get("values").get("identity.applicant").asText()).isEqualTo("Исправленный Соискатель");
            assertThat(reread.get("originalValues").get("identity.applicant").asText()).isEqualTo("Исходный Соискатель");
            assertThat(reread.get("history").get(0).get("comment").asText()).isEqualTo("Сверено с PDF");
            String reset = """
                    {"expectedRevision":1,"changes":[{"fieldKey":"identity.applicant","operation":"RESET"}]}
                    """;
            var restored = client.send(put(path, reset), HttpResponse.BodyHandlers.ofString());
            var values = json.readTree(restored.body()).get("values");
            assertThat(values.has("identity.applicant")).isFalse();
            assertThat(values.get("participant.p1.organization").asText()).isEqualTo("Новая организация");
            assertThat(archive.find(snapshot.defenseId(), snapshot.id()).orElseThrow().card()).isEqualTo(snapshot.card());
            assertThat(archive.original(snapshot.defenseId(), snapshot.id(), "doc-1").orElseThrow().content()).containsExactly(1, 2, 3);
            var next = archive.append(snapshot.defenseId(), snapshot.card(), List.of());
            var nextReview = client.send(get(path(next)), HttpResponse.BodyHandlers.ofString());
            assertThat(json.readTree(nextReview.body()).get("revision").asInt()).isZero();
        }
    }

    @Test void rejectsStaleRevisionInvalidTargetsAndWrongDefenseWithoutOverwriting() throws Exception {
        var snapshot = fixture(); String path = path(snapshot);
        try (var client = HttpClient.newHttpClient()) {
            String edit = """
                    {"expectedRevision":0,"changes":[{"fieldKey":"identity.title","operation":"SET","value":"Новая тема"}]}
                    """;
            assertThat(client.send(put(path, edit), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            var stale = client.send(put(path, edit), HttpResponse.BodyHandlers.ofString());
            assertThat(stale.statusCode()).isEqualTo(409);
            assertThat(json.readTree(stale.body()).get("currentRevision").asInt()).isEqualTo(1);
            String invalid = """
                    {"expectedRevision":1,"changes":[{"fieldKey":"identity.title","operation":"SET","value":"Потерянная тема"},
                    {"fieldKey":"participant.wrong.name","operation":"SET","value":"Имя"}]}
                    """;
            assertThat(client.send(put(path, invalid), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
            String wrong = path.replace(snapshot.defenseId().toString(), UUID.randomUUID().toString());
            assertThat(client.send(get(wrong), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
            assertThat(client.send(put(wrong, edit), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
            var current = json.readTree(client.send(get(path), HttpResponse.BodyHandlers.ofString()).body());
            assertThat(current.get("revision").asInt()).isEqualTo(1);
            assertThat(current.get("values").get("identity.title").asText()).isEqualTo("Новая тема");
        }
    }
    @Test void editsMissingReviewDetailsWithHistoryAndScopesThemToTheDocument() throws Exception {
        var snapshot = fixture();
        String path = path(snapshot);
        try (var client = HttpClient.newHttpClient()) {
            String edit = """
                    {"expectedRevision":0,"comment":"Сверено с подписью","changes":[
                    {"fieldKey":"review.doc-2.reviewAuthor","operation":"SET","value":"Петров Петр Петрович"},
                    {"fieldKey":"review.doc-2.reviewDate","operation":"SET","value":"03.12.2026"},
                    {"fieldKey":"review.doc-2.reviewOrganization","operation":"SET","value":"Институт"},
                    {"fieldKey":"review.doc-2.assessment","operation":"SET","value":"Рекомендуется"}]}
                    """;
            var saved = client.send(put(path, edit), HttpResponse.BodyHandlers.ofString());
            assertThat(saved.statusCode()).isEqualTo(200);
            var reread = json.readTree(client.send(get(path), HttpResponse.BodyHandlers.ofString()).body());
            assertThat(reread.get("values").get("review.doc-2.reviewAuthor").asText()).isEqualTo("Петров Петр Петрович");
            assertThat(reread.get("originalValues").get("review.doc-2.reviewAuthor").asText()).isEmpty();
            assertThat(reread.get("originalValues").has("review.doc-1.reviewAuthor")).isFalse();
            assertThat(reread.get("history").get(0).get("changes").size()).isEqualTo(4);
            String wrongDocument = """
                    {"expectedRevision":1,"changes":[{"fieldKey":"review.doc-1.reviewAuthor","operation":"SET","value":"Чужой автор"}]}
                    """;
            assertThat(client.send(put(path, wrongDocument), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
            String reset = """
                    {"expectedRevision":1,"changes":[{"fieldKey":"review.doc-2.reviewAuthor","operation":"RESET"}]}
                    """;
            var restored = json.readTree(client.send(put(path, reset), HttpResponse.BodyHandlers.ofString()).body());
            assertThat(restored.get("values").has("review.doc-2.reviewAuthor")).isFalse();
            assertThat(restored.get("values").get("review.doc-2.reviewDate").asText()).isEqualTo("03.12.2026");
            assertThat(archive.find(snapshot.defenseId(), snapshot.id()).orElseThrow().card()).isEqualTo(snapshot.card());
        }
    }

    private DefenseExtractions.Snapshot fixture() {
        var defense = defenses.create(new CreateDefenseCommand("test", "Тестовая Защита", Degree.CANDIDATE, LocalDate.of(2027, 1, 1)));
        var participant = new ExtractDocuments.Participant("p1", "OPPONENT", "REQUIRES_REVIEW", Map.of());
        var document = new ExtractDocuments.Document("doc-1", "test.pdf", "hash", "PARTICIPANTS", "READ", true,
                List.of(), Map.of(), List.of(new ExtractDocuments.PageText(1, "Исходный текст", "", "PDF_TEXT")), List.of(participant));
        var review = new ExtractDocuments.Document("doc-2", "review.pdf", "hash-review", "OPPONENT_REVIEW", "READ", true,
                List.of(), Map.of(), List.of(new ExtractDocuments.PageText(1, "Подпись", "", "PDF_TEXT")), List.of());
        var card = new ExtractDocuments.Card("REQUIRES_REVIEW", List.of(document, review), Map.of(),
                Map.of("applicant", new ExtractDocuments.CanonicalField("REQUIRES_REVIEW", "Исходный Соискатель", "test", List.of())));
        return archive.append(defense.id(), card, List.of(new DefenseExtractions.Original("doc-1", "test.pdf", new byte[]{1, 2, 3}, null)));
    }
    private String path(DefenseExtractions.Snapshot snapshot) { return "/api/v1/defenses/" + snapshot.defenseId() + "/document-extractions/" + snapshot.id() + "/corrections"; }
    private URI uri(String path) { return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path); }
    private HttpRequest get(String path) { return HttpRequest.newBuilder(uri(path)).GET().build(); }
    private HttpRequest put(String path, String body) { return HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(); }
}
