package com.ruet.covergen.merge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Counts the pages of a Word document without drawing it.
 *
 * <p>The page count comes from the explicit page breaks of the document plus one page for the
 * text that follows the last break. Word also breaks pages on its own when the text overflows,
 * so this is a lower bound, but it is enough to tell the user what they attached.</p>
 */
final class DocxPageCounter {

    /** An explicit page break inside the document text. */
    private static final Pattern PAGE_BREAK_PATTERN =
            Pattern.compile("<w:br[^>]*w:type=\"page\"[^>]*/>");

    /** A paragraph that starts a new section on a new page. */
    private static final Pattern SECTION_PATTERN =
            Pattern.compile("<w:sectPr[ >]");

    private DocxPageCounter() {
    }

    /**
     * Counts the pages of a Word document.
     *
     * @throws IOException when the document cannot be read
     */
    static int count(Path docx) throws IOException {
        String xml = readDocumentXml(docx);
        if (xml == null || xml.isEmpty()) {
            return 0;
        }
        int breaks = countMatches(PAGE_BREAK_PATTERN, xml);
        int sections = countMatches(SECTION_PATTERN, xml);
        // Each explicit break starts a new page, and each section ends with its own page.
        int pages = 1 + breaks + Math.max(0, sections - 1);
        return Math.max(1, pages);
    }

    private static int countMatches(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static String readDocumentXml(Path docx) throws IOException {
        try (ZipFile zip = new ZipFile(docx.toFile())) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null) {
                return "";
            }
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }
}
