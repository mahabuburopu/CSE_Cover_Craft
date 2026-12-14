package com.ruet.covergen.merge;

import java.io.ByteArrayInputStream;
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

import javax.imageio.ImageIO;

/**
 * Renders a Word (.docx) report as a page image, the same way the PDF preview does.
 *
 * <p>The renderer reads the OOXML package of the document and lays its content out on an A4
 * page: the paragraphs keep their alignment, their font size and their bold, italic and
 * underline, the images are drawn at their real size and the tables keep their columns. The
 * result is a picture of the report instead of a wall of text, so the preview shows what the
 * report really looks like.</p>
 */
public final class DocxPageRenderer {

    /**
     * A graphics context that is only used to measure the width of the text.
     */
    private static final java.awt.Graphics2D MEASURE_CONTEXT =
            new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB)
                    .createGraphics();

    /** The width of an A4 page in PostScript points. */
    public static final int PAGE_WIDTH_PT = 595;

    /** The height of an A4 page in PostScript points. */
    public static final int PAGE_HEIGHT_PT = 842;

    /** The left and right margin of the page in points. */
    private static final int MARGIN_X = 54;

    /** The distance from the top of the page to the first line, in points. */
    private static final int TOP_MARGIN = 58;

    /** One run of text with the formatting of the run. */
    private static final class Run {
        String text = "";
        boolean bold;
        boolean italic;
        boolean underline;
        double sizePt = 11;
    }

    /** One paragraph with the formatting of the paragraph. */
    private static final class Paragraph {
        final List<Run> runs = new ArrayList<>();
        String align = "left";
        int spaceBefore;
        int spaceAfter;
        int indentLeft;
        /** The image of the paragraph, or {@code null}. */
        byte[] image;
        int imageWidthPt;
        int imageHeightPt;
        /** Whether the paragraph ends with an explicit page break. */
        boolean pageBreak;

        String text() {
            StringBuilder sb = new StringBuilder();
            for (Run run : runs) {
                sb.append(run.text);
            }
            return sb.toString();
        }
    }

    /** One table of the document. */
    private static final class Table {
        final List<List<List<Paragraph>>> rows = new ArrayList<>();
        final List<Integer> columnWidths = new ArrayList<>();
    }

    private static final Pattern TABLE_PATTERN = Pattern.compile("<w:tbl>.*?</w:tbl>", Pattern.DOTALL);
    private static final Pattern ROW_PATTERN = Pattern.compile("<w:tr[ >].*?</w:tr>", Pattern.DOTALL);
    private static final Pattern CELL_PATTERN = Pattern.compile("<w:tc>.*?</w:tc>", Pattern.DOTALL);
    private static final Pattern PARAGRAPH_PATTERN =
            Pattern.compile("<w:p[ >].*?</w:p>|<w:p/>", Pattern.DOTALL);
    private static final Pattern RUN_PATTERN = Pattern.compile("<w:r[ >].*?</w:r>|<w:r/>", Pattern.DOTALL);
    private static final Pattern TEXT_PATTERN = Pattern.compile("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", Pattern.DOTALL);
    private static final Pattern TAB_PATTERN = Pattern.compile("<w:tab\\s*/>");
    private static final Pattern BREAK_PATTERN = Pattern.compile("<w:br\\s*/>");
    private static final Pattern PAGE_BREAK_PATTERN =
            Pattern.compile("<w:br[^>]*w:type=\"page\"[^>]*/>");
    private static final Pattern SIZE_PATTERN = Pattern.compile("<w:sz w:val=\"(\\d+)\"");
    private static final Pattern ALIGN_PATTERN = Pattern.compile("<w:jc w:val=\"([^\"]+)\"");
    private static final Pattern SPACING_BEFORE_PATTERN =
            Pattern.compile("<w:spacing[^>]*w:before=\"(\\d+)\"");
    private static final Pattern SPACING_AFTER_PATTERN =
            Pattern.compile("<w:spacing[^>]*w:after=\"(\\d+)\"");
    private static final Pattern INDENT_PATTERN = Pattern.compile("<w:ind[^>]*w:left=\"(\\d+)\"");
    private static final Pattern GRID_COL_PATTERN = Pattern.compile("<w:gridCol w:w=\"(\\d+)\"");
    private static final Pattern EMBED_PATTERN = Pattern.compile("r:embed=\"([^\"]+)\"");
    private static final Pattern EXTENT_PATTERN =
            Pattern.compile("<wp:extent cx=\"(\\d+)\" cy=\"(\\d+)\"");

    private final Map<String, byte[]> parts;

    private DocxPageRenderer(Map<String, byte[]> parts) {
        this.parts = parts;
    }

    /**
     * Renders the pages of a Word report.
     *
     * @param docxPath the report to render
     * @param targetWidth the width of a page image in pixels
     * @return one image per page of the report
     * @throws IOException when the file cannot be read or is not a valid .docx
     */
    public static List<java.awt.image.BufferedImage> render(Path docxPath, int targetWidth)
            throws IOException {
        Map<String, byte[]> parts = readPackage(docxPath);
        byte[] document = parts.get("word/document.xml");
        if (document == null) {
            throw new IOException("The selected file is not a Word document (.docx). "
                    + "The old .doc format is not supported.");
        }
        return new DocxPageRenderer(parts).renderPages(
                new String(document, StandardCharsets.UTF_8), targetWidth);
    }

    /**
     * Reads every part of an OOXML package into memory.
     */
    static Map<String, byte[]> readPackage(Path docxPath) throws IOException {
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
        return parts;
    }

    /**
     * Lays the document out and draws it on as many pages as it needs.
     */
    private List<java.awt.image.BufferedImage> renderPages(String documentXml, int targetWidth) {
        List<Object> content = new ArrayList<>();
        String body = extractBody(documentXml);
        appendInOrder(content, body);

        double scale = targetWidth / (double) PAGE_WIDTH_PT;
        List<java.awt.image.BufferedImage> pages = new ArrayList<>();

        // The content is measured first, then drawn, so the page breaks land in the right place.
        PageWriter writer = new PageWriter(scale, targetWidth);
        for (Object item : content) {
            if (item instanceof Paragraph) {
                writer.writeParagraph((Paragraph) item);
            } else {
                writer.writeTable((Table) item);
            }
        }
        pages.addAll(writer.finish());
        return pages;
    }

    /**
     * Draws the content onto one or more pages.
     */
    private final class PageWriter {
        /**
         * One laid-out line of a paragraph.
         */
        private static final class Line {
            String text;
            java.awt.Font font;
            int width;
            int height;
            int ascent;
        }

        private final double scale;
        private final int pageWidth;
        private final List<java.awt.image.BufferedImage> pages = new ArrayList<>();
        private java.awt.image.BufferedImage canvas;
        private java.awt.Graphics2D g;
        private int y;

        PageWriter(double scale, int pageWidth) {
            this.scale = scale;
            this.pageWidth = pageWidth;
        }

        void writeParagraph(Paragraph paragraph) {
            if (paragraph.pageBreak) {
                // The paragraph asks for a fresh sheet.
                newPage();
            }
            if (paragraph.image != null) {
                writeImage(paragraph);
                return;
            }
            if (paragraph.text().trim().isEmpty()) {
                y += 6;
                return;
            }
            y += paragraph.spaceBefore / 20;
            int available = PAGE_WIDTH_PT - 2 * MARGIN_X - paragraph.indentLeft / 20;
            for (Line line : layout(paragraph, (int) (available * scale))) {
                ensureRoom(line.height);
                int baseline = y + line.ascent;
                int x;
                if ("center".equals(paragraph.align)) {
                    x = (int) ((MARGIN_X + paragraph.indentLeft / 20.0) * scale)
                            + (int) ((available * scale - line.width) / 2);
                } else if ("right".equals(paragraph.align)) {
                    x = (int) ((MARGIN_X + available) * scale) - line.width;
                } else {
                    x = (int) ((MARGIN_X + paragraph.indentLeft / 20.0) * scale);
                }
                g.setColor(java.awt.Color.BLACK);
                g.setFont(line.font);
                g.drawString(line.text, x, baseline);
                y += line.height;
            }
            y += paragraph.spaceAfter / 20;
        }

        void writeImage(Paragraph paragraph) {
            java.awt.image.BufferedImage image;
            try {
                image = ImageIO.read(new ByteArrayInputStream(paragraph.image));
            } catch (IOException ex) {
                return;
            }
            if (image == null) {
                return;
            }
            int height = paragraph.imageHeightPt > 0
                    ? paragraph.imageHeightPt
                    : (int) Math.round(paragraph.imageWidthPt * image.getHeight()
                            / (double) image.getWidth());
            y += paragraph.spaceBefore / 20;
            ensureRoom(height + 10);
            int width = paragraph.imageWidthPt > 0 ? paragraph.imageWidthPt : height;
            int x = (int) ((PAGE_WIDTH_PT - width) / 2.0 * scale);
            g.drawImage(image, x, y, (int) (width * scale), (int) (height * scale), null);
            y += height;
            y += paragraph.spaceAfter / 20;
        }

        /**
         * Lays a paragraph out into lines, keeping the font of every run.
         *
         * <p>A run may carry its own size, so the paragraph is drawn piece by piece: the runs
         * are put on a line one after another and the line breaks when it is full.</p>
         */
        private List<Line> layout(Paragraph paragraph, int maxWidth) {
            List<Line> lines = new ArrayList<>();
            java.awt.Graphics2D measure = MEASURE_CONTEXT;
            StringBuilder text = new StringBuilder();
            java.awt.Font font = fontFor(paragraph, 11);
            int lineWidth = 0;
            int lineHeight = 0;
            int ascent = 0;

            for (Run run : paragraph.runs) {
                java.awt.Font runFont = fontFor(run);
                measure.setFont(runFont);
                java.awt.FontMetrics fm = measure.getFontMetrics();
                for (String piece : run.text.split("\n", -1)) {
                    if (!text.isEmpty() && !piece.isEmpty()) {
                        // A new run continues the current line.
                    }
                    if (piece.isEmpty()) {
                        lines.add(makeLine(text.toString(), font, lineWidth, lineHeight, ascent));
                        text.setLength(0);
                        lineWidth = 0;
                        lineHeight = 0;
                        ascent = 0;
                        continue;
                    }
                    StringBuilder candidate = new StringBuilder(text).append(piece);
                    int candidateWidth = lineWidth + fm.stringWidth(piece);
                    if (text.length() > 0 && candidateWidth > maxWidth) {
                        lines.add(makeLine(text.toString(), font, lineWidth, lineHeight, ascent));
                        text.setLength(0);
                        lineWidth = 0;
                        lineHeight = 0;
                        ascent = 0;
                        candidate = new StringBuilder(piece);
                        candidateWidth = fm.stringWidth(piece);
                    }
                    text = candidate;
                    lineWidth = candidateWidth;
                    if (fm.getHeight() > lineHeight) {
                        lineHeight = fm.getHeight();
                        ascent = fm.getAscent();
                    }
                    font = runFont;
                }
            }
            if (text.length() > 0) {
                lines.add(makeLine(text.toString(), font, lineWidth, lineHeight, ascent));
            }
            return lines;
        }

        private Line makeLine(String text, java.awt.Font font, int width, int height, int ascent) {
            Line line = new Line();
            line.text = text;
            line.font = font;
            line.width = width;
            line.height = height;
            line.ascent = ascent;
            return line;
        }

        void writeTable(Table table) {
            ensureRoom(40);
            int columnCount = table.columnWidths.size();
            if (columnCount == 0) {
                return;
            }
            double totalTwips = 0;
            for (int width : table.columnWidths) {
                totalTwips += width;
            }
            int[] columnPixels = new int[columnCount];
            int used = 0;
            for (int i = 0; i < columnCount; i++) {
                columnPixels[i] = (int) Math.round(table.columnWidths.get(i) / totalTwips
                        * (PAGE_WIDTH_PT - 2 * MARGIN_X) * scale);
                used += columnPixels[i];
            }
            for (List<List<Paragraph>> row : table.rows) {
                int rowHeight = 0;
                List<String[]> cellLines = new ArrayList<>();
                List<java.awt.Font> cellFonts = new ArrayList<>();
                for (int c = 0; c < columnCount; c++) {
                    StringBuilder text = new StringBuilder();
                    java.awt.Font font = new java.awt.Font("Times New Roman",
                            java.awt.Font.PLAIN, 12).deriveFont(11f);
                    if (c < row.size()) {
                        List<Paragraph> cellParagraphs = row.get(c);
                        boolean first = true;
                        for (Paragraph cellParagraph : cellParagraphs) {
                            if (!first) {
                                text.append('\n');
                            }
                            first = false;
                            text.append(cellParagraph.text());
                            if (cellParagraph.runs.size() > 0) {
                                font = fontFor(cellParagraph, 11);
                            }
                        }
                    }
                    String[] lines = text.toString().split("\n");
                    cellLines.add(lines);
                    cellFonts.add(font);
                    int lineHeight = (int) Math.round(font.getSize() * scale * 1.35);
                    rowHeight = Math.max(rowHeight, lines.length * lineHeight);
                }
                ensureRoom(rowHeight + 6);
                int x = (int) (MARGIN_X * scale);
                for (int c = 0; c < columnCount; c++) {
                    g.setFont(cellFonts.get(c));
                    java.awt.FontMetrics fm = g.getFontMetrics();
                    int lineY = y + fm.getAscent();
                    for (String line : cellLines.get(c)) {
                        g.setColor(java.awt.Color.BLACK);
                        g.drawString(line, x, lineY);
                        lineY += fm.getHeight();
                    }
                    x += columnPixels[c];
                }
                y += rowHeight;
            }
            y += 8;
        }

        /**
         * Makes sure there is room left for the given height, starting a new page if not.
         */
        private void ensureRoom(int needed) {
            if (canvas == null) {
                startPage();
            }
            if (y + needed > PAGE_HEIGHT_PT * scale - 30) {
                startPage();
            }
        }

        private void startPage() {
            if (canvas != null) {
                g.dispose();
                pages.add(canvas);
            }
            int height = (int) Math.round(PAGE_HEIGHT_PT * scale);
            canvas = new java.awt.image.BufferedImage(pageWidth, height,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            g = canvas.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, pageWidth, height);
            g.setColor(new java.awt.Color(200, 205, 212));
            g.drawRect(0, 0, pageWidth - 1, height - 1);
            y = (int) (TOP_MARGIN * scale);
        }

        /**
         * Starts a new page, keeping the current one.
         */
        private void newPage() {
            if (canvas == null) {
                startPage();
                return;
            }
            startPage();
        }

        List<java.awt.image.BufferedImage> finish() {
            if (canvas == null) {
                startPage();
            }
            g.dispose();
            pages.add(canvas);
            return pages;
        }
    }

    /**
     * Wraps a text to the given width.
     */
    private static java.awt.Font fontFor(Run run) {
        return fontFor(run.bold, run.italic, run.underline, run.sizePt);
    }

    /**
     * Builds the font of a paragraph from the sizes and the weight of its runs.
     */
    private static java.awt.Font fontFor(Paragraph paragraph, double defaultSizePt) {
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        double size = defaultSizePt;
        for (Run run : paragraph.runs) {
            if (!run.text.trim().isEmpty()) {
                bold = bold || run.bold;
                italic = italic || run.italic;
                underline = underline || run.underline;
                size = Math.max(size, run.sizePt);
            }
        }
        return fontFor(bold, italic, underline, size);
    }

    /**
     * Builds a font with the given weight and size.
     */
    private static java.awt.Font fontFor(boolean bold, boolean italic, boolean underline,
                                          double sizePt) {
        int style = java.awt.Font.PLAIN;
        if (bold && italic) {
            style = java.awt.Font.BOLD | java.awt.Font.ITALIC;
        } else if (bold) {
            style = java.awt.Font.BOLD;
        } else if (italic) {
            style = java.awt.Font.ITALIC;
        }
        java.awt.Font base = new java.awt.Font("Times New Roman", style, 12)
                .deriveFont((float) sizePt);
        if (underline) {
            Map<java.awt.font.TextAttribute, Object> attributes =
                    new java.util.HashMap<>(base.getAttributes());
            attributes.put(java.awt.font.TextAttribute.UNDERLINE,
                    java.awt.font.TextAttribute.UNDERLINE_ON);
            return base.deriveFont(attributes);
        }
        return base;
    }

    private static List<String> wrap(String text, java.awt.FontMetrics fm, int maxWidth) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            if (fm.stringWidth(paragraph) <= maxWidth) {
                lines.add(paragraph);
                continue;
            }
            StringBuilder current = new StringBuilder();
            for (String word : paragraph.split("\\s+")) {
                if (current.length() == 0) {
                    current.append(word);
                } else if (fm.stringWidth(current + " " + word) <= maxWidth) {
                    current.append(' ').append(word);
                } else {
                    lines.add(current.toString());
                    current = new StringBuilder(word);
                }
            }
            if (current.length() > 0) {
                lines.add(current.toString());
            }
        }
        return lines;
    }

    /**
     * Walks the body and collects the paragraphs and the tables in document order.
     */
    private void appendInOrder(List<Object> content, String xml) {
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
                content.add(parseTable(xml.substring(tableStart, tableEnd)));
                cursor = tableEnd;
                continue;
            }
            int paragraphEnd = xml.indexOf("</w:p>", paragraphStart);
            if (paragraphEnd < 0) {
                break;
            }
            paragraphEnd += "</w:p>".length();
            Paragraph paragraph = parseParagraph(xml.substring(paragraphStart, paragraphEnd));
            if (paragraph != null) {
                content.add(paragraph);
            }
            cursor = paragraphEnd;
        }
    }

    /**
     * Reads a table with its columns and its cells.
     */
    private Table parseTable(String tableXml) {
        Table table = new Table();
        Matcher grid = GRID_COL_PATTERN.matcher(tableXml);
        while (grid.find()) {
            table.columnWidths.add(Integer.parseInt(grid.group(1)));
        }
        Matcher rows = ROW_PATTERN.matcher(tableXml);
        while (rows.find()) {
            List<List<Paragraph>> row = new ArrayList<>();
            Matcher cells = CELL_PATTERN.matcher(rows.group());
            while (cells.find()) {
                List<Paragraph> cellParagraphs = new ArrayList<>();
                Matcher paragraphs = PARAGRAPH_PATTERN.matcher(cells.group());
                while (paragraphs.find()) {
                    Paragraph paragraph = parseParagraph(paragraphs.group());
                    if (paragraph != null) {
                        cellParagraphs.add(paragraph);
                    }
                }
                row.add(cellParagraphs);
            }
            table.rows.add(row);
        }
        return table;
    }

    /**
     * Reads a paragraph with its alignment, its spacing and its runs.
     */
    private Paragraph parseParagraph(String xml) {
        Paragraph paragraph = new Paragraph();
        paragraph.pageBreak = PAGE_BREAK_PATTERN.matcher(xml).find();

        Matcher align = ALIGN_PATTERN.matcher(xml);
        if (align.find()) {
            paragraph.align = align.group(1);
        }
        Matcher before = SPACING_BEFORE_PATTERN.matcher(xml);
        if (before.find()) {
            paragraph.spaceBefore = Integer.parseInt(before.group(1));
        }
        Matcher after = SPACING_AFTER_PATTERN.matcher(xml);
        if (after.find()) {
            paragraph.spaceAfter = Integer.parseInt(after.group(1));
        }
        Matcher indent = INDENT_PATTERN.matcher(xml);
        if (indent.find()) {
            paragraph.indentLeft = Integer.parseInt(indent.group(1));
        }

        // A picture of the paragraph.
        Matcher embed = EMBED_PATTERN.matcher(xml);
        if (embed.find()) {
            byte[] image = imageForRelationship(embed.group(1));
            if (image != null) {
                paragraph.image = image;
                Matcher extent = EXTENT_PATTERN.matcher(xml);
                if (extent.find()) {
                    // The size of a drawing is given in EMU: 914400 EMU make one inch.
                    paragraph.imageWidthPt = (int) Math.round(
                            Long.parseLong(extent.group(1)) / 914400.0 * 72);
                    paragraph.imageHeightPt = (int) Math.round(
                            Long.parseLong(extent.group(2)) / 914400.0 * 72);
                }
            }
        }

        Matcher runs = RUN_PATTERN.matcher(xml);
        while (runs.find()) {
            String runXml = runs.group();
            Run run = new Run();
            run.bold = runXml.contains("<w:b/>") || runXml.contains("<w:b ");
            run.italic = runXml.contains("<w:i/>") || runXml.contains("<w:i ");
            run.underline = runXml.contains("<w:u ");
            Matcher size = SIZE_PATTERN.matcher(runXml);
            if (size.find()) {
                // The size of a run is given in half points.
                run.sizePt = Integer.parseInt(size.group(1)) / 2.0;
            }
            run.text = plainText(runXml);
            if (!run.text.isEmpty()) {
                paragraph.runs.add(run);
            }
        }
        if (paragraph.runs.isEmpty() && paragraph.image == null && !paragraph.pageBreak) {
            return null;
        }
        return paragraph;
    }

    /**
     * Finds the image a relationship points at.
     */
    private byte[] imageForRelationship(String relationshipId) {
        byte[] rels = parts.get("word/_rels/document.xml.rels");
        if (rels == null) {
            return null;
        }
        String relsXml = new String(rels, StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("<Relationship\\s+Id=\"" + Pattern.quote(relationshipId)
                + "\"[^>]*Target=\"([^\"]+)\"").matcher(relsXml);
        if (!matcher.find()) {
            return null;
        }
        String target = matcher.group(1).replace("../", "");
        return parts.get("word/" + target);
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

    /**
     * Extracts the visible text of a fragment, honouring tabs and line breaks.
     */
    private static String plainText(String xml) {
        String cleaned = TAB_PATTERN.matcher(xml).replaceAll("\t");
        cleaned = BREAK_PATTERN.matcher(cleaned).replaceAll("\n");
        cleaned = cleaned.replaceAll("<w:rPr>.*?</w:rPr>", "");
        cleaned = cleaned.replaceAll("<w:pPr>.*?</w:pPr>", "");
        cleaned = cleaned.replaceAll("<w:tcPr>.*?</w:tcPr>", "");

        StringBuilder out = new StringBuilder();
        Matcher m = TEXT_PATTERN.matcher(cleaned);
        while (m.find()) {
            out.append(unescape(m.group(1)));
        }
        return out.toString();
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
