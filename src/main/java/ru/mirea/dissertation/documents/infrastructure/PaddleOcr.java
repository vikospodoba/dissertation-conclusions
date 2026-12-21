package ru.mirea.dissertation.documents.infrastructure;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Loopback-only Python worker keeps the local models loaded between pages. */
@Component
@ConditionalOnProperty(name = "documents.ocr.engine", havingValue = "paddle")
public class PaddleOcr implements PageOcr {
    private final URI endpoint;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final JsonMapper mapper = JsonMapper.builder().build();

    public PaddleOcr(@Value("${documents.ocr.paddle-url:http://127.0.0.1:8091/recognize}") String url) {
        endpoint = URI.create(url);
        if (!"http".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost())
                || endpoint.getUserInfo() != null || endpoint.getQuery() != null) {
            throw new IllegalArgumentException("PaddleOCR worker must use HTTP on 127.0.0.1");
        }
    }

    public boolean isConfigured() { return true; }
    public String method() { return "OCR_PADDLE"; }

    public Result recognize(BufferedImage image) {
        try (var buffer = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", buffer);
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "image/png")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(buffer.toByteArray())).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() != 200) return new Result("", "Ошибка локального PaddleOCR (HTTP "
                    + response.statusCode() + "); проверьте процесс OCR");
            var payload = mapper.readTree(response.body());
            if (!payload.path("engine").asText().equals("paddleocr"))
                return new Result("", "Локальный OCR вернул неизвестный формат ответа");
            String text = payload.path("text").asText("");
            if (text.chars().filter(Character::isLetter).count() < 25 || text.indexOf('\uFFFD') >= 0)
                return new Result("", "PaddleOCR не получил достаточного читаемого текста; нужна ручная проверка");
            return new Result(text, "");
        } catch (IOException e) {
            return new Result("", "PaddleOCR недоступен: запустите requests/start-paddle.ps1 (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("", "PaddleOCR прерван");
        }
    }
}
