package ru.mirea.dissertation.documents.infrastructure;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;
import ru.mirea.dissertation.documents.application.api.PreviewUnavailableException;
import ru.mirea.dissertation.documents.application.port.DocumentPageRenderer;

@Component
final class PdfPageRenderer implements DocumentPageRenderer {
    private static final float MAX_EDGE = 2000;

    @Override public byte[] png(byte[] original, int page) {
        try (var document = Loader.loadPDF(original); var output = new ByteArrayOutputStream()) {
            if (page < 1 || page > document.getNumberOfPages())
                throw new IllegalArgumentException("В PDF нет страницы с таким номером");
            var box = document.getPage(page - 1).getCropBox();
            float edge = Math.max(box.getWidth(), box.getHeight());
            if (!Float.isFinite(edge) || edge <= 0 || box.getWidth() <= 0 || box.getHeight() <= 0)
                throw new IOException("Invalid page dimensions");
            var renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            var image = renderer.renderImage(page - 1, Math.min(2, MAX_EDGE / edge), ImageType.RGB);
            try {
                if (!ImageIO.write(image, "png", output)) throw new IOException("PNG encoder unavailable");
                return output.toByteArray();
            } finally { image.flush(); }
        } catch (IOException e) { throw new PreviewUnavailableException(e); }
    }
}
