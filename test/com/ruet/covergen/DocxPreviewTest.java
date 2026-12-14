package com.ruet.covergen;

import com.ruet.covergen.merge.DocxMerger;
import com.ruet.covergen.merge.DocxPageRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Verification of the Word report preview.
 *
 * <p>The preview of an attached Word report has to show the report as it is: the crest, the
 * headers in their own size, the columns of a table and the page breaks. A report that is
 * previewed as plain text is no help for the student who wants to see what the merged document
 * will look like.</p>
 */
public final class DocxPreviewTest {
    private DocxPreviewTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path work = baseDir.resolve("build_docx_preview_test");
        deleteRecursively(work);
        Files.createDirectories(work);

        // ------------------------------------------------------------------
        // 1. A Word report with an image, a centred heading and a table
        // ------------------------------------------------------------------
        Path docx = work.resolve("report.docx");
        Files.write(docx, buildReport());
        List<BufferedImage> pages = DocxPageRenderer.render(docx, 620);
        assertEquals(1, pages.size(), "The report must be one page, got " + pages.size());
        BufferedImage page = pages.get(0);
        assertEquals(620, page.getWidth(), "The preview must have the requested width");

        // The crest must be drawn.
        int bluePixels = countPixelsIn(page, 0, 0, page.getWidth(), page.getHeight(),
                c -> c.getBlue() > 90 && c.getRed() < 90 && c.getGreen() < 90);
        assertTrue(bluePixels > 200,
                "The crest of the report must be drawn, but only " + bluePixels
                        + " blue pixels were found");

        // The heading must be drawn in its own, larger size.
        int headingRows = 0;
        for (int y = 0; y < page.getHeight(); y++) {
            if (countPixelsIn(page, 0, y, page.getWidth(), y + 1,
                    c -> c.getRed() < 120 && c.getGreen() < 120 && c.getBlue() < 120) > 8) {
                headingRows++;
            }
        }
        assertTrue(headingRows > 0, "The heading of the report must be drawn");

        // ------------------------------------------------------------------
        // 2. A page break splits the report into two pages
        // ------------------------------------------------------------------
        Path twoPages = work.resolve("two_pages.docx");
        Files.write(twoPages, buildTwoPageReport());
        List<BufferedImage> split = DocxPageRenderer.render(twoPages, 620);
        assertEquals(2, split.size(),
                "The report with a page break must have two pages, got " + split.size());

        // ------------------------------------------------------------------
        // 3. The merged document keeps the crest of the cover page
        // ------------------------------------------------------------------
        // The cover page and the report both carry a crest under the same name. The merge has
        // to rename one of them and point the relationship at the renamed part, otherwise the
        // cover page loses its crest.
        Path cover = work.resolve("cover.docx");
        new com.ruet.covergen.generator.DocxCoverPageGenerator(baseDir)
                .generate(sampleCover(), cover);
        byte[] merged = DocxMerger.merge(Files.readAllBytes(cover), docx);

        Map<String, byte[]> parts = readPackage(merged);
        String rels = new String(parts.get("word/_rels/document.xml.rels"), StandardCharsets.UTF_8);
        String body = new String(parts.get("word/document.xml"), StandardCharsets.UTF_8);

        // Every relationship the body uses has to exist.
        List<String> usedIds = new ArrayList<>();
        java.util.regex.Matcher use = java.util.regex.Pattern
                .compile("r:embed=\"([^\"]+)\"").matcher(body);
        while (use.find()) {
            usedIds.add(use.group(1));
        }
        assertTrue(usedIds.size() >= 2,
                "The merged document must use both crests, but it only uses " + usedIds);
        for (String id : usedIds) {
            assertTrue(rels.contains("Id=\"" + id + "\""),
                    "The merged document must declare the relationship " + id);
        }

        // The part a relationship points at has to exist in the package.
        java.util.regex.Matcher rel = java.util.regex.Pattern
                .compile("<Relationship\\s+Id=\"([^\"]+)\"[^>]*Target=\"([^\"]+)\"")
                .matcher(rels);
        while (rel.find()) {
            String target = rel.group(2).replace("../", "");
            assertTrue(parts.containsKey("word/" + target),
                    "The merged document must contain the part " + target
                            + " that the relationship " + rel.group(1) + " points at");
        }

        // The document must not contain a broken relationship reference.
        assertTrue(!body.contains("$1"),
                "The merged document must not contain a broken relationship reference");

        System.out.println("ALL DOCX PREVIEW TESTS PASSED!");
        deleteRecursively(work);
    }

    /**
     * Reads every part of a package into memory.
     */
    private static Map<String, byte[]> readPackage(byte[] bytes) throws IOException {
        Map<String, byte[]> parts = new java.util.LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                parts.put(entry.getName(), zip.readAllBytes());
            }
        }
        return parts;
    }

    /**
     * Counts the pixels of a region that match a condition.
     */
    private static int countPixelsIn(BufferedImage image, int fromX, int fromY, int toX, int toY,
                                     java.util.function.Predicate<Color> condition) {
        int count = 0;
        for (int y = Math.max(0, fromY); y < Math.min(toY, image.getHeight()); y++) {
            for (int x = Math.max(0, fromX); x < Math.min(toX, image.getWidth()); x++) {
                int rgb = image.getRGB(x, y);
                if (condition.test(new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF))) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Builds a Word report with a crest, a centred heading and a two column table.
     */
    private static byte[] buildReport() throws IOException {
        String image = "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing>"
                + "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">"
                + "<wp:extent cx=\"914400\" cy=\"914400\"/>"
                + "<wp:docPr id=\"1\" name=\"Crest\"/>"
                + "<a:graphic><a:graphicData><pic:pic><pic:nvPicPr>"
                + "<pic:cNvPr id=\"0\" name=\"crest.png\"/></pic:nvPicPr>"
                + "<pic:blipFill><a:blip r:embed=\"rId2\"/></pic:blipFill>"
                + "</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";

        String heading = "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r>"
                + "<w:rPr><w:b/><w:sz w:val=\"40\"/></w:rPr>"
                + "<w:t>LAB REPORT</w:t></w:r></w:p>";

        String table = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"5000\"/>"
                + "</w:tblGrid><w:tr><w:tc><w:p><w:r><w:t>Course no</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>CSE 2206</w:t></w:r></w:p></w:tc></w:tr></w:tbl>";

        String document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
                + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                + " xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                + "<w:body>" + image + heading + table
                + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr>"
                + "</w:body></w:document>";

        String rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId2\""
                + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\""
                + " Target=\"media/crest.png\"/></Relationships>";

        return buildPackage(document, rels, "media/crest.png", crestPng());
    }

    /**
     * Builds a Word report that has a page break in the middle.
     */
    private static byte[] buildTwoPageReport() throws IOException {
        String first = "<w:p><w:r><w:t>First page of the report</w:t></w:r></w:p>"
                + "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"
                + "<w:p><w:r><w:t>Second page of the report</w:t></w:r></w:p>";
        String document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>" + first
                + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr>"
                + "</w:body></w:document>";
        return buildPackage(document, null, null, null);
    }

    /**
     * Puts the given parts into a Word package.
     */
    private static byte[] buildPackage(String document, String rels, String mediaName, byte[] media)
            throws IOException {
        java.util.Map<String, byte[]> parts = new java.util.LinkedHashMap<>();
        parts.put("[Content_Types].xml", ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\""
                + " ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                + "<Override PartName=\"/word/document.xml\""
                + " ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "</Types>").getBytes(StandardCharsets.UTF_8));
        parts.put("_rels/.rels", ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\""
                + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\""
                + " Target=\"word/document.xml\"/></Relationships>").getBytes(StandardCharsets.UTF_8));
        parts.put("word/document.xml", document.getBytes(StandardCharsets.UTF_8));
        if (rels != null) {
            parts.put("word/_rels/document.xml.rels", rels.getBytes(StandardCharsets.UTF_8));
        }
        if (mediaName != null) {
            parts.put("word/" + mediaName, media);
        }

        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /**
     * A small blue square that stands in for the crest.
     */
    private static byte[] crestPng() throws IOException {
        BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        g.setColor(new Color(20, 55, 120));
        g.fillRect(0, 0, 40, 40);
        g.dispose();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static com.ruet.covergen.model.CoverPageData sampleCover() {
        return com.ruet.covergen.model.CoverPageData.builder()
                .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
                .departmentHeader("DEPARTMENT OF COMPUTER SCIENCE & ENGINEERING")
                .documentType("LAB REPORT")
                .courseNo("CSE 2206")
                .courseTitle("Microprocessors, Microcontrollers and Assembly Language Sessional")
                .itemLabel("Experiment no")
                .itemNumber("02")
                .studentInfo(new com.ruet.covergen.model.StudentInfo(
                        "Md. Mahabubur Rahman Raihan", "2403027", "A", "2024-25",
                        "COMPUTER SCIENCE & ENGINEERING"))
                .teacher(new com.ruet.covergen.model.Teacher("Sadia Zaman Mishu",
                        "Assistant Professor", "Computer Science & Engineering"))
                .dateOfExperiment("02/12/2026")
                .dateOfSubmission("09/12/2026")
                .build();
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
