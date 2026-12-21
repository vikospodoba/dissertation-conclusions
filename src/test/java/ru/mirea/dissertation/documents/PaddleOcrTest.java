package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ru.mirea.dissertation.documents.infrastructure.PageOcr;
import ru.mirea.dissertation.documents.infrastructure.PaddleOcr;
import ru.mirea.dissertation.documents.infrastructure.PdfDocumentReader;
import ru.mirea.dissertation.documents.infrastructure.TesseractOcr;

class PaddleOcrTest {
    @Test void sendsPngToWorkerAndPropagatesPaddleMethodIntoPdfEvidence() throws Exception {
        var server = worker(200, "{\"engine\":\"paddleocr\",\"text\":\"Тюренков Евгений Сергеевич\\nкандидата технических наук\\n\"}");
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            var page = new PdfDocumentReader(new PaddleOcr(url(server))).read(bytes.toByteArray()).pages().getFirst();
            assertThat(page.method()).isEqualTo("OCR_PADDLE");
            assertThat(page.text()).isEqualTo("Тюренков Евгений Сергеевич\nкандидата технических наук\n");
            assertThat(page.issue()).isEmpty();
        } finally { server.stop(0); }
    }

    @Test void workerFailureDoesNotInventTextOrFallBackSilently() throws Exception {
        var server = worker(500, "{\"error\":\"inference failed\"}");
        try {
            var result = new PaddleOcr(url(server)).recognize(image());
            assertThat(result.text()).isEmpty();
            assertThat(result.issue()).contains("HTTP 500");
        } finally { server.stop(0); }
    }

    @Test void rejectsMalformedResponseAndInsufficientText() throws Exception {
        var server = worker(200, "{\"engine\":\"another-engine\",\"text\":\"incorrect worker\"}");
        try { assertThat(new PaddleOcr(url(server)).recognize(image()).issue()).contains("неизвестный формат"); }
        finally { server.stop(0); }
        server = worker(200, "{\"engine\":\"paddleocr\",\"text\":\"123\"}");
        try { assertThat(new PaddleOcr(url(server)).recognize(image()).issue()).contains("не получил достаточного"); }
        finally { server.stop(0); }
    }

    @Test void onlyConfiguredEngineIsRegisteredAndTesseractRemainsDefault() {
        var context = new ApplicationContextRunner().withUserConfiguration(PaddleOcr.class, TesseractOcr.class);
        context.run(app -> assertThat(app.getBean(PageOcr.class)).isInstanceOf(TesseractOcr.class));
        context.withPropertyValues("documents.ocr.engine=paddle")
                .run(app -> assertThat(app.getBean(PageOcr.class)).isInstanceOf(PaddleOcr.class));
    }

    @Test void rejectsRemoteEndpointsBeforeAnyDocumentTransfer() {
        assertThatThrownBy(() -> new PaddleOcr("https://example.org/recognize")).isInstanceOf(IllegalArgumentException.class);
    }

    private static BufferedImage image() { return new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY); }
    private static String url(HttpServer server) { return "http://127.0.0.1:" + server.getAddress().getPort() + "/recognize"; }

    private static HttpServer worker(int status, String response) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/recognize", exchange -> {
            byte[] input = exchange.getRequestBody().readAllBytes();
            if (!exchange.getRequestMethod().equals("POST") || !exchange.getRequestHeaders().getFirst("Content-Type").equals("image/png")
                    || input.length < 8 || input[0] != (byte) 137 || input[1] != 80) {
                exchange.sendResponseHeaders(400, -1); exchange.close(); return;
            }
            byte[] output = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, output.length);
            try (var stream = exchange.getResponseBody()) { stream.write(output); }
        });
        server.start();
        return server;
    }
}
