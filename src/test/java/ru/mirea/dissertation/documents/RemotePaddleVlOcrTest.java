package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ru.mirea.dissertation.documents.infrastructure.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RemotePaddleVlOcrTest {
    private static final String TEXT = "ТЕСТОВЫЙ ДОКУМЕНТ\nФамилия Имя Отчество\nДолжность: научный сотрудник";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test void sendsAuthenticatedVisionRequestAndRecordsModelWithPhysicalPage() throws Exception {
        var calls = new CopyOnWriteArrayList<Captured>();
        var server = worker(200, answer(TEXT, "stop"), calls);
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            var result = new PdfDocumentReader(ocr(server)).read(bytes.toByteArray()).pages().getFirst();
            assertThat(result.text()).isEqualTo(TEXT);
            assertThat(result.number()).isEqualTo(1);
            assertThat(result.method()).isEqualTo("OCR_PADDLE_VL:paddleocr-vl-1.6");
            assertThat(result.issue()).isEmpty();
            assertThat(calls).hasSize(1);
            var call = calls.getFirst();
            assertThat(call.method()).isEqualTo("POST");
            assertThat(call.authorization()).isEqualTo("Bearer test-only-key");
            assertThat(call.contentType()).isEqualTo("application/json");
            var request = call.body();
            assertThat(request.path("model").asText()).isEqualTo("paddleocr-vl-1.6");
            assertThat(request.path("stream").asBoolean()).isFalse();
            assertThat(request.path("temperature").asInt()).isZero();
            assertThat(request.path("max_tokens").asInt()).isEqualTo(8192);
            var content = request.path("messages").get(0).path("content");
            assertThat(content.get(1).path("text").asText()).isEqualTo("OCR:");
            String data = content.get(0).path("image_url").path("url").asText();
            assertThat(data).startsWith("data:image/png;base64,");
            var png = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data.substring(data.indexOf(',') + 1))));
            assertThat(png.getWidth()).isEqualTo(1583);
            assertThat(png.getHeight()).isEqualTo(2048);
        } finally { server.stop(0); }
    }

    @Test void keepsPartialTextButNeverMarksATokenLimitedAnswerComplete() throws Exception {
        var server = worker(200, answer(TEXT, "length"), new CopyOnWriteArrayList<>());
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            var page = new PdfDocumentReader(ocr(server)).read(bytes.toByteArray()).pages().getFirst();
            assertThat(page.text()).isEqualTo(TEXT);
            assertThat(page.issue()).contains("обрезан", "частично");
        } finally { server.stop(0); }
    }

    @Test void httpFailuresDoNotLeakUpstreamBodyOrSubstituteOtherOcr() throws Exception {
        for (int status : List.of(401, 403, 429, 500, 302)) {
            var server = worker(status, "secret-upstream-body test-only-key", new CopyOnWriteArrayList<>());
            try {
                var result = ocr(server).recognize(image());
                assertThat(result.text()).isEmpty();
                assertThat(result.issue()).contains("HTTP " + status).doesNotContain("secret-upstream", "test-only-key");
            } finally { server.stop(0); }
        }
    }

    @Test void rejectsMalformedRefusedAndUnreadableAnswers() throws Exception {
        var malformed = List.of("not json", "null", "{}", answer("123", "stop"), answer(TEXT, "content_filter"),
                JSON.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop", "message",
                        Map.of("content", TEXT, "refusal", "Cannot process this image"))))));
        for (String body : malformed) {
            var server = worker(200, body, new CopyOnWriteArrayList<>());
            try {
                var result = ocr(server).recognize(image());
                assertThat(result.text()).isEmpty();
                assertThat(result.issue()).isNotBlank();
            } finally { server.stop(0); }
        }
    }

    @Test void acceptsTextContentBlocksWithoutRewritingOcrText() throws Exception {
        String body = JSON.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop", "message",
                Map.of("content", List.of(Map.of("type", "text", "text", TEXT)))))));
        var server = worker(200, body, new CopyOnWriteArrayList<>());
        try { assertThat(ocr(server).recognize(image()).text()).isEqualTo(TEXT); }
        finally { server.stop(0); }
    }

    @Test void missingKeyDoesNotSendDocumentsAndNamesTheCorrectSetting() throws Exception {
        var calls = new CopyOnWriteArrayList<Captured>();
        var server = worker(200, answer(TEXT, "stop"), calls);
        var disabled = new RemotePaddleVlOcr(url(server), "paddleocr-vl-1.6", "", 5, 2048, 8192);
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            assertThat(disabled.isConfigured()).isFalse();
            assertThat(disabled.recognize(image()).issue()).contains("DOCUMENTS_OCR_REMOTE_API_KEY");
            var page = new PdfDocumentReader(disabled).read(bytes.toByteArray()).pages().getFirst();
            assertThat(page.issue()).contains("DOCUMENTS_OCR_REMOTE_API_KEY").doesNotContain("documents.ocr.executable");
            assertThat(calls).isEmpty();
        } finally { server.stop(0); }
    }

    @Test void explicitlySelectedRemoteEngineDoesNotReplaceTheDefaultEngine() {
        var context = new ApplicationContextRunner().withUserConfiguration(RemotePaddleVlOcr.class, PaddleOcr.class, TesseractOcr.class);
        context.run(app -> assertThat(app.getBean(PageOcr.class)).isInstanceOf(TesseractOcr.class));
        context.withPropertyValues("documents.ocr.engine=paddle-vl", "documents.ocr.remote-api-key=test-only-key")
                .run(app -> assertThat(app.getBean(PageOcr.class)).isInstanceOf(RemotePaddleVlOcr.class));
        context.withPropertyValues("documents.ocr.engine=paddle")
                .run(app -> assertThat(app.getBean(PageOcr.class)).isInstanceOf(PaddleOcr.class));
    }

    @Test void validatesSettingsBeforeTransmittingCredentialsOrDocuments() {
        for (String bad : List.of("http://example.org/v1/chat/completions", "file:///tmp/ocr", "https://user:pass@example.org/ocr",
                "https://example.org/ocr?key=secret", "https://example.org/ocr#fragment")) {
            assertThatThrownBy(() -> new RemotePaddleVlOcr(bad, "paddleocr-vl-1.6", "key", 5, 2048, 8192))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new RemotePaddleVlOcr("https://example.org/ocr", "model", "key\r\nheader", 5, 2048, 8192))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void distinguishesTimeoutFromUnreadableText() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try { Thread.sleep(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        try {
            var ocr = new RemotePaddleVlOcr(url(server), "model", "test-only-key", 1, 2048, 8192);
            assertThat(ocr.recognize(image()).issue()).contains("превысил 1 секунд");
        } finally { server.stop(0); }
    }

    private record Captured(String method, String authorization, String contentType, JsonNode body) {}
    private static BufferedImage image() { return new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY); }
    private static RemotePaddleVlOcr ocr(HttpServer server) {
        return new RemotePaddleVlOcr(url(server), "paddleocr-vl-1.6", "test-only-key", 5, 2048, 8192);
    }
    private static String url(HttpServer server) { return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions"; }
    private static String answer(String text, String finish) {
        return JSON.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", finish, "message", Map.of("content", text)))));
    }
    private static HttpServer worker(int status, String body, List<Captured> calls) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.add(new Captured(exchange.getRequestMethod(), exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"), JSON.readTree(exchange.getRequestBody().readAllBytes())));
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start(); return server;
    }
}
