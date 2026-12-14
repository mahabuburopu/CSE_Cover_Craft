package com.ruet.covergen.merge;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Renders an approximate but legible preview of an existing PDF report.
 *
 * <p>The renderer draws the text of every page at the position and size the PDF uses, so the
 * preview keeps the layout of the original document: headings stay at the top, the columns stay
 * side by side and the lines keep their spacing. It is explicitly an approximation: raster
 * images and vector drawings are not reproduced.</p>
 */
public final class PdfPreviewRenderer {

    /** The result of a PDF preview rendering. */
    public static final class Preview {
        private final List<BufferedImage> pages;
        private final int pageCount;

        Preview(List<BufferedImage> pages, int pageCount) {
            this.pages = pages;
            this.pageCount = pageCount;
        }

        /** One rendered image per PDF page. */
        public List<BufferedImage> getPages() {
            return pages;
        }

        /** The number of pages in the source PDF. */
        public int getPageCount() {
            return pageCount;
        }
    }

    /** The pixel width of a rendered page when no explicit width is requested. */
    public static final int PREVIEW_WIDTH = 620;

    /** The smallest width a preview page is rendered at, so text stays readable. */
    public static final int MIN_PREVIEW_WIDTH = 360;

    private PdfPreviewRenderer() {
    }

    /**
     * Renders the preview pages of a PDF report.
     *
     * @throws IOException when the file cannot be read or is not a valid PDF
     */
    public static Preview render(Path pdfPath) throws IOException {
        PdfDocument document = PdfDocument.parse(pdfPath);
        return render(document);
    }

    /**
     * Renders the preview pages of an already parsed PDF.
     */
    public static Preview render(PdfDocument document) {
        return render(document, PREVIEW_WIDTH);
    }

    /**
     * Renders the preview pages of an already parsed PDF at the given pixel width.
     */
    public static Preview render(PdfDocument document, int targetWidth) {
        List<BufferedImage> images = new ArrayList<>();
        for (PdfDocument.Page page : document.getPages()) {
            images.add(renderPage(document, page, targetWidth));
        }
        return new Preview(images, document.getPages().size());
    }

    /**
     * Renders a single page onto a white canvas.
     */
    public static BufferedImage renderPage(PdfDocument document, PdfDocument.Page page) {
        return renderPage(document, page, PREVIEW_WIDTH);
    }

    /**
     * Renders a single page onto a white canvas of the given pixel width.
     *
     * @param targetWidth the width of the canvas in pixels; the page is scaled to fill it
     */
    public static BufferedImage renderPage(PdfDocument document, PdfDocument.Page page, int targetWidth) {
        int width = Math.max(MIN_PREVIEW_WIDTH, targetWidth);
        double scale = width / Math.max(1, page.getMediaWidth());
        int height = (int) Math.round(page.getMediaHeight() * scale);

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(200, 205, 212));
            g.drawRect(0, 0, width - 1, height - 1);

            List<PdfTextExtractor.Positioned> pieces = positionedText(document, page);
            // Draw the pictures, rules and boxes of the page first, so the text sits on top.
            new PdfGraphicsRenderer(document, g).draw(page.getContentBytes(), page.getResources(),
                    scale, page.getMediaHeight());

            if (pieces.isEmpty()) {
                g.setColor(new Color(120, 126, 134));
                g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
                if (!page.isDecodable()) {
                    g.drawString("This page uses an embedded font whose characters cannot be read.",
                            24, 40);
                    g.drawString("The page itself is intact and will be merged as it is.",
                            24, 60);
                } else {
                    g.drawString("(No extractable text on this page)", 24, 40);
                }
                return image;
            }

            drawText(g, pieces, page, scale);
        } finally {
            g.dispose();
        }
        return image;
    }

    /**
     * Reads the positioned text of a page.
     */
    private static List<PdfTextExtractor.Positioned> positionedText(PdfDocument document, PdfDocument.Page page) {
        PdfObject resources = document.resolve(page.getResources());
        Map<String, PdfFontDecoder.Font> fonts = PdfFontDecoder.readFonts(document, resources);
        return PdfTextExtractor.extractPositioned(page.getContentBytes(), fonts);
    }

    /**
     * Draws the positioned text, flipping the PDF coordinate system onto the canvas.
     */
    private static void drawText(Graphics2D g, List<PdfTextExtractor.Positioned> pieces,
                                 PdfDocument.Page page, double scale) {
        double pageHeight = page.getMediaHeight();

        for (PdfTextExtractor.Positioned piece : pieces) {
            if (piece.text.isEmpty()) {
                continue;
            }
            // PDF space has its origin in the bottom left corner.
            double x = piece.x * scale;
            double y = (pageHeight - piece.y) * scale;

            double size = piece.size * scale;
            if (size < 5) {
                size = 5;
            }
            if (size > 40) {
                size = 40;
            }

            boolean allUpper = isAllUpper(piece.text);
            int style = allUpper ? Font.BOLD : Font.PLAIN;
            Font font = new Font(Font.SERIF, style, 12).deriveFont((float) size);

            g.setColor(piece.color != null ? piece.color : Color.BLACK);
            // The PDF baseline grows upwards from the bottom of the page; the canvas grows
            // downwards from the top, so the baseline is simply mirrored.
            g.setFont(font);
            g.drawString(piece.text, (float) x, (float) y);
        }
    }
    /**
     * Checks whether a text is written in capitals, which usually marks a heading.
     */
    private static boolean isAllUpper(String text) {
        String trimmed = text.trim();
        if (trimmed.length() < 2) {
            return false;
        }
        boolean hasLetter = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
                if (!Character.isUpperCase(c)) {
                    return false;
                }
            }
        }
        return hasLetter;
    }
}
