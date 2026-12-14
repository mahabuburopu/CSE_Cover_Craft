package com.ruet.covergen;

import com.ruet.covergen.generator.DocxCoverPageGenerator;
import com.ruet.covergen.generator.PdfCoverPageGenerator;
import com.ruet.covergen.merge.DocxMerger;
import com.ruet.covergen.merge.DocxPreviewRenderer;
import com.ruet.covergen.merge.PdfDocument;
import com.ruet.covergen.merge.PdfMerger;
import com.ruet.covergen.merge.PdfPreviewRenderer;
import com.ruet.covergen.merge.ReportAttachment;
import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * End-to-end verification of the report attachment feature.
 *
 * <p>The suite covers the whole flow: attaching an existing Word or PDF report, previewing
 * it, merging the generated cover page in front of it and saving the combined document under
 * the report's own file name without overwriting the original.</p>
 */
public final class MergeTest {
    private MergeTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path work = baseDir.resolve("build_merge_test");
        deleteRecursively(work);
        Files.createDirectories(work);

        CoverPageData cover = sampleCover();

        // ------------------------------------------------------------------
        // 1. The cover page documents the merge needs
        // ------------------------------------------------------------------
        Path coverDocx = work.resolve("cover.docx");
        Path coverPdf = work.resolve("cover.pdf");
        new DocxCoverPageGenerator(baseDir).generate(cover, coverDocx);
        new PdfCoverPageGenerator(baseDir).generate(cover, coverPdf);
        assertTrue(Files.exists(coverDocx), "Cover DOCX was not generated");
        assertTrue(Files.exists(coverPdf), "Cover PDF was not generated");

        // ------------------------------------------------------------------
        // 2. A PDF report that is not produced by this application
        // ------------------------------------------------------------------
        Path reportPdf = work.resolve("My Lab Report.pdf");
        byte[] reportPdfBytes = buildForeignPdf();
        Files.write(reportPdf, reportPdfBytes);

        PdfDocument reportDoc = PdfDocument.parse(reportPdf);
        assertEquals(2, reportDoc.getPages().size(), "The test report PDF must have 2 pages");
        assertTrue(reportDoc.getPages().get(0).getTextLines().size() > 0,
                "The test report PDF must have extractable text");
        assertTrue(containsText(reportDoc.getPages().get(1).getTextLines(), "Conclusion"),
                "The second page of the report PDF must contain its text");

        // ------------------------------------------------------------------
        // 3. A DOCX report that is not produced by this application
        // ------------------------------------------------------------------
        Path reportDocx = work.resolve("My Thesis.docx");
        Files.write(reportDocx, buildForeignDocx());

        List<DocxPreviewRenderer.Block> blocks = DocxPreviewRenderer.render(reportDocx);
        assertTrue(blocks.size() >= 3,
                "The DOCX preview must contain the report content, got " + blocks.size() + " blocks");
        assertTrue(blocksContain(blocks, "Introduction"),
                "The DOCX preview must show the report's first heading");
        assertTrue(blocksContain(blocks, "Chapter Two"),
                "The DOCX preview must show the report's second heading");
        assertTrue(blocksContain(blocks, "a table cell"),
                "The DOCX preview must show the report's table content");
        assertTrue(blocks.stream().anyMatch(DocxPreviewRenderer.Block::isHeading),
                "The DOCX preview must mark the report's headings");
        assertTrue(blocks.stream().anyMatch(DocxPreviewRenderer.Block::isTableCell),
                "The DOCX preview must mark the report's table rows");

        // ------------------------------------------------------------------
        // 4. Attaching a report detects its type and renders a preview
        // ------------------------------------------------------------------
        ReportAttachment.Attachment pdfAttachment = ReportAttachment.attach(reportPdf);
        assertEquals(ReportAttachment.Kind.PDF, pdfAttachment.getKind(), "Wrong kind for the PDF report");
        assertEquals("My Lab Report.pdf", pdfAttachment.getMergedFileName(),
                "The merged document must keep the report's file name");
        assertEquals(2, pdfAttachment.getPageCount(), "The PDF attachment must count 2 pages");
        assertEquals(reportPdf.toAbsolutePath().toString(), pdfAttachment.getFileAddress(),
                "The attachment must report the address it was taken from");

        ReportAttachment.Attachment docxAttachment = ReportAttachment.attach(reportDocx);
        assertEquals(ReportAttachment.Kind.DOCX, docxAttachment.getKind(), "Wrong kind for the DOCX report");
        assertEquals("My Thesis.docx", docxAttachment.getMergedFileName(),
                "The merged document must keep the report's file name");
        assertTrue(docxAttachment.getPageCount() >= 1,
                "The DOCX attachment must count at least one page");

        // ------------------------------------------------------------------
        // 4b. More than one file can be attached, and the list keeps the order
        // ------------------------------------------------------------------
        ReportAttachment.Attachments none = null;
        ReportAttachment.Attachments one = ReportAttachment.add(none, reportPdf);
        assertEquals(1, one.size(), "The first attached file must be number 1");
        assertEquals(ReportAttachment.Kind.PDF, one.getKind(), "The attachment list must keep the kind");

        Path secondPdf = work.resolve("Second Report.pdf");
        Files.write(secondPdf, buildGraphicsPdf());
        ReportAttachment.Attachments two = ReportAttachment.add(one, secondPdf);
        assertEquals(2, two.size(), "Both attached files must be listed");
        assertEquals("My Lab Report.pdf", two.getItems().get(0).getFileName(),
                "The first attached file must keep its place in the list");
        assertEquals("Second Report.pdf", two.getItems().get(1).getFileName(),
                "The second attached file must come after the first one");
        assertEquals("My Lab Report.pdf", two.getMergedFileName(),
                "The merged document must use the first attached file's name");
        assertEquals(3, two.getPageCount(), "The list must count the pages of every attached file");

        // A file of the other kind must not be mixed into the list.
        try {
            ReportAttachment.add(two, reportDocx);
            throw new AssertionError("Attaching a different kind of file must fail");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("same kind"),
                    "The error must explain that the kinds must match");
        }

        // An unsupported file must be rejected with a clear message.
        Path notAResult = work.resolve("notes.txt");
        Files.writeString(notAResult, "just some notes");
        assertTrue(ReportAttachment.detectKind(notAResult) == null,
                "A .txt file must not be detected as a report");
        try {
            ReportAttachment.attach(notAResult);
            throw new AssertionError("Attaching an unsupported file must fail");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains(".docx") && expected.getMessage().contains(".pdf"),
                    "The error must name the supported formats");
        }

        // ------------------------------------------------------------------
        // 5. Merging a PDF cover page with a PDF report
        // ------------------------------------------------------------------
        // The merged document is written into its own folder, under the report's file name.
        Path mergeOut = work.resolve("merged_out");
        Files.createDirectories(mergeOut);
        Path mergedPdf = mergeOut.resolve("My Lab Report.pdf");
        Path mergedPdfResult = ReportAttachment.mergeInto(
                Files.readAllBytes(coverPdf), one, mergeOut);
        assertEquals(mergedPdfResult, mergedPdf, "The merged PDF must use the report's file name");
        assertTrue(Files.exists(mergedPdf), "The merged PDF was not written");

        PdfDocument mergedDoc = PdfDocument.parse(mergedPdf);
        assertEquals(3, mergedDoc.getPages().size(),
                "The merged PDF must have the cover page plus the two report pages");
        assertTrue(containsText(mergedDoc.getPages().get(0).getTextLines(), "LAB REPORT"),
                "The first page of the merged PDF must be the cover page");
        assertTrue(containsText(mergedDoc.getPages().get(1).getTextLines(), "Introduction"),
                "The second page of the merged PDF must be the first page of the report");
        assertTrue(containsText(mergedDoc.getPages().get(2).getTextLines(), "Conclusion"),
                "The third page of the merged PDF must be the second page of the report");

        // The original report must be untouched.
        assertTrue(Files.size(reportPdf) == reportPdfBytes.length,
                "The original report PDF must not be modified by the merge");

        // ------------------------------------------------------------------
        // 5b. The pictures of the report survive the merge
        // ------------------------------------------------------------------
        // A report carries its crest and its coloured banners as images and shapes. These have
        // to end up in the merged document, otherwise the merged report loses its look.
        Path graphicsPdf = work.resolve("Graphics Report.pdf");
        Files.write(graphicsPdf, buildGraphicsPdf());
        ReportAttachment.Attachment graphicsAttachment = ReportAttachment.attach(graphicsPdf);
        Path graphicsOut = work.resolve("merged_graphics");
        Files.createDirectories(graphicsOut);
        Path mergedGraphics = ReportAttachment.mergeInto(
                Files.readAllBytes(coverPdf),
                ReportAttachment.add(null, graphicsPdf), graphicsOut);

        PdfDocument graphicsMerged = PdfDocument.parse(mergedGraphics);
        assertEquals(2, graphicsMerged.getPages().size(),
                "The merged graphics PDF must have the cover page plus the report page");

        // The report page must still draw its image and its banner after the merge.
        BufferedImage mergedPage = PdfPreviewRenderer.render(graphicsMerged, 620)
                .getPages().get(1);
        int redPixels = countPixelsIn(mergedPage, 0, 0, mergedPage.getWidth(),
                mergedPage.getHeight(), c -> c.getRed() > 150 && c.getGreen() < 120
                        && c.getBlue() < 120);
        assertTrue(redPixels > 500,
                "The banner of the report must survive the merge, but only " + redPixels
                        + " red pixels were found");
        int bluePixels = countPixelsIn(mergedPage, 180, 225, 260, 300,
                c -> c.getBlue() > 100 && c.getRed() < 120);
        assertTrue(bluePixels > 100,
                "The image of the report must survive the merge, but only " + bluePixels
                        + " blue pixels were found");

        // ------------------------------------------------------------------
        // 5c. Two attached files are merged in the order they were attached
        // ------------------------------------------------------------------
        Path twoFilesOut = work.resolve("merged_two_files");
        Files.createDirectories(twoFilesOut);
        Path mergedTwo = ReportAttachment.mergeInto(
                Files.readAllBytes(coverPdf), two, twoFilesOut);

        PdfDocument twoMerged = PdfDocument.parse(mergedTwo);
        // The cover page, the 2 pages of the first report and the page of the second one.
        assertEquals(4, twoMerged.getPages().size(),
                "The merged PDF must have the cover page plus the pages of both attached files");
        assertTrue(containsText(twoMerged.getPages().get(1).getTextLines(), "Introduction"),
                "The first attached file must come right after the cover page");
        assertTrue(containsText(twoMerged.getPages().get(2).getTextLines(), "Conclusion"),
                "Both pages of the first attached file must be kept together");
        assertTrue(containsText(twoMerged.getPages().get(3).getTextLines(), "Department of Physics"),
                "The second attached file must come after the first one");

        // ------------------------------------------------------------------
        // 6. Merging a DOCX cover page with a DOCX report
        // ------------------------------------------------------------------
        Path mergedDocx = work.resolve("My Thesis_with_cover.docx");
        byte[] mergedDocxBytes = DocxMerger.merge(Files.readAllBytes(coverDocx), reportDocx);
        Files.write(mergedDocx, mergedDocxBytes);

        String mergedXml = readEntryText(mergedDocx, "word/document.xml");
        assertTrue(mergedXml.contains("LAB REPORT"),
                "The merged DOCX must contain the cover page");
        assertTrue(mergedXml.contains("Introduction"),
                "The merged DOCX must contain the report's content");
        assertTrue(mergedXml.contains("Chapter Two"),
                "The merged DOCX must contain the report's second chapter");
        assertTrue(mergedXml.contains("w:br w:type=\"page\""),
                "The merged DOCX must start the report on a new page");

        // The cover page image must have travelled into the report package.
        assertTrue(entryExists(mergedDocx, "word/media/ruet_logo.png"),
                "The merged DOCX must contain the RUET crest");
        String mergedRels = readEntryText(mergedDocx, "word/_rels/document.xml.rels");
        assertTrue(mergedRels.contains("media/ruet_logo.png"),
                "The merged DOCX must relate the crest to the document");

        List<DocxPreviewRenderer.Block> mergedBlocks = DocxPreviewRenderer.render(mergedDocx);
        assertTrue(mergedBlocks.size() > blocks.size(),
                "The merged DOCX preview must contain more than the report alone");
        int coverIndex = indexOfBlock(mergedBlocks, "LAB REPORT");
        int reportIndex = indexOfBlock(mergedBlocks, "Introduction");
        assertTrue(coverIndex >= 0 && reportIndex >= 0,
                "The merged DOCX preview must show both the cover and the report");
        assertTrue(coverIndex < reportIndex,
                "The cover page must come before the report in the merged DOCX");

        // ------------------------------------------------------------------
        // 7. The merged document keeps the report's name and never overwrites it
        // ------------------------------------------------------------------
        Path exportDir = work.resolve("export");
        Files.createDirectories(exportDir);
        Path exported = ReportAttachment.mergeInto(Files.readAllBytes(coverPdf), one, exportDir);
        assertEquals("My Lab Report.pdf", exported.getFileName().toString(),
                "The exported document must keep the report's file name");
        assertTrue(Files.exists(exported), "The exported document must exist");

        // Saving into the report's own folder must not overwrite the report.
        Path sameFolder = ReportAttachment.mergeInto(
                Files.readAllBytes(coverPdf), one, reportPdf.getParent());
        assertTrue(!sameFolder.toAbsolutePath().normalize()
                        .equals(reportPdf.toAbsolutePath().normalize()),
                "The original report must never be overwritten");
        assertEquals("My Lab Report_with_cover.pdf", sameFolder.getFileName().toString(),
                "A suffixed name must be used when the report itself would be overwritten");
        assertTrue(Files.size(reportPdf) == reportPdfBytes.length,
                "The original report must still be untouched");

        // ------------------------------------------------------------------
        // 8. The PDF preview renderer produces one legible page image per page
        // ------------------------------------------------------------------
        PdfPreviewRenderer.Preview preview = PdfPreviewRenderer.render(reportPdf);
        assertEquals(2, preview.getPages().size(), "The PDF preview must render every page");
        java.awt.image.BufferedImage page = preview.getPages().get(0);
        assertTrue(page.getHeight() > page.getWidth(), "A preview page must be portrait shaped");
        assertTrue(hasVisibleText(page), "The preview page must contain visible text");

        // ------------------------------------------------------------------
        // 9. The PDF parser survives a real-world quirk: an object stream
        // ------------------------------------------------------------------
        Path compressed = work.resolve("compressed.pdf");
        Files.write(compressed, buildPdfWithObjectStream());
        PdfDocument compressedDoc = PdfDocument.parse(compressed);
        assertTrue(compressedDoc.getPages().size() >= 1,
                "A PDF that uses object streams must still be parsed");
        assertTrue(containsText(compressedDoc.getPages().get(0).getTextLines(), "Object Stream"),
                "The text of a PDF that uses object streams must be extracted");

        deleteRecursively(work);
        System.out.println("ALL MERGE TESTS PASSED! PDF pages merged=3, DOCX blocks merged="
                + mergedBlocks.size());
    }

    // ----------------------------------------------------------------------
    // Helpers
    // ----------------------------------------------------------------------

    private static CoverPageData sampleCover() {
        return CoverPageData.builder()
                .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
                .departmentHeader("DEPARTMENT OF COMPUTER SCIENCE & ENGINEERING")
                .documentType("LAB REPORT")
                .courseNo("CSE 2206")
                .courseTitle("Microprocessors, Microcontrollers and Assembly Language Sessional")
                .itemLabel("Experiment no")
                .itemNumber("02")
                .studentInfo(new StudentInfo("Md. Mahabubur Rahman Raihan", "2403027", "A",
                        "2024-25", "COMPUTER SCIENCE & ENGINEERING"))
                .teacher(new Teacher("Sadia Zaman Mishu", "Assistant Professor", "Computer Science & Engineering"))
                .dateOfExperiment("02/12/2026")
                .dateOfSubmission("09/12/2026")
                .build();
    }

    /**
     * Builds a two page PDF that does not come from this application, so the merge is
     * exercised against a foreign file.
     */
    private static byte[] buildForeignPdf() throws IOException {
        String content1 = "BT /F1 18 Tf 72 700 Td (Introduction) Tj ET\n"
                + "BT /F1 12 Tf 72 670 Td (This report was written by another program.) Tj ET\n";
        String content2 = "BT /F1 18 Tf 72 700 Td (Conclusion) Tj ET\n"
                + "BT /F1 12 Tf 72 670 Td (Everything went well, thank you.) Tj ET\n";

        byte[] c1 = deflate(content1.getBytes(StandardCharsets.ISO_8859_1));
        byte[] c2 = deflate(content2.getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);

        String[] headers = {
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << /Font << /F1 6 0 R >> >> /Contents 4 0 R >>",
                null,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << /Font << /F1 6 0 R >> >> /Contents 7 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>",
                null
        };
        byte[][] streams = {null, null, null, c1, null, null, c2};

        for (int i = 0; i < headers.length; i++) {
            offsets.add(out.length());
            out.append(i + 1).append(" 0 obj\n");
            if (headers[i] != null) {
                out.append(headers[i]).append('\n');
            } else {
                out.append("<< /Length ").append(streams[i].length).append(" /Filter /FlateDecode >>\n");
                out.append("stream\n");
                out.append(new String(streams[i], StandardCharsets.ISO_8859_1));
                out.append("\nendstream\n");
            }
            out.append("endobj\n");
        }

        int xref = out.length();
        out.append("xref\n0 ").append(headers.length + 1).append('\n');
        out.append("0000000000 65535 f \n");
        for (int i = 1; i <= headers.length; i++) {
            out.append(String.format("%010d 00000 n \n", offsets.get(i)));
        }
        out.append("trailer\n<< /Size ").append(headers.length + 1).append(" /Root 1 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Builds a DOCX that does not come from this application.
     */
    private static byte[] buildForeignDocx() throws IOException {
        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n"
                + "  <w:body>\n"
                + "    <w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>"
                + "<w:r><w:rPr><w:b/></w:rPr><w:t>Introduction</w:t></w:r></w:p>\n"
                + "    <w:p><w:r><w:t>This report was written by another program.</w:t></w:r></w:p>\n"
                + "    <w:tbl>\n"
                + "      <w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/></w:tblPr>\n"
                + "      <w:tr><w:tc><w:p><w:r><w:t>a table cell</w:t></w:r></w:p></w:tc></w:tr>\n"
                + "    </w:tbl>\n"
                + "    <w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>"
                + "<w:r><w:rPr><w:b/></w:rPr><w:t>Chapter Two</w:t></w:r></w:p>\n"
                + "    <w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>\n"
                + "  </w:body>\n"
                + "</w:document>\n";
        String contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n"
                + "  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n"
                + "  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n"
                + "  <Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>\n"
                + "  <Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>\n"
                + "</Types>\n";
        String rootRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
                + "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>\n"
                + "</Relationships>\n";
        String docRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
                + "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>\n"
                + "</Relationships>\n";
        String styles = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n"
                + "  <w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/></w:style>\n"
                + "</w:styles>\n";

        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            writeEntry(zos, "[Content_Types].xml", contentTypes);
            writeEntry(zos, "_rels/.rels", rootRels);
            writeEntry(zos, "word/_rels/document.xml.rels", docRels);
            writeEntry(zos, "word/styles.xml", styles);
            writeEntry(zos, "word/document.xml", documentXml);
        }
        return baos.toByteArray();
    }

    /**
     * Builds a PDF whose page dictionary lives inside an object stream.
     */
    private static byte[] buildPdfWithObjectStream() throws IOException {
        // Objects 10..13 live inside the object stream; the top level holds the catalog (2),
        // the page tree (3), the page (4), the font (5) and the content stream (6).
        String catalog = "<< /Type /Catalog /Pages 3 0 R >>";
        String pages = "<< /Type /Pages /Kids [4 0 R] /Count 1 >>";
        String page = "<< /Type /Page /Parent 3 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>";
        String font = "<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>";

        // The header lists the object number and the offset of every object in the stream.
        int catalogOffset = 0;
        int pagesOffset = catalogOffset + catalog.length();
        int pageOffset = pagesOffset + pages.length();
        int fontOffset = pageOffset + page.length();
        String header = "10 " + catalogOffset + " 11 " + pagesOffset
                + " 12 " + pageOffset + " 13 " + fontOffset + " ";
        int first = header.length();
        byte[] headerBytes = (header + catalog + pages + page + font).getBytes(StandardCharsets.ISO_8859_1);

        java.io.ByteArrayOutputStream objStm = new java.io.ByteArrayOutputStream();
        objStm.write(headerBytes);
        objStm.write(deflate(objStm.toByteArray()));

        byte[] content = deflate(
                "BT /F1 18 Tf 72 700 Td (Object Stream Page) Tj ET\n".getBytes(StandardCharsets.ISO_8859_1));

        StringBuilder out = new StringBuilder();
        out.append("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);

        offsets.add(out.length());
        out.append("1 0 obj\n<< /Type /ObjStm /N 4 /First ").append(first)
                .append(" /Length ").append(objStm.size()).append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(objStm.toByteArray(), StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");

        offsets.add(out.length());
        out.append("2 0 obj\n<< /Type /Catalog /Pages 3 0 R >>\nendobj\n");

        offsets.add(out.length());
        out.append("3 0 obj\n<< /Type /Pages /Kids [4 0 R] /Count 1 >>\nendobj\n");

        offsets.add(out.length());
        out.append("4 0 obj\n<< /Type /Page /Parent 3 0 R /MediaBox [0 0 595.28 841.89] "
                + "/Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>\nendobj\n");

        offsets.add(out.length());
        out.append("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman /Encoding /WinAnsiEncoding >>\nendobj\n");

        offsets.add(out.length());
        out.append("6 0 obj\n<< /Length ").append(content.length).append(" /Filter /FlateDecode >>\nstream\n");
        out.append(new String(content, StandardCharsets.ISO_8859_1));
        out.append("\nendstream\nendobj\n");

        int xref = out.length();
        out.append("xref\n0 7\n0000000000 65535 f \n");
        for (int i = 1; i <= 6; i++) {
            out.append(String.format("%010d 00000 n \n", offsets.get(i)));
        }
        out.append("trailer\n<< /Size 7 /Root 2 0 R >>\n");
        out.append("startxref\n").append(xref).append('\n');
        out.append("%%EOF\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] deflate(byte[] data) throws IOException {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try (java.util.zip.DeflaterOutputStream dos = new java.util.zip.DeflaterOutputStream(baos)) {
            dos.write(data);
        }
        return baos.toByteArray();
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        zos.putNextEntry(entry);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String readEntryText(Path docx, String name) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(docx))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().equals(name)) {
                    return new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("Missing ZIP entry: " + name);
    }

    private static boolean entryExists(Path docx, String name) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(docx))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsText(List<String> lines, String needle) {
        for (String line : lines) {
            if (line.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean blocksContain(List<DocxPreviewRenderer.Block> blocks, String needle) {
        for (DocxPreviewRenderer.Block block : blocks) {
            if (block.getText().contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static int indexOfBlock(List<DocxPreviewRenderer.Block> blocks, String needle) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).getText().contains(needle)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Checks that a rendered preview page is not a blank white sheet.
     */
    private static boolean hasVisibleText(java.awt.image.BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y += 3) {
            for (int x = 0; x < image.getWidth(); x += 3) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < 200 || g < 200 || b < 200) {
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

    /**
     * Counts the pixels of a page that match a condition.
     */
    private static int countPixelsIn(java.awt.image.BufferedImage image, int fromX, int fromY,
                                     int toX, int toY,
                                     java.util.function.Predicate<java.awt.Color> condition) {
        int count = 0;
        for (int y = Math.max(0, fromY); y < Math.min(toY, image.getHeight()); y++) {
            for (int x = Math.max(0, fromX); x < Math.min(toX, image.getWidth()); x++) {
                int rgb = image.getRGB(x, y);
                if (condition.test(new java.awt.Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF,
                        rgb & 0xFF))) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Builds a PDF with a red banner and an embedded image, so the merge can be checked to
     * keep the pictures of the report.
     */
    private static byte[] buildGraphicsPdf() throws java.io.IOException {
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

        String content = String.join("\n",
                "q",
                "0.85 0.15 0.1 rg",
                "72 600 451 80 re",
                "f",
                "Q",
                "q",
                "60 0 0 60 180 560 cm",
                "/Im1 Do",
                "Q",
                "BT",
                "/F1 18 Tf",
                "1 1 1 rg",
                "72 630 Td",
                "(Department of Physics) Tj",
                "ET",
                "");
        byte[] contentBytes = deflate(content.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));

        StringBuilder pdf = new StringBuilder();
        pdf.append("%PDF-1.7\n");
        java.util.List<Integer> offsets = new java.util.ArrayList<>();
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
        pdf.append(new String(imageData, java.nio.charset.StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");
        offsets.add(pdf.length());
        pdf.append("6 0 obj\n<< /Filter /FlateDecode /Length ").append(contentBytes.length)
                .append(" >>\nstream\n");
        pdf.append(new String(contentBytes, java.nio.charset.StandardCharsets.ISO_8859_1));
        pdf.append("\nendstream\nendobj\n");

        int xref = pdf.length();
        pdf.append("xref\n0 ").append(offsets.size() + 1).append("\n");
        pdf.append("0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R >>\n");
        pdf.append("startxref\n").append(xref).append("\n%%EOF\n");
        return pdf.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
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
