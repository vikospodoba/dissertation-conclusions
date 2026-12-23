package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.mirea.dissertation.documents.infrastructure.RemotePaddleVlOcr;

/** Optional real gateway check on synthetic text; no defense documents or API keys enter test output. */
@EnabledIfEnvironmentVariable(named = "REMOTE_OCR_SMOKE_KEY", matches = ".+")
class RemotePaddleVlSmokeTest {
    @Test void readsRussianTextFromASyntheticPageThroughTheRealGateway() {
        var image = new BufferedImage(1800, 520, BufferedImage.TYPE_BYTE_GRAY);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE); graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setColor(Color.BLACK); graphics.setFont(new Font("Arial", Font.PLAIN, 54));
            graphics.drawString("ТЕСТОВЫЙ ДОКУМЕНТ", 60, 110);
            graphics.drawString("Фамилия Имя Отчество", 60, 230);
            graphics.drawString("Должность: научный сотрудник", 60, 350);
        } finally { graphics.dispose(); }
        var ocr = new RemotePaddleVlOcr(System.getenv("REMOTE_OCR_SMOKE_URL"), "paddleocr-vl-1.6",
                System.getenv("REMOTE_OCR_SMOKE_KEY"), 180, 2048, 8192);
        try {
            var result = ocr.recognize(image);
            assertThat(result.issue()).isEmpty();
            assertThat(result.text()).containsIgnoringCase("ТЕСТОВЫЙ ДОКУМЕНТ").contains("Фамилия", "научный сотрудник");
        } finally { image.flush(); }
    }
}
