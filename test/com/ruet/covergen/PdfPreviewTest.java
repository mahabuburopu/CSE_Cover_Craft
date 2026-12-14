package com.ruet.covergen;

import com.ruet.covergen.merge.PdfDocument;
import com.ruet.covergen.merge.PdfPreviewRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/**
 * Verification of the PDF preview rendering.
 *
 * <p>The preview of an attached report has to show what the report really looks like, not only
 * its text. A report normally carries the RUET crest and a coloured banner, so the renderer
 * has to draw embedded images, filled shapes and stroked boxes, and it has to draw the text in
 * the colour the PDF uses.</p>
 */
public final class PdfPreviewTest {
    private PdfPreviewTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path work = baseDir.resolve("build_pdf_preview_test");
        deleteRecursively(work);
        Files.createDirectories(work);

        // ------------------------------------------------------------------
        // 1. A page with a banner, a bordered box and an embedded image
        // ------------------------------------------------------------------
        Path pdf = work.resolve("graphics_report.pdf");
        Files.write(pdf, buildGraphicsPdf());
        PdfDocument doc = PdfDocument.parse(pdf);
        assertEquals(1, doc.getPages().size(), "The fixture PDF must have one page");

        BufferedImage page = PdfPreviewRenderer.render(doc, 620).getPages().get(0);
        assertEquals(620, page.getWidth(), "The preview must have the requested width");

        // The red banner must be painted near the top of the page.
        Color banner = pixelAt(page, 310, 200);
        assertTrue(banner.getRed() > 150 && banner.getGreen() < 120 && banner.getBlue() < 120,
                "The red banner must be drawn, but the pixel was " + banner);

        // The embedded image must be drawn, which shows as a blue square with a red circle.
        int imagePixels = countPixelsIn(page, 180, 225, 260, 300,
                c -> c.getBlue() > 100 && c.getRed() < 120);
        assertTrue(imagePixels > 100,
                "The embedded image must be drawn, but only " + imagePixels + " pixels matched");

        // The image must keep its own colours: the square is blue and the circle is red.
        int redCircle = countPixelsIn(page, 180, 225, 260, 300,
                c -> c.getRed() > 150 && c.getGreen() < 100 && c.getBlue() < 100);
        assertTrue(redCircle > 100,
                "The image must keep its colours, but only " + redCircle
                        + " red pixels were found in the circle");
        int blueSquare = countPixelsIn(page, 180, 225, 260, 300,
                c -> c.getBlue() > 100 && c.getRed() < 120);
        assertTrue(blueSquare > 100,
                "The image must keep its colours, but only " + blueSquare
                        + " blue pixels were found in the square");

        // The stroked box must be drawn along its border.
        Color border = pixelAt(page, 80, 304);
        assertTrue(border.getBlue() > 120 && border.getRed() < 120,
                "The stroked box must be drawn, but the pixel was " + border);

        // ------------------------------------------------------------------
        // 2. The text keeps the colour the PDF gives it
        // ------------------------------------------------------------------
        // The heading is written in white on the red banner, so the banner band must hold
        // white pixels where the letters are.
        int whiteLetters = countPixelsIn(page, 76, 205, 520, 222,
                c -> c.getRed() > 200 && c.getGreen() > 200 && c.getBlue() > 200);
        assertTrue(whiteLetters > 200,
                "The white heading must be drawn on the banner, but only " + whiteLetters
                        + " white pixels were found");

        // ------------------------------------------------------------------
        // 3. An image that is stored as a PNG file is drawn with its own colours
        // ------------------------------------------------------------------
        // Some writers put a PNG file into the PDF unchanged. The preview has to read it as a
        // picture, not as raw colour samples, otherwise the picture comes out black.
        Path pngPdf = work.resolve("png_image.pdf");
        Files.write(pngPdf, buildPngImagePdf());
        BufferedImage pngPage = PdfPreviewRenderer.render(PdfDocument.parse(pngPdf), 620)
                .getPages().get(0);
        int pngBlue = countPixelsIn(pngPage, 180, 225, 260, 300,
                c -> c.getBlue() > 90 && c.getRed() < 90);
        assertTrue(pngBlue > 100,
                "A PNG image must be drawn with its own colours, but only " + pngBlue
                        + " blue pixels were found");
        int pngYellow = countPixelsIn(pngPage, 180, 225, 260, 300,
                c -> c.getRed() > 180 && c.getGreen() > 140 && c.getBlue() < 120);
        assertTrue(pngYellow > 50,
                "A PNG image must be drawn with its own colours, but only " + pngYellow
                        + " yellow pixels were found");

        // ------------------------------------------------------------------
        // 4. The preview is drawn at any width, so it fits the panel
        // ------------------------------------------------------------------
        BufferedImage narrow = PdfPreviewRenderer.render(doc, 420).getPages().get(0);
        assertEquals(420, narrow.getWidth(), "The preview must honour the requested width");
        Color narrowBanner = pixelAt(narrow, 210, 135);
        assertTrue(narrowBanner.getRed() > 150 && narrowBanner.getGreen() < 120,
                "The banner must be drawn at the smaller width too, but the pixel was "
                        + narrowBanner);

        System.out.println("ALL PDF PREVIEW TESTS PASSED!");
        deleteRecursively(work);
    }

    /**
     * Reads the colour of one pixel.
     */
    private static Color pixelAt(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(Math.min(x, image.getWidth() - 1), Math.min(y, image.getHeight() - 1));
        return new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    }

    /**
     * Counts the pixels of a region that match a condition.
     */
    private static int countPixelsIn(BufferedImage image, int fromX, int fromY, int toX, int toY,
                                     java.util.function.Predicate<Color> condition) {
        int count = 0;
        for (int y = fromY; y < Math.min(toY, image.getHeight()); y++) {
            for (int x = fromX; x < Math.min(toX, image.getWidth()); x++) {
                int rgb = image.getRGB(x, y);
                if (condition.test(new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF))) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Builds a PDF with a red banner, a stroked box, an embedded image and coloured text.
     */
    private static byte[] buildGraphicsPdf() throws IOException {
        // The image is a 60x60 RGB bitmap: a blue square with a red circle.
        byte[] raw = new byte[60 * 60 * 3];
        int p = 0;
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 60; x++) {
                boolean inCircle = (x - 30) * (x - 30) + (y - 30) * (y - 30) <= 400;
                raw[p++] = (byte) (inCircle ? 200 : 20);
                raw[p++] = (byte) (inCircle ? 40 : 55);
                raw[p++] = (byte) (inCircle ? 40 : 130);
            }
        }
        byte[] imageData = deflate(raw);

        List<String> content = new ArrayList<>();
        content.add("q");
        content.add("0.85 0.15 0.1 rg");
        content.add("72 600 451 80 re");
        content.add("f");
        content.add("Q");
        content.add("q");
        content.add("0.2 0.4 0.8 RG");
        content.add("4 w");
        content.add("72 300 451 250 re");
        content.add("S");
        content.add("Q");
        content.add("q");
        content.add("60 0 0 60 180 560 cm");
        content.add("/Im1 Do");
        content.add("Q");
        content.add("BT");
        content.add("/F1 18 Tf");
        content.add("1 1 1 rg");
        content.add("72 630 Td");
        content.add("(RUET Department of Physics) Tj");
        content.add("ET");
        content.add("BT");
        content.add("/F1 12 Tf");
        content.add("0 0 0 rg");
        content.add("72 560 Td");
        content.add("(Experiment: Refraction of Light) Tj");
        content.add("ET");

        byte[] contentBytes = deflate(String.join("\n", content).getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder pdf = new StringBuilder();
        pdf.append("%PDF-1.7\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(pdf.length());
        pdf.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] ")
                .append("/Resources << /Font << /F1 5 0 R >> /XObject << /Im1 4 0 R >> >> ")
                .append("/Contents 6 0 R >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("4 0 obj\n<< /Type /XObject /Subtype /Image /Width 60 /Height 60 ")
                .append("/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length ")
                .append(imageData.length).append(" >>\nstream\n");
        pdf.append(new String(imageData, StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("6 0 obj\n<< /Filter /FlateDecode /Length ").append(contentBytes.length)
                .append(" >>\nstream\n");
        pdf.append(new String(contentBytes, StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");

        int xref = pdf.length();
        pdf.append("xref\n0 ").append(offsets.size() + 1).append("\n");
        pdf.append("0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R >>\n");
        pdf.append("startxref\n").append(xref).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Builds a PDF whose image is a PNG file that was put into the PDF unchanged.
     */
    private static byte[] buildPngImagePdf() throws IOException {
        BufferedImage crest = new BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = crest.createGraphics();
        g.setColor(new Color(20, 55, 120));
        g.fillRect(0, 0, 60, 60);
        g.setColor(new Color(240, 190, 60));
        g.fillOval(15, 15, 30, 30);
        g.dispose();
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        ImageIO.write(crest, "png", png);
        byte[] imageData = deflate(png.toByteArray());

        String content = String.join("\n",
                "q",
                "60 0 0 60 180 560 cm",
                "/Im1 Do",
                "Q",
                "");
        byte[] contentBytes = deflate(content.getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder pdf = new StringBuilder();
        pdf.append("%PDF-1.7\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(pdf.length());
        pdf.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] ")
                .append("/Resources << /XObject << /Im1 4 0 R >> >> ")
                .append("/Contents 5 0 R >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("4 0 obj\n<< /Type /XObject /Subtype /Image /Width 60 /Height 60 ")
                .append("/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length ")
                .append(imageData.length).append(" >>\nstream\n");
        pdf.append(new String(imageData, StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("5 0 obj\n<< /Filter /FlateDecode /Length ").append(contentBytes.length)
                .append(" >>\nstream\n");
        pdf.append(new String(contentBytes, StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");

        int xref = pdf.length();
        pdf.append("xref\n0 ").append(offsets.size() + 1).append("\n");
        pdf.append("0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R >>\n");
        pdf.append("startxref\n").append(xref).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] deflate(byte[] data) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(baos)) {
            dos.write(data);
        }
        return baos.toByteArray();
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(path)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Best effort cleanup.
                }
            });
        }
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + " (expected " + expected + ", got " + actual + ")");
        }
    }
}
