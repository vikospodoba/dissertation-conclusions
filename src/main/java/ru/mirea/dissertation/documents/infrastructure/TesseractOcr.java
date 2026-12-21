package ru.mirea.dissertation.documents.infrastructure;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** Local executable configured by the operator; no shell and no document transfer. */
@Component
@ConditionalOnProperty(name = "documents.ocr.engine", havingValue = "tesseract", matchIfMissing = true)
public class TesseractOcr implements PageOcr {
    private final String executable;
    public TesseractOcr(@Value("${documents.ocr.executable:}") String executable) {
        this.executable = executable;
    }

    public boolean isConfigured() { return !executable.isBlank(); }
    public String method() { return "OCR_TESSERACT"; }

    public Result recognize(BufferedImage image) {
        if (executable.isBlank()) return new Result("", "OCR не настроен: задайте documents.ocr.executable");
        Path directory = null;
        Process process = null;
        try {
            directory = Files.createTempDirectory("dissertation-ocr-");
            Path input = directory.resolve("page.png");
            ImageIO.write(image, "png", input.toFile());
            Path output = directory.resolve("result");
            process = new ProcessBuilder(executable, input.toString(), output.toString(),
                    "-l", "rus+eng", "--psm", "3", "txt")
                    .redirectErrorStream(true).redirectOutput(directory.resolve("engine.log").toFile()).start();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor();
                return new Result("", "OCR превысил 60 секунд на страницу");
            }
            if (process.exitValue() != 0) return new Result("", "Ошибка Tesseract (код " + process.exitValue()
                    + "); проверьте установку движка и языков rus+eng");
            String text = Files.readString(directory.resolve("result.txt"), StandardCharsets.UTF_8);
            if (text.chars().filter(Character::isLetter).count() < 25 || text.indexOf('\uFFFD') >= 0)
                return new Result("", "OCR не получил достаточного читаемого текста; нужна ручная проверка");
            return new Result(text, "");
        } catch (IOException e) {
            return new Result("", "OCR недоступен: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            if (process != null) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return new Result("", "OCR прерван");
        } finally {
            if (directory != null) {
                // Only known task-created files are removed, without recursive deletion.
                for (String file : new String[]{"page.png", "result.txt", "engine.log"}) {
                    try { Files.deleteIfExists(directory.resolve(file)); }
                    catch (IOException e) { directory.resolve(file).toFile().deleteOnExit(); }
                }
                try { Files.deleteIfExists(directory); }
                catch (IOException e) { directory.toFile().deleteOnExit(); }
            }
        }
    }

}
