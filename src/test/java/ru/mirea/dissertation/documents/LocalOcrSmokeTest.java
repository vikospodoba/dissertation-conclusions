package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.mirea.dissertation.documents.infrastructure.TesseractOcr;

/** Verifies the configured executable and Russian language data on synthetic input, not scientific OCR accuracy. */
@EnabledIfEnvironmentVariable(named="LOCAL_TESSERACT_EXE",matches=".+")
class LocalOcrSmokeTest {
    @Test void readsRussianTextFromAnActualRaster() {
        var image=new BufferedImage(1800,280,BufferedImage.TYPE_BYTE_GRAY);
        var g=image.createGraphics();
        try {
            g.setColor(Color.WHITE);g.fillRect(0,0,image.getWidth(),image.getHeight());g.setColor(Color.BLACK);
            g.setFont(new Font("Arial",Font.PLAIN,60));
            g.drawString("ТЕСТОВЫЙ ДОКУМЕНТ",60,100);g.drawString("Фамилия Имя Отчество",60,200);
        } finally { g.dispose(); }
        try {
            var result=new TesseractOcr(System.getenv("LOCAL_TESSERACT_EXE")).recognize(image);
            assertThat(result.issue()).isEmpty();assertThat(result.text()).containsIgnoringCase("ТЕСТОВЫЙ ДОКУМЕНТ").contains("Фамилия");
        } finally { image.flush(); }
    }
}
