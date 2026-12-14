package com.ruet.covergen.generator;

import com.ruet.covergen.layout.CoverLayout;
import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java OOXML (.docx) cover page generator producing a single-page A4 Word document
 * matching the official RUET Lab Report / Assignment cover page layout.
 */
public class DocxCoverPageGenerator implements DocumentGenerator {
    private static final String BUNDLED_LOGO = "/ruet_logo.png";
    private static final int CONTENT_WIDTH_TWIPS = 9746; // A4 (11906) - left (1080) - right (1080)
    private static final long TARGET_LOGO_HEIGHT_EMU = CoverLayout.LOGO_HEIGHT_EMU;

    /** Usable height of an A4 sheet: 16838 twips minus the 1000 top and 960 bottom margins. */
    private static final int PAGE_CONTENT_HEIGHT_TWIPS = 16838 - 1000 - 960;

    /**
     * Height kept free at the bottom of the sheet. Word's line layout varies slightly
     * between versions, so the cover is laid out a little shorter than the full page to
     * make sure it never spills onto a second sheet.
     */
    private static final int PAGE_SAFETY_TWIPS = 200;

    /** The band above the submission block never shrinks below this, so the layout stays readable. */
    private static final int MIN_SPACER_TWIPS = 300;

    private final Path fallbackLogoPath;

    public DocxCoverPageGenerator(Path baseDir) {
        this.fallbackLogoPath = baseDir.resolve("resources").resolve("ruet_logo.png");
    }

    @Override
    public void generate(CoverPageData data, Path outputPath) throws IOException {
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }

        byte[] logoBytes = loadLogoBytes();
        long[] logoSizeEmu = computeLogoSizeEmu(logoBytes);

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outputPath))) {
            writeEntry(zos, "[Content_Types].xml", buildContentTypesXml());
            writeEntry(zos, "_rels/.rels", buildRootRelsXml());
            writeEntry(zos, "word/_rels/document.xml.rels", buildDocumentRelsXml());
            writeEntry(zos, "word/styles.xml", buildStylesXml());
            writeEntry(zos, "word/document.xml", buildDocumentXml(data, logoSizeEmu[0], logoSizeEmu[1]));
            if (logoBytes.length > 0) {
                writeBinaryEntry(zos, "word/media/ruet_logo.png", logoBytes);
            }
        }
    }

    private byte[] loadLogoBytes() throws IOException {
        try (InputStream stream = DocxCoverPageGenerator.class.getResourceAsStream(BUNDLED_LOGO)) {
            if (stream != null) {
                return stream.readAllBytes();
            }
        }
        if (Files.exists(fallbackLogoPath)) {
            return Files.readAllBytes(fallbackLogoPath);
        }
        return new byte[0];
    }

    private long[] computeLogoSizeEmu(byte[] logoBytes) {
        if (logoBytes.length == 0) {
            return new long[]{1200000L, TARGET_LOGO_HEIGHT_EMU};
        }
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(logoBytes));
            if (img != null && img.getHeight() > 0) {
                long widthEmu = Math.round((double) img.getWidth() / img.getHeight() * TARGET_LOGO_HEIGHT_EMU);
                return new long[]{widthEmu, TARGET_LOGO_HEIGHT_EMU};
            }
        } catch (IOException ignored) {
            // Fall back to default aspect ratio
        }
        return new long[]{1200000L, TARGET_LOGO_HEIGHT_EMU};
    }

    private void writeEntry(ZipOutputStream zos, String name, String xmlContent) throws IOException {
        writeBinaryEntry(zos, name, xmlContent.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBinaryEntry(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        zos.putNextEntry(entry);
        zos.write(bytes);
        zos.closeEntry();
    }

    private String buildContentTypesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n"
                + "  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n"
                + "  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n"
                + "  <Default Extension=\"png\" ContentType=\"image/png\"/>\n"
                + "  <Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>\n"
                + "  <Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>\n"
                + "</Types>\n";
    }

    private String buildRootRelsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
                + "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>\n"
                + "</Relationships>\n";
    }

    private String buildDocumentRelsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
                + "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>\n"
                + "  <Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/ruet_logo.png\"/>\n"
                + "</Relationships>\n";
    }

    private String buildStylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n"
                + "  <w:docDefaults>\n"
                + "    <w:rPrDefault>\n"
                + "      <w:rPr>\n"
                + "        <w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\"/>\n"
                + "        <w:color w:val=\"000000\"/>\n"
                + "        <w:sz w:val=\"26\"/>\n"
                + "        <w:szCs w:val=\"26\"/>\n"
                + "      </w:rPr>\n"
                + "    </w:rPrDefault>\n"
                + "    <w:pPrDefault>\n"
                + "      <w:pPr>\n"
                + "        <w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/>\n"
                + "      </w:pPr>\n"
                + "    </w:pPrDefault>\n"
                + "  </w:docDefaults>\n"
                + "  <w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">\n"
                + "    <w:name w:val=\"Normal\"/>\n"
                + "    <w:qFormat/>\n"
                + "  </w:style>\n"
                + "</w:styles>\n";
    }

    private String buildDocumentXml(CoverPageData data, long logoWidthEmu, long logoHeightEmu) {
        // Two passes: the first one measures how much height the fixed content needs,
        // the second one inserts a spacer that makes the cover fill exactly one A4 page.
        int spacerTwips = MIN_SPACER_TWIPS;
        for (int pass = 0; pass < 2; pass++) {
            String xml = buildDocumentXmlWithSpacer(data, logoWidthEmu, logoHeightEmu, spacerTwips);
            if (pass == 1) {
                return xml;
            }
            int fixed = measureBodyHeightTwips(xml) - spacerTwips;
            int fitted = PAGE_CONTENT_HEIGHT_TWIPS - PAGE_SAFETY_TWIPS - fixed;
            if (fitted == spacerTwips) {
                return xml;
            }
            spacerTwips = Math.max(MIN_SPACER_TWIPS, fitted);
        }
        return buildDocumentXmlWithSpacer(data, logoWidthEmu, logoHeightEmu, spacerTwips);
    }

    /**
     * Measures the height of the document body in twips.
     *
     * <p>Each paragraph contributes its spacing plus its line height; an inline image
     * contributes its own height. This mirrors how Word lays the cover out, and it is used
     * to size the band above the submission block so the cover never spills onto a second
     * page.</p>
     */
    public static int measureBodyHeightTwips(String documentXml) {
        String body = documentXml.replaceAll("<w:rPr>.*?</w:rPr>", "");
        int height = 0;

        java.util.regex.Matcher image = java.util.regex.Pattern
                .compile("<wp:extent cx=\"\\d+\" cy=\"(\\d+)\"/>")
                .matcher(body);
        while (image.find()) {
            height += (int) Math.round(Long.parseLong(image.group(1)) / 635.0); // EMU -> twips
        }

        java.util.regex.Matcher paragraph = java.util.regex.Pattern
                .compile("<w:p[ >](.*?)</w:p>", java.util.regex.Pattern.DOTALL)
                .matcher(body);
        while (paragraph.find()) {
            String p = paragraph.group(1);
            int before = 0;
            int after = 0;
            java.util.regex.Matcher spacing = java.util.regex.Pattern
                    .compile("<w:spacing w:before=\"(\\d+)\" w:after=\"(\\d+)\"")
                    .matcher(p);
            if (spacing.find()) {
                before = Integer.parseInt(spacing.group(1));
                after = Integer.parseInt(spacing.group(2));
            }
            int line = 0;
            java.util.regex.Matcher lineHeight = java.util.regex.Pattern
                    .compile("w:line=\"(\\d+)\"")
                    .matcher(p);
            if (lineHeight.find()) {
                line = Integer.parseInt(lineHeight.group(1));
            } else {
                java.util.regex.Matcher size = java.util.regex.Pattern
                        .compile("<w:sz w:val=\"(\\d+)\"/>")
                        .matcher(p);
                if (size.find()) {
                    line = Integer.parseInt(size.group(1)) * 10; // half-points -> twips
                }
            }
            height += before + after + line;
        }
        return height;
    }

    private String buildDocumentXmlWithSpacer(CoverPageData data, long logoWidthEmu, long logoHeightEmu,
                                              int spacerTwips) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" ")
          .append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" ")
          .append("xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" ")
          .append("xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" ")
          .append("xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\n");
        sb.append("  <w:body>\n");

        // Motto (12.5 pt)
        sb.append(centeredParagraph("Heaven's Light is Our Guide", 25, false, false, 0, 80));

        // Logo
        sb.append(logoParagraph(logoWidthEmu, logoHeightEmu));

        // University Header (16 pt bold)
        sb.append(centeredParagraph(data.getUniversityHeader(), 32, true, false, 60, 300));

        // Department line (14 pt bold) directly under the university name
        String deptHeader = data.getDepartmentHeader();
        if (deptHeader != null && !deptHeader.isEmpty()) {
            sb.append(centeredParagraph(deptHeader, 28, true, false, 0, 300));
        }

        // Document Type (17 pt bold underlined)
        String docType = data.getDocumentType().isEmpty() ? "LAB REPORT" : data.getDocumentType();
        sb.append(centeredParagraph(docType, 34, true, true, 0, 480));

        // Course & Experiment/Assignment details table (14 pt)
        sb.append(buildDetailsTable(data));

        // Dynamic vertical spacer so Submitted by/to + Dates fill the single A4 page cleanly.
        // The spacer is derived from the real page budget rather than a fixed penalty, so a
        // taller crest (or an extra detail row) is absorbed instead of spilling onto page two.
        sb.append("    <w:p><w:pPr><w:spacing w:before=\"").append(spacerTwips)
          .append("\" w:after=\"0\"/></w:pPr></w:p>\n");

        // Submitted by | Submitted to table with center vertical line
        sb.append(buildSubmissionTable(data.getStudentInfo(), data.getTeacher()));

        // Bottom Dates row
        if (!data.getDateOfExperiment().isEmpty() || !data.getDateOfSubmission().isEmpty()) {
            sb.append("    <w:p><w:pPr><w:spacing w:before=\"420\" w:after=\"0\"/></w:pPr></w:p>\n");
            sb.append(buildDatesTable(data.getDateOfExperiment(), data.getDateOfSubmission()));
        }

        // A4 page setup (11906 x 16838 twips)
        sb.append("    <w:sectPr>\n")
          .append("      <w:pgSz w:w=\"11906\" w:h=\"16838\"/>\n")
          .append("      <w:pgMar w:top=\"1000\" w:right=\"1080\" w:bottom=\"960\" w:left=\"1080\" w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/>\n")
          .append("    </w:sectPr>\n");

        sb.append("  </w:body>\n");
        sb.append("</w:document>\n");
        return sb.toString();
    }

    private String centeredParagraph(String text, int halfPoints, boolean bold, boolean underline, int spaceBefore, int spaceAfter) {
        return "    <w:p>\n"
                + "      <w:pPr><w:jc w:val=\"center\"/><w:spacing w:before=\"" + spaceBefore + "\" w:after=\"" + spaceAfter + "\"/></w:pPr>\n"
                + runXml(text, halfPoints, bold, underline)
                + "    </w:p>\n";
    }

    private String logoParagraph(long cx, long cy) {
        return "    <w:p>\n"
                + "      <w:pPr><w:jc w:val=\"center\"/><w:spacing w:before=\"0\" w:after=\"" + CoverLayout.LOGO_GAP_TWIPS + "\"/></w:pPr>\n"
                + "      <w:r>\n"
                + "        <w:drawing>\n"
                + "          <wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">\n"
                + "            <wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/>\n"
                + "            <wp:docPr id=\"1\" name=\"RUET Logo\"/>\n"
                + "            <wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>\n"
                + "            <a:graphic>\n"
                + "              <a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\n"
                + "                <pic:pic>\n"
                + "                  <pic:nvPicPr>\n"
                + "                    <pic:cNvPr id=\"0\" name=\"ruet_logo.png\"/>\n"
                + "                    <pic:cNvPicPr/>\n"
                + "                  </pic:nvPicPr>\n"
                + "                  <pic:blipFill>\n"
                + "                    <a:blip r:embed=\"rId2\"/>\n"
                + "                    <a:stretch><a:fillRect/></a:stretch>\n"
                + "                  </pic:blipFill>\n"
                + "                  <pic:spPr>\n"
                + "                    <a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm>\n"
                + "                    <a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>\n"
                + "                  </pic:spPr>\n"
                + "                </pic:pic>\n"
                + "              </a:graphicData>\n"
                + "            </a:graphic>\n"
                + "          </wp:inline>\n"
                + "        </w:drawing>\n"
                + "      </w:r>\n"
                + "    </w:p>\n";
    }

    private String buildDetailsTable(CoverPageData data) {
        int col1 = 2350;
        int col2 = 360;
        int col3 = CONTENT_WIDTH_TWIPS - col1 - col2;

        StringBuilder sb = new StringBuilder();
        sb.append("    <w:tbl>\n")
          .append("      <w:tblPr>\n")
          .append("        <w:tblW w:w=\"").append(CONTENT_WIDTH_TWIPS).append("\" w:type=\"dxa\"/>\n")
          .append("        <w:tblLayout w:type=\"fixed\"/>\n")
          .append(noBordersXml())
          .append("      </w:tblPr>\n")
          .append("      <w:tblGrid>\n")
          .append("        <w:gridCol w:w=\"").append(col1).append("\"/>\n")
          .append("        <w:gridCol w:w=\"").append(col2).append("\"/>\n")
          .append("        <w:gridCol w:w=\"").append(col3).append("\"/>\n")
          .append("      </w:tblGrid>\n");

        sb.append(detailRow("Course no", data.getCourseNo(), col1, col2, col3));
        sb.append(detailRow("Course title", data.getCourseTitle(), col1, col2, col3));

        if (!data.getItemNumber().isEmpty()) {
            String label = data.getItemLabel().isEmpty() ? "Experiment no" : data.getItemLabel();
            sb.append(detailRow(label, data.getItemNumber(), col1, col2, col3));
        }

        if (!data.getTopicValue().isEmpty()) {
            String label = data.getTopicLabel().isEmpty() ? "Experiment name" : data.getTopicLabel();
            sb.append(detailRow(label, data.getTopicValue(), col1, col2, col3));
        }

        sb.append("    </w:tbl>\n");
        return sb.toString();
    }

    private String detailRow(String label, String value, int col1, int col2, int col3) {
        return "      <w:tr>\n"
                + detailCell(label, col1)
                + detailCell(":", col2)
                + detailCell(value, col3)
                + "      </w:tr>\n";
    }

    private String detailCell(String text, int widthTwips) {
        return "        <w:tc>\n"
                + "          <w:tcPr><w:tcW w:w=\"" + widthTwips + "\" w:type=\"dxa\"/></w:tcPr>\n"
                + "          <w:p>\n"
                + "            <w:pPr><w:spacing w:before=\"60\" w:after=\"110\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr>\n"
                + runXml(text, 28, false, false)
                + "          </w:p>\n"
                + "        </w:tc>\n";
    }

    private String buildSubmissionTable(StudentInfo student, Teacher teacher) {
        int half = CONTENT_WIDTH_TWIPS / 2;
        StringBuilder sb = new StringBuilder();
        sb.append("    <w:tbl>\n")
          .append("      <w:tblPr>\n")
          .append("        <w:tblW w:w=\"").append(CONTENT_WIDTH_TWIPS).append("\" w:type=\"dxa\"/>\n")
          .append("        <w:tblLayout w:type=\"fixed\"/>\n")
          .append("        <w:tblBorders>\n")
          .append("          <w:top w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n")
          .append("          <w:left w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n")
          .append("          <w:bottom w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n")
          .append("          <w:right w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n")
          .append("          <w:insideH w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n")
          .append("          <w:insideV w:val=\"single\" w:sz=\"8\" w:space=\"0\" w:color=\"000000\"/>\n")
          .append("        </w:tblBorders>\n")
          .append("      </w:tblPr>\n")
          .append("      <w:tblGrid>\n")
          .append("        <w:gridCol w:w=\"").append(half).append("\"/>\n")
          .append("        <w:gridCol w:w=\"").append(CONTENT_WIDTH_TWIPS - half).append("\"/>\n")
          .append("      </w:tblGrid>\n")
          .append("      <w:tr>\n");

        // Left Cell: Submitted by (13.5 pt bold header, 12.5 pt body)
        sb.append("        <w:tc>\n")
          .append("          <w:tcPr>\n")
          .append("            <w:tcW w:w=\"").append(half).append("\" w:type=\"dxa\"/>\n")
          .append("            <w:tcMar><w:top w:w=\"40\" w:type=\"dxa\"/><w:left w:w=\"0\" w:type=\"dxa\"/><w:bottom w:w=\"40\" w:type=\"dxa\"/><w:right w:w=\"220\" w:type=\"dxa\"/></w:tcMar>\n")
          .append("          </w:tcPr>\n")
          .append(leftParagraph("Submitted by", 27, true, 0, 160))
          .append(leftParagraph("Name: " + student.getName(), 25, false, 0, 20))
          .append(leftParagraph("Roll: " + student.getRoll(), 25, false, 0, 20));
        if (!student.getSection().isEmpty()) {
            sb.append(leftParagraph("Section: " + student.getSection(), 25, false, 0, 20));
        }
        if (!student.getSession().isEmpty()) {
            sb.append(leftParagraph("Session: " + student.getSession(), 25, false, 0, 20));
        }
        // The student's department is not printed: the university name at the top of the
        // page already says which department this cover page belongs to.
        sb.append("        </w:tc>\n");

        // Right Cell: Submitted to
        sb.append("        <w:tc>\n")
          .append("          <w:tcPr>\n")
          .append("            <w:tcW w:w=\"").append(CONTENT_WIDTH_TWIPS - half).append("\" w:type=\"dxa\"/>\n")
          .append("            <w:tcMar><w:top w:w=\"40\" w:type=\"dxa\"/><w:left w:w=\"260\" w:type=\"dxa\"/><w:bottom w:w=\"40\" w:type=\"dxa\"/><w:right w:w=\"0\" w:type=\"dxa\"/></w:tcMar>\n")
          .append("          </w:tcPr>\n")
          .append(leftParagraph("Submitted to", 27, true, 0, 160))
          .append(leftParagraph(teacher.getName(), 25, false, 0, 20))
          .append(leftParagraph(teacher.getDesignation() + ",", 25, false, 0, 20))
          .append(leftParagraph(teacher.getFormattedDepartmentLine(), 25, false, 0, 0))
          .append("        </w:tc>\n");

        sb.append("      </w:tr>\n")
          .append("    </w:tbl>\n");
        return sb.toString();
    }

    private String buildDatesTable(String dateOfExperiment, String dateOfSubmission) {
        int half = CONTENT_WIDTH_TWIPS / 2;
        String leftText = dateOfExperiment.isEmpty() ? "" : "Date of Experiment: " + dateOfExperiment;
        String rightText = dateOfSubmission.isEmpty() ? "" : "Date of Submission: " + dateOfSubmission;

        return "    <w:tbl>\n"
                + "      <w:tblPr>\n"
                + "        <w:tblW w:w=\"" + CONTENT_WIDTH_TWIPS + "\" w:type=\"dxa\"/>\n"
                + "        <w:tblLayout w:type=\"fixed\"/>\n"
                + noBordersXml()
                + "      </w:tblPr>\n"
                + "      <w:tblGrid>\n"
                + "        <w:gridCol w:w=\"" + half + "\"/>\n"
                + "        <w:gridCol w:w=\"" + (CONTENT_WIDTH_TWIPS - half) + "\"/>\n"
                + "      </w:tblGrid>\n"
                + "      <w:tr>\n"
                + "        <w:tc>\n"
                + "          <w:tcPr><w:tcW w:w=\"" + half + "\" w:type=\"dxa\"/></w:tcPr>\n"
                + leftParagraph(leftText, 24, false, 0, 0)
                + "        </w:tc>\n"
                + "        <w:tc>\n"
                + "          <w:tcPr><w:tcW w:w=\"" + (CONTENT_WIDTH_TWIPS - half) + "\" w:type=\"dxa\"/></w:tcPr>\n"
                + rightParagraph(rightText, 24, false, 0, 0)
                + "        </w:tc>\n"
                + "      </w:tr>\n"
                + "    </w:tbl>\n";
    }

    private String leftParagraph(String text, int halfPoints, boolean bold, int spaceBefore, int spaceAfter) {
        return "          <w:p>\n"
                + "            <w:pPr><w:spacing w:before=\"" + spaceBefore + "\" w:after=\"" + spaceAfter + "\" w:line=\"250\" w:lineRule=\"auto\"/></w:pPr>\n"
                + runXml(text, halfPoints, bold, false)
                + "          </w:p>\n";
    }

    private String rightParagraph(String text, int halfPoints, boolean bold, int spaceBefore, int spaceAfter) {
        return "          <w:p>\n"
                + "            <w:pPr><w:jc w:val=\"right\"/><w:spacing w:before=\"" + spaceBefore + "\" w:after=\"" + spaceAfter + "\" w:line=\"250\" w:lineRule=\"auto\"/></w:pPr>\n"
                + runXml(text, halfPoints, bold, false)
                + "          </w:p>\n";
    }

    private String runXml(String text, int halfPoints, boolean bold, boolean underline) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder rPr = new StringBuilder();
        rPr.append("<w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\"/>");
        if (bold) {
            rPr.append("<w:b/>");
        }
        if (underline) {
            rPr.append("<w:u w:val=\"single\"/>");
        }
        rPr.append("<w:sz w:val=\"").append(halfPoints).append("\"/>");
        rPr.append("<w:szCs w:val=\"").append(halfPoints).append("\"/>");

        return "            <w:r><w:rPr>" + rPr + "</w:rPr><w:t xml:space=\"preserve\">"
                + escapeXml(text) + "</w:t></w:r>\n";
    }

    private static String noBordersXml() {
        return "        <w:tblBorders>\n"
                + "          <w:top w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "          <w:left w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "          <w:bottom w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "          <w:right w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "          <w:insideH w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "          <w:insideV w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>\n"
                + "        </w:tblBorders>\n";
    }

    private static String escapeXml(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        return out.toString();
    }
}
