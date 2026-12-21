package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.api.CreateDefenseCommand;
import ru.mirea.dissertation.defense.application.api.CreateDefenseUseCase;
import ru.mirea.dissertation.defense.application.api.Degree;

@SpringBootTest(classes = DissertationConclusionsApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
class DefenseExtractionsHttpTest {
    @Autowired private Environment environment;
    @Autowired private CreateDefenseUseCase defenses;
    @Autowired private JsonMapper json;

    @Test void uploadsReadsVersionsAndOriginalWithoutLeakingAcrossDefenses() throws Exception {
        UUID defense = defenses.create(new CreateDefenseCommand("test", "Тестовый Соискатель", Degree.CANDIDATE,
                LocalDate.of(2027, 1, 1))).id();
        byte[] pdf;
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.addPage(new PDPage()); document.save(bytes); pdf = bytes.toByteArray();
        }
        try (var client = HttpClient.newHttpClient()) {
            var first = client.send(upload(defense, pdf, "кандидата технических наук"), HttpResponse.BodyHandlers.ofString());
            assertThat(first.statusCode()).isEqualTo(201);
            String location = first.headers().firstValue("Location").orElseThrow();
            assertThat(json.readTree(first.body()).get("version").asInt()).isEqualTo(1);
            var second = client.send(upload(defense, pdf, "доктора технических наук"), HttpResponse.BodyHandlers.ofString());
            assertThat(json.readTree(second.body()).get("version").asInt()).isEqualTo(2);
            var old = client.send(get(location), HttpResponse.BodyHandlers.ofString());
            assertThat(old.body()).contains("кандидата технических наук").doesNotContain("доктора технических наук");
            var latest = client.send(get("/api/v1/defenses/" + defense + "/document-extractions"), HttpResponse.BodyHandlers.ofString());
            assertThat(json.readTree(latest.body()).get("version").asInt()).isEqualTo(2);
            String current="/api/v1/defenses/"+defense+"/document-extractions/"+json.readTree(latest.body()).path("id").asText();
            String key=UUID.randomUUID().toString();
            var reanalyze=HttpRequest.newBuilder(URI.create("http://localhost:"+environment.getProperty("local.server.port")+current+"/reanalyze"))
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"requestKey\":\""+key+"\"}")).build();
            var updated=client.send(reanalyze,HttpResponse.BodyHandlers.ofString());assertThat(updated.statusCode()).isEqualTo(200);
            assertThat(json.readTree(updated.body()).path("version").asInt()).isEqualTo(3);
            assertThat(client.send(reanalyze,HttpResponse.BodyHandlers.ofString()).body()).isEqualTo(updated.body());
            assertThat(client.send(get(location),HttpResponse.BodyHandlers.ofString()).body()).isEqualTo(old.body());
            var original = client.send(get(location + "/documents/doc-1/original"), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(original.statusCode()).isEqualTo(200);
            assertThat(original.body()).isEqualTo(pdf);
            String wrongDefense = location.replace(defense.toString(), UUID.randomUUID().toString());
            assertThat(client.send(get(wrongDefense), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
            assertThat(client.send(get(wrongDefense + "/documents/doc-1/original"), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
            assertThat(client.send(upload(UUID.randomUUID(), pdf, "кандидата технических наук"), HttpResponse.BodyHandlers.ofString())
                    .statusCode()).isEqualTo(404);
        }
    }

    @Test void previewsPhysicalPageAsPngAndChecksDocumentScopeAndBounds() throws Exception {
        UUID defense = defenses.create(new CreateDefenseCommand("test", "Предпросмотр PDF", Degree.CANDIDATE,
                LocalDate.of(2027, 1, 1))).id();
        byte[] pdf;
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            var page = new PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(3000, 5000));
            document.addPage(page);
            try (var drawing = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
                drawing.setNonStrokingColor(java.awt.Color.RED);
                drawing.addRect(0, 0, 3000, 5000);
                drawing.fill();
            }
            document.save(bytes); pdf = bytes.toByteArray();
        }
        try (var client = HttpClient.newHttpClient()) {
            var saved = client.send(upload(defense, pdf, "кандидата технических наук"), HttpResponse.BodyHandlers.ofString());
            String location = saved.headers().firstValue("Location").orElseThrow();
            String image = location + "/documents/doc-1/pages/1/image";
            var response = client.send(get(image), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).isEqualTo("image/png");
            try (var input = new java.io.ByteArrayInputStream(response.body())) {
                var preview = javax.imageio.ImageIO.read(input);
                assertThat(preview).isNotNull();
                assertThat(preview.getWidth()).isBetween(1, 2000);
                assertThat(preview.getHeight()).isBetween(1, 2000);
                assertThat(preview.getRGB(10, 10)).isEqualTo(java.awt.Color.RED.getRGB());
                preview.flush();
            }
            assertThat(client.send(get(image.replace("/pages/1/", "/pages/0/")), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
            assertThat(client.send(get(image.replace("/pages/1/", "/pages/2/")), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
            String wrongDefense = image.replace(defense.toString(), UUID.randomUUID().toString());
            assertThat(client.send(get(wrongDefense), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        }
    }
    private HttpRequest upload(UUID defense, byte[] pdf, String degree) throws Exception {
        try (var body = new ByteArrayOutputStream()) {
            body.write(("--snapshot-test\r\nContent-Disposition: form-data; name=\"files\"; filename=\"source.pdf\"\r\n"
                    + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(pdf);
            String manifest = "{\"documents\":[{\"fileIndex\":0,\"kind\":\"ABSTRACT\",\"ocr\":{\"filename\":\"source.pdf\","
                    + "\"totalPages\":1,\"pages\":[{\"pageNumber\":1,\"text\":\"Тестов Тест Тестович " + degree + "\"}]}}]}";
            body.write(("\r\n--snapshot-test\r\nContent-Disposition: form-data; name=\"manifest\"\r\nContent-Type: application/json\r\n\r\n"
                    + manifest + "\r\n--snapshot-test--\r\n").getBytes(StandardCharsets.UTF_8));
            return HttpRequest.newBuilder(uri("/api/v1/defenses/" + defense + "/document-extractions"))
                    .timeout(Duration.ofSeconds(15)).header("Content-Type", "multipart/form-data; boundary=snapshot-test")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        }
    }
    private HttpRequest get(String path) { return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(15)).GET().build(); }
    private URI uri(String path) { return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path); }
}
