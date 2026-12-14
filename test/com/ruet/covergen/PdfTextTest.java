package com.ruet.covergen;

import com.ruet.covergen.merge.PdfDocument;
import com.ruet.covergen.merge.PdfPreviewRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/**
 * Verification of the PDF text decoding.
 *
 * <p>A report that was saved by Word or produced by a scanner uses a two-byte CID font. The
 * extractor has to read such a font as two-byte codes and map them through the font's
 * {@code /ToUnicode} CMap, otherwise the preview shows garbage instead of the text.</p>
 */
public final class PdfTextTest {
    private PdfTextTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path work = baseDir.resolve("build_pdf_text_test");
        deleteRecursively(work);
        Files.createDirectories(work);

        // ------------------------------------------------------------------
        // 1. A two-byte CID font with a ToUnicode map must give real text
        // ------------------------------------------------------------------
        String[] expected = {
                "Department of Physics",
                "Experiment: Refraction of Light",
                "Submitted by: Md. Mahabubur Rahman Raihan"
        };
        Path cidPdf = work.resolve("cid_report.pdf");
        Files.write(cidPdf, buildCidPdf(expected));
        PdfDocument cidDoc = PdfDocument.parse(cidPdf);
        assertEquals(1, cidDoc.getPages().size(), "The CID PDF must have one page");
        List<String> cidLines = cidDoc.getPages().get(0).getTextLines();
        assertEquals(3, cidLines.size(),
                "The CID PDF must give three lines, got " + cidLines.size() + ": " + cidLines);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], cidLines.get(i),
                    "The CID PDF line " + (i + 1) + " must be decoded correctly");
        }
        assertTrue(cidDoc.getPages().get(0).isDecodable(),
                "A PDF with a ToUnicode map must be decodable");

        // ------------------------------------------------------------------
        // 2. The line order must follow the page, not the order of the content
        // ------------------------------------------------------------------
        // The lines are written bottom to top, so the decoded order must still be top to bottom.
        assertEquals("Department of Physics", cidLines.get(0),
                "The first line of the page must come first");
        assertEquals("Submitted by: Md. Mahabubur Rahman Raihan", cidLines.get(2),
                "The last line of the page must come last");

        // ------------------------------------------------------------------
        // 3. A two-byte font without a ToUnicode map cannot be decoded and must
        //    be reported as such instead of showing garbage.
        // ------------------------------------------------------------------
        Path rawCidPdf = work.resolve("raw_cid_report.pdf");
        Files.write(rawCidPdf, buildRawCidPdf("Unreadable Text Here"));
        PdfDocument rawDoc = PdfDocument.parse(rawCidPdf);
        assertTrue(!rawDoc.getPages().get(0).isDecodable(),
                "A CID font without a ToUnicode map must be reported as undecodable");

        // ------------------------------------------------------------------
        // 4. A predefined Unicode CMap needs no ToUnicode map
        // ------------------------------------------------------------------
        Path uniPdf = work.resolve("uni_report.pdf");
        Files.write(uniPdf, buildUnicodeCMapPdf("Physics Department"));
        PdfDocument uniDoc = PdfDocument.parse(uniPdf);
        assertTrue(uniDoc.getPages().get(0).isDecodable(),
                "A predefined Unicode CMap must be decodable");
        assertTrue(uniDoc.getPages().get(0).getTextLines().contains("Physics Department"),
                "A predefined Unicode CMap must give the real text, got "
                        + uniDoc.getPages().get(0).getTextLines());

        // ------------------------------------------------------------------
        // 5. A simple font keeps working
        // ------------------------------------------------------------------
        Path simplePdf = work.resolve("simple_report.pdf");
        Files.write(simplePdf, buildSimplePdf("Simple Report Text"));
        PdfDocument simpleDoc = PdfDocument.parse(simplePdf);
        assertTrue(simpleDoc.getPages().get(0).getTextLines().contains("Simple Report Text"),
                "A simple font must still be decoded, got "
                        + simpleDoc.getPages().get(0).getTextLines());

        // ------------------------------------------------------------------
        // 6. The preview of a CID PDF must show readable, right-side-up text
        // ------------------------------------------------------------------
        PdfPreviewRenderer.Preview preview = PdfPreviewRenderer.render(cidPdf);
        assertEquals(1, preview.getPages().size(), "The preview must render the CID page");
        BufferedImage image = preview.getPages().get(0);
        ImageIO.write(image, "png", work.resolve("cid_preview.png").toFile());
        assertTrue(hasDarkPixelsInTopHalf(image),
                "The preview must draw text in the upper half of the page");
        assertTrue(hasDarkPixelsInBottomHalf(image),
                "The preview must draw text in the lower half of the page");

        deleteRecursively(work);
        System.out.println("ALL PDF TEXT TESTS PASSED! CID lines=" + cidLines.size());
    }

    // ----------------------------------------------------------------------
    // Fixture builders
    // ----------------------------------------------------------------------

    /**
     * Builds a PDF that uses a two-byte CID font with a ToUnicode CMap.
     */
    private static byte[] buildCidPdf(String[] lines) throws IOException {
        StringBuilder content = new StringBuilder();
        // One line near the top of the page and two near the bottom, so the preview has to
        // place text in both halves.
        double[] positions = {700, 140, 110};
        for (int i = 0; i < lines.length; i++) {
            content.append("BT /F1 14 Tf 72 ").append((int) positions[i % positions.length])
                    .append(" Td (").append(cidBytes(lines[i])).append(") Tj ET\n");
        }
        byte[] compressed = deflate(content.toString().getBytes(StandardCharsets.ISO_8859_1));
        String cmap = asciiToUnicodeCMap();

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        int[] offsets = new int[8];
        offsets[0] = 0;

        offsets[1] = out.length();
        out.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets[2] = out.length();
        out.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets[3] = out.length();
        out.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n");
        offsets[4] = out.length();
        out.append("4 0 obj\n<< /Length ").append(compressed.length)
                .append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(compressed, StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");
        offsets[5] = out.length();
        out.append("5 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /ABCDEF+Calibri "
                + "/Encoding /Identity-H /DescendantFonts [6 0 R] /ToUnicode 7 0 R >>\nendobj\n");
        offsets[6] = out.length();
        out.append("6 0 obj\n<< /Type /Font /Subtype /CIDFontType2 /BaseFont /ABCDEF+Calibri "
                + "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "
                + "/DW 1000 >>\nendobj\n");
        offsets[7] = out.length();
        out.append("7 0 obj\n<< /Length ").append(cmap.getBytes(StandardCharsets.ISO_8859_1).length)
                .append(" >>\nstream\n").append(cmap).append("\nendstream\nendobj\n");

        int xref = out.length();
        out.append("xref\n0 8\n0000000000 65535 f \n");
        for (int i = 1; i <= 7; i++) {
            out.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        out.append("trailer\n<< /Size 8 /Root 1 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Builds a PDF whose two-byte CID font has no ToUnicode map.
     */
    private static byte[] buildRawCidPdf(String text) throws IOException {
        StringBuilder content = new StringBuilder();
        content.append("BT /F1 14 Tf 72 700 Td (").append(cidBytes(text)).append(") Tj ET\n");
        byte[] compressed = deflate(content.toString().getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        int[] offsets = new int[7];
        offsets[0] = 0;
        offsets[1] = out.length();
        out.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets[2] = out.length();
        out.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets[3] = out.length();
        out.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n");
        offsets[4] = out.length();
        out.append("4 0 obj\n<< /Length ").append(compressed.length)
                .append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(compressed, StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");
        offsets[5] = out.length();
        out.append("5 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /ABCDEF+Calibri "
                + "/Encoding /Identity-H /DescendantFonts [6 0 R] >>\nendobj\n");
        offsets[6] = out.length();
        out.append("6 0 obj\n<< /Type /Font /Subtype /CIDFontType2 /BaseFont /ABCDEF+Calibri "
                + "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "
                + "/DW 1000 >>\nendobj\n");

        int xref = out.length();
        out.append("xref\n0 7\n0000000000 65535 f \n");
        for (int i = 1; i <= 6; i++) {
            out.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        out.append("trailer\n<< /Size 7 /Root 1 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Builds a PDF whose font uses a predefined Unicode CMap, so the two-byte code is the
     * Unicode code point itself.
     */
    private static byte[] buildUnicodeCMapPdf(String text) throws IOException {
        StringBuilder content = new StringBuilder();
        content.append("BT /F1 14 Tf 72 700 Td <").append(unicodeHex(text)).append("> Tj ET\n");
        byte[] compressed = deflate(content.toString().getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        int[] offsets = new int[7];
        offsets[0] = 0;
        offsets[1] = out.length();
        out.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets[2] = out.length();
        out.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets[3] = out.length();
        out.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n");
        offsets[4] = out.length();
        out.append("4 0 obj\n<< /Length ").append(compressed.length)
                .append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(compressed, StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");
        offsets[5] = out.length();
        out.append("5 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /ABCDEF+Calibri "
                + "/Encoding /UniGB-UCS2-H /DescendantFonts [6 0 R] >>\nendobj\n");
        offsets[6] = out.length();
        out.append("6 0 obj\n<< /Type /Font /Subtype /CIDFontType2 /BaseFont /ABCDEF+Calibri "
                + "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "
                + "/DW 1000 >>\nendobj\n");

        int xref = out.length();
        out.append("xref\n0 7\n0000000000 65535 f \n");
        for (int i = 1; i <= 6; i++) {
            out.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        out.append("trailer\n<< /Size 7 /Root 1 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Builds a PDF that uses a plain simple font.
     */
    private static byte[] buildSimplePdf(String text) throws IOException {
        String content = "BT /F1 14 Tf 72 700 Td (" + text + ") Tj ET\n";
        byte[] compressed = deflate(content.getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        int[] offsets = new int[7];
        offsets[0] = 0;
        offsets[1] = out.length();
        out.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets[2] = out.length();
        out.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        offsets[3] = out.length();
        out.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n");
        offsets[4] = out.length();
        out.append("4 0 obj\n<< /Length ").append(compressed.length)
                .append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(compressed, StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");
        offsets[5] = out.length();
        out.append("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman "
                + "/Encoding /WinAnsiEncoding >>\nendobj\n");
        offsets[6] = out.length();
        out.append("6 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Times-Bold >>\nendobj\n");

        int xref = out.length();
        out.append("xref\n0 7\n0000000000 65535 f \n");
        for (int i = 1; i <= 6; i++) {
            out.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        out.append("trailer\n<< /Size 7 /Root 1 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Encodes text as two-byte CIDs whose low byte is the character code.
     */
    private static String cidBytes(String text) {
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toCharArray()) {
            sb.append((char) 0x01);
            sb.append((char) ch);
        }
        return sb.toString();
    }

    /**
     * Encodes text as the two-byte Unicode code points.
     */
    private static String unicodeHex(String text) {
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toCharArray()) {
            sb.append(String.format("%04X", (int) ch));
        }
        return sb.toString();
    }

    /**
     * A ToUnicode CMap that maps the CIDs of the printable ASCII range.
     */
    private static String asciiToUnicodeCMap() {
        StringBuilder sb = new StringBuilder();
        sb.append("/CIDInit /ProcSet findresource begin\n");
        sb.append("12 dict begin\nbegincmap\n");
        sb.append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n");
        sb.append("/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n");
        sb.append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
        sb.append("95 beginbfchar\n");
        for (int code = 0x20; code <= 0x7E; code++) {
            sb.append(String.format("<%04X> <%04X>%n", 0x0100 | code, code));
        }
        sb.append("endbfchar\n");
        sb.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend");
        return sb.toString();
    }

    private static byte[] deflate(byte[] data) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(baos)) {
            dos.write(data);
        }
        return baos.toByteArray();
    }

    private static boolean hasDarkPixelsInTopHalf(BufferedImage image) {
        return hasDarkPixels(image, 0, image.getHeight() / 2);
    }

    private static boolean hasDarkPixelsInBottomHalf(BufferedImage image) {
        return hasDarkPixels(image, image.getHeight() / 2, image.getHeight());
    }

    private static boolean hasDarkPixels(BufferedImage image, int fromY, int toY) {
        for (int y = fromY; y < toY; y++) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < 150 && g < 150 && b < 150) {
                    return true;
                }
            }
        }
        return false;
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
