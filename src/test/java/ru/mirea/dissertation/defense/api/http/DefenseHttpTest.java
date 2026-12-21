package ru.mirea.dissertation.defense.api.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;

@SpringBootTest(
        classes = DissertationConclusionsApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles("dev")
class DefenseHttpTest {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Autowired
    private Environment environment;

    @AfterAll
    static void closeClient() {
        CLIENT.close();
    }

    @Test
    void createsAndReadsADefenseThroughAllLayers() throws Exception {
        String payload = """
                {
                  "councilCode": "24.2.326.01",
                  "applicantName": "Тестовый Соискатель",
                  "degree": "CANDIDATE",
                  "scheduledDate": "2027-01-15"
                }
                """;
        HttpResponse<String> created = post(payload);

        assertThat(created.statusCode()).isEqualTo(201);
        String location = created.headers().firstValue("Location").orElseThrow();
        assertThat(location).startsWith("/api/v1/defenses/");
        assertThat(created.body()).contains("Тестовый Соискатель", "CANDIDATE", "2027-01-15");

        HttpResponse<String> loaded = get(location);
        assertThat(loaded.statusCode()).isEqualTo(200);
        assertThat(loaded.body()).isEqualTo(created.body());
    }

    @Test
    void rejectsMissingRequiredFields() throws Exception {
        HttpResponse<String> response = post("""
                {"councilCode": "", "applicantName": " "}
                """);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                .startsWith("application/problem+json");
        assertThat(response.body()).contains("councilCode", "applicantName", "degree", "scheduledDate");
    }

    @Test
    void rejectsUnknownDegreeCodes() throws Exception {
        HttpResponse<String> response = post("""
                {
                  "councilCode": "24.2.326.01",
                  "applicantName": "Тестовый Соискатель",
                  "degree": "UNKNOWN",
                  "scheduledDate": "2027-01-15"
                }
                """);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                .startsWith("application/problem+json");
    }

    @Test
    void returnsNotFoundForAnUnknownDefense() throws Exception {
        HttpResponse<String> response = get("/api/v1/defenses/" + UUID.randomUUID());

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void exposesApplicationHealth() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    private HttpResponse<String> post(String payload) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(endpoint("/api/v1/defenses"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(endpoint(path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI endpoint(String path) {
        String port = environment.getRequiredProperty("local.server.port");
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
