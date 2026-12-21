package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;

@SpringBootTest(classes = DissertationConclusionsApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
class OcrFilesHttpTest {
    @Autowired private Environment environment;

    @Test void importsMultipartJsonAndRejectsMismatchedSource() throws Exception {
        var response = send("scan.pdf");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("OCRFILES_TRANSCRIPTION", "Тюренков Евгений Сергеевич", "sourceSha256");
        assertThat(send("different.pdf").statusCode()).isEqualTo(400);
    }

    @Test void combinesNativePdfOcrAndFailedScanAndValidatesManifestIndices() throws Exception {
        var response = sendBundle(1);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("native.pdf", "scan.pdf", "failed.pdf", "OCRFILES_TRANSCRIPTION",
                "OcrFiles сообщил", "Тюренков Евгений Сергеевич", "\"status\":\"READ\"");
        assertThat(sendBundle(5).statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> sendBundle(int scanIndex) throws Exception {
        try (var body = new ByteArrayOutputStream(); var client = HttpClient.newHttpClient()) {
            for (String name : new String[]{"native.pdf", "scan.pdf", "failed.pdf"}) {
                try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
                    var page = new PDPage(); pdf.addPage(page);
                    if (name.equals("native.pdf")) {
                        try (var stream = new PDPageContentStream(pdf, page)) {
                            stream.beginText(); stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                            stream.newLineAtOffset(50, 700);
                            stream.showText("This document contains a readable native text layer."); stream.endText();
                        }
                    }
                    pdf.save(bytes);
                    body.write(("--bundle-test\r\nContent-Disposition: form-data; name=\"files\"; filename=\"" + name
                            + "\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    body.write(bytes.toByteArray()); body.write("\r\n".getBytes(StandardCharsets.UTF_8));
                }
            }
            String manifest = """
                    {"documents":[
                      {"fileIndex":0,"kind":"ABSTRACT"},
                      {"fileIndex":%d,"kind":"DISSERTATION","ocr":{"filename":"scan.pdf","totalPages":1,
                        "pages":[{"pageNumber":1,"text":"Тюренков Евгений Сергеевич\\nкандидата технических наук"}]}},
                      {"fileIndex":2,"kind":"OPPONENT_REVIEW","ocr":{"filename":"failed.pdf","totalPages":1,
                        "pages":[{"pageNumber":1,"text":"<!-- OCR failed for page 1: timeout -->"}]}}
                    ]}
                    """.formatted(scanIndex);
            body.write(("--bundle-test\r\nContent-Disposition: form-data; name=\"manifest\"\r\nContent-Type: application/json\r\n\r\n"
                    + manifest + "\r\n--bundle-test--\r\n").getBytes(StandardCharsets.UTF_8));
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port")
                    + "/api/v1/document-extractions/bundle"))
                    .header("Content-Type", "multipart/form-data; boundary=bundle-test")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    private HttpResponse<String> send(String sourceName) throws Exception {
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream(); var body = new ByteArrayOutputStream();
                var client = HttpClient.newHttpClient()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            body.write(("--ocr-test\r\nContent-Disposition: form-data; name=\"file\"; filename=\"scan.pdf\"\r\n"
                    + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(bytes.toByteArray());
            body.write(("\r\n--ocr-test\r\nContent-Disposition: form-data; name=\"kind\"\r\n\r\nABSTRACT"
                    + "\r\n--ocr-test\r\nContent-Disposition: form-data; name=\"ocr\"; filename=\"scan.json\"\r\n"
                    + "Content-Type: application/json\r\n\r\n"
                    + "{\"filename\":\"" + sourceName + "\",\"totalPages\":1,\"fullText\":\"ignored\","
                    + "\"pages\":[{\"pageNumber\":1,\"text\":\"Тюренков Евгений Сергеевич\\nкандидата технических наук\"}]}"
                    + "\r\n--ocr-test--\r\n").getBytes(StandardCharsets.UTF_8));
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                    + environment.getProperty("local.server.port") + "/api/v1/document-extractions/ocrfiles"))
                    .header("Content-Type", "multipart/form-data; boundary=ocr-test")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }
}
