package com.ruet.covergen.merge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Renders a faithful, readable preview of an existing Word (.docx) report.
 *
 * <p>The renderer walks the document body of the OOXML package and reproduces the text of
 * every paragraph together with the formatting that matters for a preview: bold, italic,
 * underline, headings, list paragraphs, and the content of tables. It is a faithful text
 * preview rather than a pixel-perfect renderer, but it shows the real structure of the
 * document.</p>
 */
public final class DocxPreviewRenderer {

    /** One rendered block of the report. */
    public static final class Block {
        private final String text;
        private final boolean bold;
        private final boolean italic;
        private final boolean underline;
        private final int indentLevel;
        private final boolean heading;
        private final boolean tableCell;

        Block(String text, boolean bold, boolean italic, boolean underline,
              int indentLevel, boolean heading, boolean tableCell) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
            this.indentLevel = indentLevel;
            this.heading = heading;
            this.tableCell = tableCell;
        }

        /** The visible text of the block. */
        public String getText() {
            return text;
        }

        /** Whether the block is bold. */
        public boolean isBold() {
            return bold;
        }

        /** Whether the block is italic. */
        public boolean isItalic() {
            return italic;
        }

        /** Whether the block is underlined. */
        public boolean isUnderline() {
            return underline;
        }

        /** The list indent level (0 when the block is not a list item). */
        public int getIndentLevel() {
            return indentLevel;
        }

        /** Whether the block is a heading. */
        public boolean isHeading() {
            return heading;
        }

        /** Whether the block comes from a table cell. */
        public boolean isTableCell() {
            return tableCell;
        }
    }

    private static final Pattern PARAGRAPH_PATTERN = Pattern.compile("<w:p[ >].*?</w:p>|<w:p/>", Pattern.DOTALL);
    private static final Pattern TABLE_PATTERN = Pattern.compile("<w:tbl>.*?</w:tbl>", Pattern.DOTALL);
    private static final Pattern TEXT_PATTERN = Pattern.compile("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", Pattern.DOTALL);
    private static final Pattern TAB_PATTERN = Pattern.compile("<w:tab\\s*/>");
    private static final Pattern BREAK_PATTERN = Pattern.compile("<w:br\\s*/>");

    private DocxPreviewRenderer() {
    }

    /**
     * Renders a preview of the DOCX report at the given path.
     *
     * @throws IOException when the file cannot be read or is not a valid .docx
     */
    public static List<Block> render(Path docxPath) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(docxPath.toFile())) {
            java.util.Enumeration<? extends ZipEntry> it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry entry = it.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    parts.put(entry.getName(), in.readAllBytes());
                }
            }
        }
        byte[] document = parts.get("word/document.xml");
        if (document == null) {
            throw new IOException("The selected file is not a Word document (.docx). "
                    + "The old .doc format is not supported.");
        }
        return render(new String(document, StandardCharsets.UTF_8));
    }

    /**
     * Renders a preview from the document body XML.
     *
     * <p>The body is walked in document order, so tables and paragraphs appear in the same
     * sequence as in the original file.</p>
     */
    public static List<Block> render(String documentXml) {
        List<Block> blocks = new ArrayList<>();
        String body = extractBody(documentXml);
        if (body.isEmpty()) {
            return blocks;
        }
        appendInOrder(blocks, body);
        return blocks;
    }

    /**
     * Walks a fragment and renders its tables and paragraphs in document order.
     */
    private static void appendInOrder(List<Block> blocks, String xml) {
        int cursor = 0;
        while (cursor < xml.length()) {
            int tableStart = xml.indexOf("<w:tbl>", cursor);
            int paragraphStart = xml.indexOf("<w:p", cursor);
            if (paragraphStart < 0 && tableStart < 0) {
                break;
            }

            if (tableStart >= 0 && (paragraphStart < 0 || tableStart < paragraphStart)) {
                int tableEnd = xml.indexOf("</w:tbl>", tableStart);
                if (tableEnd < 0) {
                    break;
                }
                tableEnd += "</w:tbl>".length();
                appendTableBlocks(blocks, xml.substring(tableStart, tableEnd));
                cursor = tableEnd;
                continue;
            }

            int paragraphEnd = xml.indexOf("</w:p>", paragraphStart);
            if (paragraphEnd < 0) {
                break;
            }
            paragraphEnd += "</w:p>".length();
            appendParagraphBlocks(blocks, xml.substring(paragraphStart, paragraphEnd));
            cursor = paragraphEnd;
        }
    }

    private static String extractBody(String documentXml) {
        int start = documentXml.indexOf("<w:body>");
        if (start < 0) {
            start = documentXml.indexOf("<w:body ");
        }
        if (start < 0) {
            return documentXml;
        }
        int bodyStart = documentXml.indexOf('>', start) + 1;
        int end = documentXml.lastIndexOf("</w:body>");
        if (end < 0 || end < bodyStart) {
            return "";
        }
        return documentXml.substring(bodyStart, end);
    }

    private static void appendTableBlocks(List<Block> blocks, String tableXml) {
        Matcher rowMatcher = Pattern.compile("<w:tr[ >].*?</w:tr>", Pattern.DOTALL).matcher(tableXml);
        while (rowMatcher.find()) {
            String row = rowMatcher.group();
            Matcher cellMatcher = Pattern.compile("<w:tc>.*?</w:tc>", Pattern.DOTALL).matcher(row);
            List<String> cells = new ArrayList<>();
            while (cellMatcher.find()) {
                cells.add(cellText(cellMatcher.group()));
            }
            String rowText = String.join("    |    ", cells);
            if (!rowText.trim().isEmpty()) {
                blocks.add(new Block(rowText, false, false, false, 0, false, true));
            }
        }
    }

    /**
     * Extracts the text of a table cell, keeping the paragraphs of the cell apart.
     */
    private static String cellText(String cellXml) {
        List<String> parts = new ArrayList<>();
        Matcher m = PARAGRAPH_PATTERN.matcher(cellXml);
        while (m.find()) {
            String text = plainText(m.group());
            if (!text.trim().isEmpty()) {
                parts.add(text.trim());
            }
        }
        if (parts.isEmpty()) {
            return plainText(cellXml);
        }
        return String.join(" / ", parts);
    }

    private static void appendParagraphBlocks(List<Block> blocks, String xml) {
        Matcher m = PARAGRAPH_PATTERN.matcher(xml);
        while (m.find()) {
            String paragraph = m.group();
            String text = plainText(paragraph);
            if (text.trim().isEmpty()) {
                continue;
            }
            boolean bold = paragraph.contains("<w:b/>") || paragraph.contains("<w:b ");
            boolean italic = paragraph.contains("<w:i/>") || paragraph.contains("<w:i ");
            boolean underline = paragraph.contains("<w:u ");
            boolean heading = paragraph.contains("w:pStyle w:val=\"Heading")
                    || paragraph.contains("w:pStyle w:val=\"Title")
                    || paragraph.contains("w:pStyle w:val=\"Subtitle");
            int indent = indentLevel(paragraph);
            blocks.add(new Block(text, bold, italic, underline, indent, heading, false));
        }
    }

    private static int indentLevel(String paragraph) {
        Matcher m = Pattern.compile("<w:numPr>.*?<w:ilvl w:val=\"(\\d+)\"", Pattern.DOTALL).matcher(paragraph);
        if (m.find()) {
            return Integer.parseInt(m.group(1)) + 1;
        }
        return 0;
    }

    /**
     * Extracts the visible text of a fragment, honouring tabs and line breaks.
     */
    static String plainText(String xml) {
        String cleaned = xml;
        cleaned = TAB_PATTERN.matcher(cleaned).replaceAll("\t");
        cleaned = BREAK_PATTERN.matcher(cleaned).replaceAll("\n");
        // Drop the run and paragraph properties so their text is not duplicated.
        cleaned = cleaned.replaceAll("<w:rPr>.*?</w:rPr>", "");
        cleaned = cleaned.replaceAll("<w:pPr>.*?</w:pPr>", "");
        cleaned = cleaned.replaceAll("<w:tcPr>.*?</w:tcPr>", "");
        cleaned = cleaned.replaceAll("<w:trPr>.*?</w:trPr>", "");
        cleaned = cleaned.replaceAll("<w:tblPr>.*?</w:tblPr>", "");

        StringBuilder out = new StringBuilder();
        Matcher m = TEXT_PATTERN.matcher(cleaned);
        while (m.find()) {
            out.append(unescape(m.group(1)));
        }
        if (out.length() == 0) {
            String stripped = cleaned.replaceAll("<[^>]+>", "");
            return collapse(unescape(stripped));
        }
        return collapse(out.toString());
    }

    private static String collapse(String text) {
        String[] lines = text.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.replaceAll("[ \\t]{2,}", " ").trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(trimmed);
        }
        return sb.toString();
    }

    private static String unescape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
    }
}
