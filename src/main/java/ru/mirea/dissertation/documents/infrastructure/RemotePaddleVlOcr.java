package ru.mirea.dissertation.documents.infrastructure;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sends raster pages to the explicitly configured OpenAI-compatible OCR gateway. */
@Component
@ConditionalOnProperty(name = "documents.ocr.engine", havingValue = "paddle-vl")
public final class RemotePaddleVlOcr implements PageOcr {
    private final URI endpoint;
    private final String model;
    private final String apiKey;
    private final int timeoutSeconds;
    private final int maxImageEdge;
    private final int maxOutputTokens;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final JsonMapper mapper = JsonMapper.builder().build();

    public RemotePaddleVlOcr(
            @Value("${documents.ocr.remote-url:https://litellm.g-309.ru/v1/chat/completions}") String url,
            @Value("${documents.ocr.remote-model:paddleocr-vl-1.6}") String model,
            @Value("${documents.ocr.remote-api-key:}") String apiKey,
            @Value("${documents.ocr.remote-timeout-seconds:180}") int timeoutSeconds,
            @Value("${documents.ocr.remote-max-image-edge:2048}") int maxImageEdge,
            @Value("${documents.ocr.remote-max-output-tokens:8192}") int maxOutputTokens) {
        endpoint = URI.create(url);
        boolean loopback = List.of("127.0.0.1", "localhost", "[::1]").contains(endpoint.getHost() == null ? "" : endpoint.getHost());
        if (endpoint.getHost() == null || endpoint.getUserInfo() != null || endpoint.getQuery() != null
                || endpoint.getFragment() != null || !("https".equals(endpoint.getScheme())
                || ("http".equals(endpoint.getScheme()) && loopback))) {
            throw new IllegalArgumentException("Remote OCR requires an HTTPS URL without embedded credentials; loopback HTTP is allowed for tests");
        }
        if (model == null || model.isBlank() || model.length() > 200 || model.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Remote OCR model must have a nonempty identifier");
        if (apiKey == null || apiKey.contains("\r") || apiKey.contains("\n"))
            throw new IllegalArgumentException("Remote OCR API key must be a single line");
        if (timeoutSeconds < 1 || timeoutSeconds > 1800 || maxImageEdge < 512 || maxImageEdge > 4096
                || maxOutputTokens < 1 || maxOutputTokens > 16384)
            throw new IllegalArgumentException("Invalid remote OCR timeout, image size or token limit");
        this.model = model.strip();
        this.apiKey = apiKey.strip();
        this.timeoutSeconds = timeoutSeconds;
        this.maxImageEdge = maxImageEdge;
        this.maxOutputTokens = maxOutputTokens;
    }

    @Override public boolean isConfigured() { return !apiKey.isBlank(); }
    @Override public String configurationIssue() {
        return "Серверный OCR не настроен: задайте DOCUMENTS_OCR_REMOTE_API_KEY в .env.ocr или окружении";
    }
    @Override public String method() { return "OCR_PADDLE_VL:" + model; }

    @Override public Result recognize(BufferedImage image) {
        if (!isConfigured()) return new Result("", configurationIssue());
        BufferedImage raster = fit(image);
        try (var buffer = new ByteArrayOutputStream()) {
            if (!ImageIO.write(raster, "png", buffer)) return new Result("", "Не удалось подготовить PNG для OCR");
            String data = "data:image/png;base64," + Base64.getEncoder().encodeToString(buffer.toByteArray());
            var body = Map.of("model", model, "messages", List.of(Map.of("role", "user", "content", List.of(
                    Map.of("type", "image_url", "image_url", Map.of("url", data)),
                    Map.of("type", "text", "text", "OCR:")))),
                    "stream", false, "temperature", 0, "max_tokens", maxOutputTokens);
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) return new Result("", httpIssue(response.statusCode()));
            if (response.body().length > 2 * 1024 * 1024) return invalid();
            JsonNode payload;
            try { payload = mapper.readTree(response.body()); }
            catch (RuntimeException e) { return invalid(); }
            return readAnswer(payload);
        } catch (HttpTimeoutException e) {
            return new Result("", "Серверный OCR превысил " + timeoutSeconds + " секунд на страницу; нужна ручная проверка или повторный запуск");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("", "Серверный OCR прерван");
        } catch (IOException e) {
            return new Result("", "Серверный OCR недоступен; проверьте соединение и DOCUMENTS_OCR_REMOTE_URL");
        } finally {
            if (raster != image) raster.flush();
        }
    }

    private Result readAnswer(JsonNode payload) {
        if (payload == null || !payload.path("choices").isArray() || payload.path("choices").size() != 1) return invalid();
        var choice = payload.path("choices").get(0);
        String finish = choice.path("finish_reason").asText("");
        var message = choice.path("message");
        if (!(finish.equals("stop") || finish.equals("length")) || !message.path("refusal").asText("").isBlank()
                || message.path("tool_calls").size() > 0) return invalid();
        var content = message.path("content");
        String text;
        if (content.isString()) text = content.asText();
        else if (content.isArray()) {
            var parts = new java.util.ArrayList<String>();
            for (var part : content) {
                if (!part.path("type").asText().equals("text") || !part.path("text").isString()) return invalid();
                parts.add(part.path("text").asText());
            }
            text = String.join("\n", parts);
        } else return invalid();
        if (text.codePoints().filter(Character::isLetter).count() < 25 || text.indexOf('\uFFFD') >= 0)
            return new Result("", "Серверный OCR не получил достаточного читаемого текста; нужна ручная проверка");
        return new Result(text, finish.equals("length")
                ? "Ответ серверного OCR обрезан по лимиту токенов; страница прочитана частично, нужна ручная проверка" : "");
    }

    private BufferedImage fit(BufferedImage image) {
        double scale = Math.min(1.0, (double) maxImageEdge / Math.max(image.getWidth(), image.getHeight()));
        if (scale == 1.0) return image;
        var resized = new BufferedImage(Math.max(1, (int) Math.round(image.getWidth() * scale)),
                Math.max(1, (int) Math.round(image.getHeight() * scale)), BufferedImage.TYPE_BYTE_GRAY);
        var graphics = resized.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, resized.getWidth(), resized.getHeight(), null);
        } finally { graphics.dispose(); }
        return resized;
    }

    private static Result invalid() {
        return new Result("", "Серверный OCR вернул незавершённый или неизвестный формат ответа; нужна ручная проверка");
    }
    private static String httpIssue(int status) {
        String help = switch (status) {
            case 401, 403 -> "проверьте ключ DOCUMENTS_OCR_REMOTE_API_KEY и доступ к модели";
            case 429 -> "достигнут лимит запросов; повторите позже";
            default -> "проверьте доступность сервера и модели";
        };
        // Never expose the response body: gateways can echo document text and credentials in errors.
        return "Ошибка серверного OCR (HTTP " + status + "); " + help;
    }
}
