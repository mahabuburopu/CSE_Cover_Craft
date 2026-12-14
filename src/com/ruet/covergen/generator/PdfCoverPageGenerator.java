package com.ruet.covergen.generator;

import com.ruet.covergen.layout.CoverLayout;
import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/**
 * Pure-Java PDF 1.4 generator producing a single-page A4 (595 x 842 pt) RUET cover page
 * using standard Times-Roman / Times-Bold Type1 fonts and an embedded Flate-compressed RUET crest.
 */
public class PdfCoverPageGenerator implements DocumentGenerator {
    private static final String BUNDLED_LOGO = "/ruet_logo.png";
    private static final float PAGE_WIDTH = 595.28f;
    private static final float PAGE_HEIGHT = 841.89f;
    private static final float MARGIN_X = 54f;

    private final Path fallbackLogoPath;

    public PdfCoverPageGenerator(Path baseDir) {
        this.fallbackLogoPath = baseDir.resolve("resources").resolve("ruet_logo.png");
    }

    @Override
    public void generate(CoverPageData data, Path outputPath) throws IOException {
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        BufferedImage logo = loadLogoOnWhite();
        String contentStream = buildContentStream(data, logo);
        byte[] contentBytes = compressFlate(contentStream.getBytes(StandardCharsets.ISO_8859_1));

        List<byte[]> objects = new ArrayList<>();
        // 1: Catalog
        objects.add("<< /Type /Catalog /Pages 2 0 R >>\n".getBytes(StandardCharsets.US_ASCII));
        // 2: Pages
        objects.add("<< /Type /Pages /Kids [3 0 R] /Count 1 >>\n".getBytes(StandardCharsets.US_ASCII));

        // 3: Page
        String resourcesDict = logo != null
                ? "<< /Font << /F1 4 0 R /F2 5 0 R >> /XObject << /Im1 7 0 R >> >>"
                : "<< /Font << /F1 4 0 R /F2 5 0 R >> >>";
        String pageObj = String.format(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f] /Resources %s /Contents 6 0 R >>\n",
                PAGE_WIDTH, PAGE_HEIGHT, resourcesDict
        );
        objects.add(pageObj.getBytes(StandardCharsets.US_ASCII));

        // 4: Font Regular (Times-Roman)
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>\n"
                .getBytes(StandardCharsets.US_ASCII));
        // 5: Font Bold (Times-Bold)
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Times-Bold /Encoding /WinAnsiEncoding >>\n"
                .getBytes(StandardCharsets.US_ASCII));

        // 6: Content Stream
        objects.add(buildStreamObject(
                "<< /Length " + contentBytes.length + " /Filter /FlateDecode >>",
                contentBytes
        ));

        // 7: Optional Logo Image XObject
        if (logo != null) {
            byte[] rgbCompressed = encodeRgbFlate(logo);
            String imgHeader = String.format(
                    "<< /Type /XObject /Subtype /Image /Width %d /Height %d "
                            + "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length %d >>",
                    logo.getWidth(), logo.getHeight(), rgbCompressed.length
            );
            objects.add(buildStreamObject(imgHeader, rgbCompressed));
        }

        byte[] pdfBytes = assemblePdf(objects);
        Files.write(outputPath, pdfBytes);
    }

    private BufferedImage loadLogoOnWhite() {
        BufferedImage raw = null;
        try (InputStream stream = PdfCoverPageGenerator.class.getResourceAsStream(BUNDLED_LOGO)) {
            if (stream != null) {
                raw = ImageIO.read(stream);
            }
        } catch (IOException ignored) {
            // Fall through
        }
        if (raw == null && Files.exists(fallbackLogoPath)) {
            try {
                raw = ImageIO.read(fallbackLogoPath.toFile());
            } catch (IOException ignored) {
                return null;
            }
        }
        if (raw == null) {
            return null;
        }
        BufferedImage rgb = new BufferedImage(raw.getWidth(), raw.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, raw.getWidth(), raw.getHeight());
        g.drawImage(raw, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static byte[] encodeRgbFlate(BufferedImage image) throws IOException {
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] rawRgb = new byte[w * h * 3];
        int idx = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = image.getRGB(x, y);
                rawRgb[idx++] = (byte) ((argb >> 16) & 0xFF);
                rawRgb[idx++] = (byte) ((argb >> 8) & 0xFF);
                rawRgb[idx++] = (byte) (argb & 0xFF);
            }
        }
        return compressFlate(rawRgb);
    }

    private static byte[] compressFlate(byte[] data) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(baos)) {
            dos.write(data);
        }
        return baos.toByteArray();
    }

    private static byte[] buildStreamObject(String dictHeader, byte[] streamBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        baos.write((dictHeader + "\nstream\n").getBytes(StandardCharsets.US_ASCII));
        baos.write(streamBytes);
        baos.write("\nendstream\n".getBytes(StandardCharsets.US_ASCII));
        return baos.toByteArray();
    }

    private static byte[] assemblePdf(List<byte[]> objects) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n".getBytes(StandardCharsets.ISO_8859_1));

        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            offsets.add(out.size());
            String header = (i + 1) + " 0 obj\n";
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            out.write(objects.get(i));
            out.write("endobj\n".getBytes(StandardCharsets.US_ASCII));
        }

        int xrefOffset = out.size();
        StringBuilder xref = new StringBuilder();
        xref.append("xref\n");
        xref.append("0 ").append(objects.size() + 1).append('\n');
        xref.append("0000000000 65535 f \n");
        for (int offset : offsets) {
            xref.append(String.format("%010d 00000 n \n", offset));
        }
        xref.append("trailer\n");
        xref.append("<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\n");
        xref.append("startxref\n");
        xref.append(xrefOffset).append('\n');
        xref.append("%%EOF\n");
        out.write(xref.toString().getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private String buildContentStream(CoverPageData data, BufferedImage logo) {
        StringBuilder sb = new StringBuilder();
        float contentW = PAGE_WIDTH - MARGIN_X * 2;
        float topDownY = 58f;

        // Motto (12.5 pt)
        drawCenteredText(sb, "Heaven's Light is Our Guide", "F1", 12.5f, topDownY);
        topDownY += 16f;

        // Crest (sized from the shared layout metrics)
        if (logo != null) {
            float logoH = CoverLayout.LOGO_HEIGHT_PT;
            float logoW = (float) logo.getWidth() / logo.getHeight() * logoH;
            float logoX = (PAGE_WIDTH - logoW) / 2f;
            float logoBottomPdfY = toPdfY(topDownY + logoH);
            sb.append(String.format("q %.2f 0 0 %.2f %.2f %.2f cm /Im1 Do Q\n",
                    logoW, logoH, logoX, logoBottomPdfY));
            topDownY += logoH + CoverLayout.LOGO_GAP_PT;
        } else {
            topDownY += 130f;
        }

        // University Header (16 pt bold)
        drawCenteredText(sb, data.getUniversityHeader(), "F2", 16f, topDownY);
        topDownY += 26f;

        // Department line (14 pt bold) directly under the university name
        String deptHeader = data.getDepartmentHeader();
        if (deptHeader != null && !deptHeader.isEmpty()) {
            drawCenteredText(sb, deptHeader, "F2", 14f, topDownY);
            topDownY += 26f;
        }
        topDownY += 4f;

        // Document Type (17 pt bold underlined)
        String docType = data.getDocumentType().isEmpty() ? "LAB REPORT" : data.getDocumentType();
        float docW = drawCenteredText(sb, docType, "F2", 17f, topDownY);
        float underlineX1 = (PAGE_WIDTH - docW) / 2f;
        float underlineY = toPdfY(topDownY + 2.5f);
        sb.append(String.format("1.1 w %.2f %.2f m %.2f %.2f l S\n",
                underlineX1, underlineY, underlineX1 + docW, underlineY));
        topDownY += 40f;

        // Course Details (14 pt)
        float labelX = MARGIN_X;
        float colonX = MARGIN_X + 118f;
        float valX = MARGIN_X + 136f;
        float valMaxW = MARGIN_X + contentW - valX;

        topDownY = drawDetailRow(sb, labelX, colonX, valX, valMaxW, "Course no", data.getCourseNo(), topDownY);
        topDownY = drawDetailRow(sb, labelX, colonX, valX, valMaxW, "Course title", data.getCourseTitle(), topDownY);
        if (!data.getItemNumber().isEmpty()) {
            String itemLabel = data.getItemLabel().isEmpty() ? "Experiment no" : data.getItemLabel();
            topDownY = drawDetailRow(sb, labelX, colonX, valX, valMaxW, itemLabel, data.getItemNumber(), topDownY);
        }
        if (!data.getTopicValue().isEmpty()) {
            String topicLabel = data.getTopicLabel().isEmpty() ? "Experiment name" : data.getTopicLabel();
            topDownY = drawDetailRow(sb, labelX, colonX, valX, valMaxW, topicLabel, data.getTopicValue(), topDownY);
        }

        // Submission Block near bottom of A4 page
        float subY = Math.max(topDownY + 42f, 610f);
        float midX = PAGE_WIDTH / 2f;
        float rightColX = midX + 14f;
        float colMaxW = (contentW / 2f) - 18f;

        StudentInfo s = data.getStudentInfo();
        float leftEndY = subY;
        drawText(sb, "Submitted by", "F2", 13.5f, MARGIN_X, leftEndY);
        leftEndY += 24f;
        leftEndY = drawWrappedText(sb, "Name: " + s.getName(), "F1", 12.5f, MARGIN_X, leftEndY, colMaxW, 17f);
        leftEndY = drawWrappedText(sb, "Roll: " + s.getRoll(), "F1", 12.5f, MARGIN_X, leftEndY, colMaxW, 17f);
        if (!s.getSection().isEmpty()) {
            leftEndY = drawWrappedText(sb, "Section: " + s.getSection(), "F1", 12.5f, MARGIN_X, leftEndY, colMaxW, 17f);
        }
        if (!s.getSession().isEmpty()) {
            leftEndY = drawWrappedText(sb, "Session: " + s.getSession(), "F1", 12.5f, MARGIN_X, leftEndY, colMaxW, 17f);
        }
        // The student's department is not printed: the university name at the top of the
        // page already says which department this cover page belongs to.

        Teacher t = data.getTeacher();
        float rightEndY = subY;
        drawText(sb, "Submitted to", "F2", 13.5f, rightColX, rightEndY);
        rightEndY += 24f;
        rightEndY = drawWrappedText(sb, t.getName(), "F1", 12.5f, rightColX, rightEndY, colMaxW, 17f);
        rightEndY = drawWrappedText(sb, t.getDesignation() + ",", "F1", 12.5f, rightColX, rightEndY, colMaxW, 17f);
        rightEndY = drawWrappedText(sb, t.getFormattedDepartmentLine(), "F1", 12.5f, rightColX, rightEndY, colMaxW, 17f);

        float lineTopPdf = toPdfY(subY - 12f);
        float lineBottomTopDown = Math.max(leftEndY, rightEndY) - 6f;
        float lineBottomPdf = toPdfY(lineBottomTopDown);
        sb.append(String.format("0.9 w %.2f %.2f m %.2f %.2f l S\n", midX, lineTopPdf, midX, lineBottomPdf));

        // Dates at bottom of page
        float dateY = Math.max(lineBottomTopDown + 36f, 782f);
        if (!data.getDateOfExperiment().isEmpty()) {
            drawText(sb, "Date of Experiment: " + data.getDateOfExperiment(), "F1", 12f, MARGIN_X, dateY);
        }
        if (!data.getDateOfSubmission().isEmpty()) {
            String subDate = "Date of Submission: " + data.getDateOfSubmission();
            float w = estimateTextWidth(subDate, 12f, false);
            drawText(sb, subDate, "F1", 12f, MARGIN_X + contentW - w, dateY);
        }

        return sb.toString();
    }

    private float drawDetailRow(StringBuilder sb, float labelX, float colonX, float valX, float valMaxW,
                                String label, String value, float topDownY) {
        drawText(sb, label, "F1", 14f, labelX, topDownY);
        drawText(sb, ":", "F1", 14f, colonX, topDownY);
        return drawWrappedText(sb, value, "F1", 14f, valX, topDownY, valMaxW, 20f) + 8f;
    }

    private float drawWrappedText(StringBuilder sb, String text, String fontAlias, float fontSize,
                                  float x, float topDownY, float maxWidth, float lineHeight) {
        if (text == null || text.isEmpty()) {
            return topDownY + lineHeight;
        }
        boolean bold = "F2".equals(fontAlias);
        List<String> lines = wrapText(text, fontSize, bold, maxWidth);
        float curY = topDownY;
        for (String line : lines) {
            drawText(sb, line, fontAlias, fontSize, x, curY);
            curY += lineHeight;
        }
        return curY;
    }

    private float drawCenteredText(StringBuilder sb, String text, String fontAlias, float fontSize, float topDownY) {
        boolean bold = "F2".equals(fontAlias);
        float textWidth = estimateTextWidth(text, fontSize, bold);
        float x = (PAGE_WIDTH - textWidth) / 2f;
        drawText(sb, text, fontAlias, fontSize, x, topDownY);
        return textWidth;
    }

    private void drawText(StringBuilder sb, String text, String fontAlias, float fontSize, float x, float topDownY) {
        if (text == null || text.isEmpty()) {
            return;
        }
        sb.append(String.format("BT /%s %.2f Tf %.2f %.2f Td (%s) Tj ET\n",
                fontAlias, fontSize, x, toPdfY(topDownY), escapePdfString(text)));
    }

    private static float toPdfY(float topDownY) {
        return PAGE_HEIGHT - topDownY;
    }

    private static List<String> wrapText(String text, float fontSize, boolean bold, float maxWidth) {
        if (estimateTextWidth(text, fontSize, bold) <= maxWidth) {
            return Collections.singletonList(text);
        }
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            if (current.length() == 0) {
                current.append(word);
            } else if (estimateTextWidth(current + " " + word, fontSize, bold) <= maxWidth) {
                current.append(' ').append(word);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    /**
     * Approximates Times-Roman / Times-Bold glyph widths accurately for centering & wrapping.
     */
    private static float estimateTextWidth(String text, float fontSize, boolean bold) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        float units = 0f;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            units += charWidthUnit(c, bold);
        }
        return units * fontSize;
    }

    private static float charWidthUnit(char c, boolean bold) {
        float scale = bold ? 1.04f : 1.0f;
        if (c == ' ') return 0.25f * scale;
        if (c == 'i' || c == 'l' || c == 'I' || c == '.' || c == ',' || c == ':' || c == ';' || c == '\'' || c == '!') {
            return 0.28f * scale;
        }
        if (c == 'f' || c == 'j' || c == 'r' || c == 't' || c == '(' || c == ')' || c == '-') {
            return 0.34f * scale;
        }
        if (c == 'm' || c == 'w' || c == 'M' || c == 'W' || c == '&' || c == '@') {
            return 0.78f * scale;
        }
        if (Character.isUpperCase(c)) {
            return 0.61f * scale;
        }
        if (Character.isDigit(c)) {
            return 0.50f * scale;
        }
        return 0.45f * scale;
    }

    private static String escapePdfString(String text) {
        StringBuilder out = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' || c == '(' || c == ')') {
                out.append('\\').append(c);
            } else if (c >= 32 && c <= 126) {
                out.append(c);
            } else if (c == '\u2013' || c == '\u2014') {
                out.append('-');
            } else if (c == '\u2018' || c == '\u2019') {
                out.append('\'');
            } else if (c == '\u201C' || c == '\u201D') {
                out.append('"');
            } else if (c <= 255) {
                out.append(c);
            } else {
                out.append('?');
            }
        }
        return out.toString();
    }
}
