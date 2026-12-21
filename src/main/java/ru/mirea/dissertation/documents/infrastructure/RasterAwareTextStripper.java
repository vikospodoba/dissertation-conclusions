package ru.mirea.dissertation.documents.infrastructure;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.List;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;

/** A full-page raster may already have an inaccurate, non-empty OCR text layer. */
final class RasterAwareTextStripper extends PDFTextStripper {
    private Rectangle2D crop;
    private boolean scanBackground;

    boolean hasScanBackground() { return scanBackground; }

    @Override protected void startPage(PDPage page) throws IOException {
        var box = page.getCropBox();
        crop = new Rectangle2D.Double(box.getLowerLeftX(), box.getLowerLeftY(), box.getWidth(), box.getHeight());
        scanBackground = false;
        super.startPage(page);
    }

    @Override protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
        if ("Do".equals(operator.getName()) && !operands.isEmpty() && operands.getFirst() instanceof COSName name
                && getResources().getXObject(name) instanceof PDImageXObject) {
            var image = getGraphicsState().getCurrentTransformationMatrix().createAffineTransform()
                    .createTransformedShape(new Rectangle2D.Double(0, 0, 1, 1)).getBounds2D();
            var intersection = crop.createIntersection(image);
            double coverage = Math.max(0, intersection.getWidth()) * Math.max(0, intersection.getHeight())
                    / (crop.getWidth() * crop.getHeight());
            if (coverage >= 0.8) scanBackground = true;
        }
        super.processOperator(operator, operands);
    }
}
