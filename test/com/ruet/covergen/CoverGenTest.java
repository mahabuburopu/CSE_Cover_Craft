package com.ruet.covergen;

import com.ruet.covergen.generator.DocxCoverPageGenerator;
import com.ruet.covergen.generator.PdfCoverPageGenerator;
import com.ruet.covergen.layout.CoverLayout;
import com.ruet.covergen.model.Course;
import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;
import com.ruet.covergen.repository.CourseRepository;
import com.ruet.covergen.repository.TeacherRepository;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Self-contained verification test suite for courses, teachers, session, and OOXML .docx generation.
 */
public final class CoverGenTest {
    private CoverGenTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path resourceDir = baseDir.resolve("resources");
        Path dataDir = Files.createTempDirectory("covergen-test");

        // 1. Test CourseRepository
        CourseRepository courseRepo = new CourseRepository(resourceDir, dataDir);
        assertTrue(courseRepo.findAll().size() >= 85, "Expected >= 85 RUET CSE courses, got " + courseRepo.findAll().size());

        Optional<Course> cse2206 = courseRepo.findByCode("cse2206");
        assertTrue(cse2206.isPresent(), "CSE 2206 lookup failed");
        assertEquals("Microprocessors, Microcontrollers and Assembly Language Sessional", cse2206.get().getTitle());

        Optional<Course> thesis2 = courseRepo.findByCode("CSE 4000 (II)");
        assertTrue(thesis2.isPresent(), "CSE 4000 (II) lookup failed");
        assertEquals("CSE 4000", thesis2.get().getPrintedCode());

        Optional<Course> ml = courseRepo.findByCode("CSE 4203");
        assertTrue(ml.isPresent() && ml.get().getTitle().equals("Machine Learning"), "CSE 4203 lookup failed");

        // 2. Test TeacherRepository (full RUET directory & alphabetical sorting)
        TeacherRepository teacherRepo = new TeacherRepository(resourceDir, dataDir);
        assertTrue(teacherRepo.findAll().size() >= 450, "Expected >= 450 RUET teachers, got " + teacherRepo.findAll().size());
        assertTrue(teacherRepo.findAllDepartments().size() >= 18, "Expected >= 18 RUET departments/institutes");
        assertTrue(teacherRepo.findByDepartment("Computer Science & Engineering").size() >= 40, "CSE teacher count low");

        java.util.List<Teacher> allTeachers = teacherRepo.findAll();
        for (int i = 1; i < allTeachers.size(); i++) {
            String prev = allTeachers.get(i - 1).getName();
            String curr = allTeachers.get(i).getName();
            assertTrue(String.CASE_INSENSITIVE_ORDER.compare(prev, curr) <= 0,
                    "Teachers not sorted alphabetically: '" + prev + "' before '" + curr + "'");
        }

        Teacher sadia = teacherRepo.findByDepartment("Computer Science & Engineering").stream()
                .filter(t -> t.getName().equals("Sadia Zaman Mishu"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Sadia Zaman Mishu not found"));
        assertEquals("Assistant Professor", sadia.getDesignation());

        // 3. Test DocxCoverPageGenerator with Session & scaled fonts
        CoverPageData sample = CoverPageData.builder()
                .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
                .documentType("LAB REPORT")
                .courseNo(cse2206.get().getPrintedCode())
                .courseTitle(cse2206.get().getTitle())
                .itemLabel("Experiment no")
                .itemNumber("02")
                .studentInfo(new StudentInfo("Md. Mahabubur Rahman Raihan", "2403027", "A", "2024-25"))
                .teacher(sadia)
                .dateOfExperiment("02/12/2026")
                .dateOfSubmission("09/12/2026")
                .build();

        Path outFile = baseDir.resolve("build_test_cover.docx");
        Files.deleteIfExists(outFile);

        DocxCoverPageGenerator generator = new DocxCoverPageGenerator(resourceDir);
        generator.generate(sample, outFile);

        assertTrue(Files.exists(outFile), "Generated DOCX does not exist");
        assertTrue(Files.size(outFile) > 5000, "Generated DOCX unexpectedly small");

        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(outFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), zis.readAllBytes());
            }
        }

        for (String expected : new String[]{
                "[Content_Types].xml",
                "_rels/.rels",
                "word/_rels/document.xml.rels",
                "word/styles.xml",
                "word/document.xml",
                "word/media/ruet_logo.png"
        }) {
            assertTrue(entries.containsKey(expected), "Missing ZIP entry: " + expected);
        }

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (e.getKey().endsWith(".xml") || e.getKey().endsWith(".rels")) {
                dbf.newDocumentBuilder().parse(new ByteArrayInputStream(e.getValue()));
            }
        }

        String docXml = new String(entries.get("word/document.xml"), StandardCharsets.UTF_8);
        for (String expectedText : new String[]{
                "RAJSHAHI UNIVERSITY OF ENGINEERING &amp; TECHNOLOGY",
                "LAB REPORT",
                "CSE 2206",
                "Microprocessors, Microcontrollers and Assembly Language Sessional",
                "Md. Mahabubur Rahman Raihan",
                "2403027",
                "Section: A",
                "Session: 2024-25",
                "Sadia Zaman Mishu",
                "Assistant Professor,",
                "Date of Experiment: 02/12/2026",
                "Date of Submission: 09/12/2026",
                "w:sz w:val=\"32\"",
                "w:sz w:val=\"34\"",
                "w:sz w:val=\"28\""
        }) {
            assertTrue(docXml.contains(expectedText), "document.xml missing: " + expectedText);
        }

        Files.deleteIfExists(outFile);

        // 4. Test the crest sizing and the one-page layout budget
        assertTrue(CoverLayout.LOGO_HEIGHT_PT > 169f,
                "Crest must be larger than the previous 169 pt, got " + CoverLayout.LOGO_HEIGHT_PT);
        assertEquals(Math.round(CoverLayout.LOGO_HEIGHT_PT * 12700L), CoverLayout.LOGO_HEIGHT_EMU,
                "EMU height must match the point height");

        // The crest is bigger than before, and all three renderers must agree on the size,
        // otherwise the live preview stops matching the exported document.
        assertTrue(CoverLayout.LOGO_HEIGHT_PT > 169f,
                "Crest must be larger than the previous 169 pt, got " + CoverLayout.LOGO_HEIGHT_PT);
        assertEquals(Math.round(CoverLayout.LOGO_HEIGHT_PT * 12700L), CoverLayout.LOGO_HEIGHT_EMU,
                "EMU height must match the point height");
        assertTrue(docXml.contains("cy=\"" + CoverLayout.LOGO_HEIGHT_EMU + "\""),
                "DOCX crest extent must use the shared logo height");

        // The whole cover must still fit on a single A4 sheet (16838 - 1000 - 960 twips).
        final int pageContentHeight = 16838 - 1000 - 960;
        int bodyHeight = DocxCoverPageGenerator.measureBodyHeightTwips(docXml);
        assertTrue(bodyHeight <= pageContentHeight,
                "Cover content overflows a single A4 page: " + bodyHeight + " twips");

        // The band above the submission block is what absorbs the crest growth, so the cover
        // fills the sheet instead of spilling onto a second page.
        assertTrue(docxSpacerTwips(docXml) > 0,
                "The submission block must be separated from the details table");

        // The department name sits on the line directly under the university name.
        String universityText = "RAJSHAHI UNIVERSITY OF ENGINEERING &amp; TECHNOLOGY";
        int universityAt = docXml.indexOf(universityText);
        assertTrue(universityAt >= 0, "The university name is missing from the cover page");
        int departmentAt = docXml.indexOf("Department of Computer Science and Engineering");
        assertTrue(departmentAt >= 0, "The department line is missing from the cover page");
        assertTrue(departmentAt > universityAt,
                "The department line must come after the university name");
        String between = docXml.substring(universityAt, departmentAt);
        assertTrue(between.indexOf("LAB REPORT") < 0,
                "The department line must sit directly under the university name");

        // 5. The fullest cover must also fit on one sheet: every detail row populated,
        //    a Section and a Session, and the longest possible course title.
        Path fullFile = baseDir.resolve("build_test_cover_full.docx");
        Files.deleteIfExists(fullFile);
        CoverPageData full = CoverPageData.builder()
                .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
                .documentType("LAB REPORT")
                .courseNo("CSE 2206")
                .courseTitle("Microprocessors, Microcontrollers and Assembly Language Sessional")
                .itemLabel("Experiment no")
                .itemNumber("02")
                .topicLabel("Experiment name")
                .topicValue("Arithmetic and Logical Instructions")
                .studentInfo(new StudentInfo("Md. Mahabubur Rahman Raihan", "2403027", "A",
                        "2024-25"))
                .teacher(new Teacher("Sadia Zaman Mishu", "Assistant Professor", "Computer Science & Engineering"))
                .dateOfExperiment("02/12/2026")
                .dateOfSubmission("09/12/2026")
                .build();
        new DocxCoverPageGenerator(resourceDir).generate(full, fullFile);
        assertTrue(Files.exists(fullFile), "Generated full DOCX does not exist");
        String fullXml = new String(readEntry(fullFile, "word/document.xml"), StandardCharsets.UTF_8);
        int fullHeight = DocxCoverPageGenerator.measureBodyHeightTwips(fullXml);
        assertTrue(fullHeight <= pageContentHeight,
                "Full cover overflows a single A4 page: " + fullHeight + " twips");
        Files.deleteIfExists(fullFile);

        // 6. Test PdfCoverPageGenerator
        Path pdfFile = baseDir.resolve("build_test_cover.pdf");
        Files.deleteIfExists(pdfFile);

        PdfCoverPageGenerator pdfGenerator = new PdfCoverPageGenerator(resourceDir);
        pdfGenerator.generate(sample, pdfFile);

        assertTrue(Files.exists(pdfFile), "Generated PDF does not exist");
        byte[] pdfBytes = Files.readAllBytes(pdfFile);
        assertTrue(pdfBytes.length > 5000, "Generated PDF unexpectedly small");

        String pdfAscii = new String(pdfBytes, StandardCharsets.ISO_8859_1);
        assertTrue(pdfAscii.startsWith("%PDF-1.4"), "Missing %PDF-1.4 header");
        assertTrue(pdfAscii.contains("xref"), "Missing xref table");
        assertTrue(pdfAscii.contains("%%EOF"), "Missing %%EOF trailer");
        assertTrue(pdfAscii.contains("/Subtype /Image"), "Missing embedded RUET logo image XObject");

        // Extract and decompress object 6 (content stream) to verify text content
        int obj6Idx = pdfAscii.indexOf("6 0 obj\n");
        assertTrue(obj6Idx > 0, "Missing object 6");
        int streamStart = pdfAscii.indexOf("stream\n", obj6Idx) + "stream\n".length();
        int streamEnd = pdfAscii.indexOf("\nendstream", streamStart);
        byte[] compressedContent = new byte[streamEnd - streamStart];
        System.arraycopy(pdfBytes, streamStart, compressedContent, 0, compressedContent.length);

        String decompressedStream;
        try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(compressedContent))) {
            decompressedStream = new String(iis.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
        for (String expectedPdfText : new String[]{
                "RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY",
                "LAB REPORT",
                "CSE 2206",
                "Md. Mahabubur Rahman Raihan",
                "2403027",
                "Section: A",
                "Session: 2024-25",
                "Sadia Zaman Mishu",
                "Assistant Professor,",
                "Date of Experiment: 02/12/2026",
                "Date of Submission: 09/12/2026"
        }) {
            assertTrue(decompressedStream.contains(expectedPdfText), "PDF content stream missing: " + expectedPdfText);
        }

        // The PDF crest must be drawn at the same height as the DOCX crest.
        java.util.regex.Matcher imgXform = java.util.regex.Pattern
                .compile("q ([0-9.]+) 0 0 ([0-9.]+) ([0-9.-]+) ([0-9.-]+) cm /Im1 Do Q")
                .matcher(decompressedStream);
        assertTrue(imgXform.find(), "PDF content stream is missing the crest placement");
        assertEquals(Math.round(CoverLayout.LOGO_HEIGHT_PT * 100), Math.round(Double.parseDouble(imgXform.group(2)) * 100),
                "PDF crest height must match the shared logo height");

        // The dates must stay anchored at the bottom of the A4 page.
        // The PDF uses bottom-up coordinates: 841.89 - 782 = 59.89.
        assertTrue(decompressedStream.contains("54.00 59.89 Td"),
                "PDF date row is no longer anchored at the bottom of the page");

        Files.deleteIfExists(pdfFile);
        System.out.println("ALL TESTS PASSED (DOCX + PDF)! Courses=" + courseRepo.findAll().size()
                + ", Teachers=" + teacherRepo.findAll().size());
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected '" + expected + "' but got '" + actual + "'");
        }
    }

    private static void assertEquals(long expected, long actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " (expected " + expected + ", got " + actual + ")");
        }
    }

    /** Reads a single entry from a generated DOCX archive. */
    private static byte[] readEntry(Path docx, String name) throws java.io.IOException {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(docx.toFile())) {
            java.util.zip.ZipEntry entry = zip.getEntry(name);
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    /**
     * Height of the flexible band that separates the details table from the submission block.
     */
    private static int docxSpacerTwips(String docXml) {
        // The spacer is the empty paragraph that sits right before the submission table.
        int submissionTable = docXml.indexOf("Submitted by");
        if (submissionTable < 0) {
            throw new AssertionError("Could not locate the submission table in the DOCX");
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<w:p><w:pPr><w:spacing w:before=\"(\\d+)\" w:after=\"0\"/></w:pPr></w:p>")
                .matcher(docXml.substring(0, submissionTable));
        int spacer = -1;
        while (m.find()) {
            spacer = Integer.parseInt(m.group(1));
        }
        if (spacer < 0) {
            throw new AssertionError("Could not find the spacer paragraph in the DOCX");
        }
        return spacer;
    }
}
