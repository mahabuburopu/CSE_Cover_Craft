package com.ruet.covergen.merge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Merges a generated cover page DOCX in front of an existing report DOCX.
 *
 * <p>The merger works directly on the OOXML package. It copies the report package, imports the
 * cover page body into it, rewrites the relationship ids of the cover page so they cannot
 * collide with the report's own relationships, and copies over every part the cover page
 * needs (styles, images, numbering).</p>
 */
public final class DocxMerger {

    private static final Pattern RELATIONSHIP_PATTERN = Pattern.compile(
            "<Relationship\\s+Id=\"([^\"]+)\"[^>]*Target=\"([^\"]*)\"[^>]*/>");

    private DocxMerger() {
    }

    /**
     * Merges a cover page DOCX and a report DOCX into a single document.
     *
     * @param coverBytes the generated cover page DOCX
     * @param reportPath the existing report DOCX
     * @return the merged document
     * @throws IOException when one of the documents cannot be read or merged
     */
    public static byte[] merge(byte[] coverBytes, Path reportPath) throws IOException {
        return merge(coverBytes, readPackage(reportPath));
    }

    /**
     * Merges a cover page DOCX and a report DOCX into a single document.
     *
     * <p>This overload takes the report from memory, so the result of an earlier merge can be
     * merged with the next report when more than one file is attached.</p>
     *
     * @param coverBytes the generated cover page DOCX
     * @param reportBytes the existing report DOCX
     * @return the merged document
     * @throws IOException when one of the documents cannot be read or merged
     */
    public static byte[] merge(byte[] coverBytes, byte[] reportBytes) throws IOException {
        return merge(coverBytes, readPackage(reportBytes));
    }

    private static byte[] merge(byte[] coverBytes, Map<String, byte[]> report) throws IOException {
        Map<String, byte[]> cover = readPackage(coverBytes);

        String coverDocument = text(cover.get("word/document.xml"));
        if (coverDocument == null) {
            throw new IOException("The generated cover page has no document.xml.");
        }

        String reportDocument = text(report.get("word/document.xml"));
        if (reportDocument == null) {
            throw new IOException("The selected Word file has no document.xml. "
                    + "Only .docx files (not the old .doc format) can be merged.");
        }

        // 1. Import the cover page relationships and copy the parts they point at.
        Map<String, byte[]> newParts = new LinkedHashMap<>();
        Map<String, String> coverRels = parseRelationships(text(cover.get("word/_rels/document.xml.rels")));
        Map<String, String> reportRels = parseRelationships(text(report.get("word/_rels/document.xml.rels")));

        Map<String, String> relIdMap = new LinkedHashMap<>();
        // The target of every imported relationship, which changes when a part had to be
        // renamed because the report already has a part of that name.
        Map<String, String> relTargetMap = new LinkedHashMap<>();
        int nextRelId = nextFreeRelationshipId(reportRels);
        for (Map.Entry<String, String> entry : coverRels.entrySet()) {
            String target = entry.getValue();
            if ("styles.xml".equals(target) || "numbering.xml".equals(target)
                    || "settings.xml".equals(target) || "fontTable.xml".equals(target)
                    || "webSettings.xml".equals(target) || "theme/theme1.xml".equals(target)) {
                // A part the report already has is not imported; the report's own copy wins.
                continue;
            }
            String newId = "rId" + (nextRelId++);
            relIdMap.put(entry.getKey(), newId);

            String partName = "word/" + target.replace("../", "");
            byte[] part = cover.get(partName);
            if (part == null && target.startsWith("media/")) {
                part = cover.get("word/" + target);
            }
            if (part == null) {
                continue;
            }
            String newPartName = partName;
            if (report.containsKey(newPartName)) {
                newPartName = uniqueName(report, newPartName);
            }
            newParts.put(newPartName, part);
            relTargetMap.put(entry.getKey(), targetOf(newPartName, target));
        }

        // 2. Rewrite the relationship ids inside the cover page body.
        String coverBody = rewriteRelationshipIds(coverDocument, relIdMap);

        // 3. Splice the cover page body in front of the report body.
        String mergedBody = spliceBodies(coverBody, reportDocument);

        // 4. Merge the relationship parts.
        String mergedRels = mergeRelationships(text(report.get("word/_rels/document.xml.rels")),
                coverRels, relIdMap, relTargetMap);

        // 5. Merge the content types so the imported parts are declared.
        String mergedContentTypes = mergeContentTypes(
                text(report.get("[Content_Types].xml")),
                text(cover.get("[Content_Types].xml")),
                newParts.keySet());

        Map<String, byte[]> output = new LinkedHashMap<>(report);
        output.putAll(newParts);
        output.put("word/document.xml", mergedBody.getBytes(StandardCharsets.UTF_8));
        output.put("word/_rels/document.xml.rels", mergedRels.getBytes(StandardCharsets.UTF_8));
        output.put("[Content_Types].xml", mergedContentTypes.getBytes(StandardCharsets.UTF_8));

        // The cover page carries its own styles; merge them into the report's styles part.
        byte[] coverStyles = cover.get("word/styles.xml");
        byte[] reportStyles = report.get("word/styles.xml");
        if (coverStyles != null) {
            output.put("word/styles.xml", mergeStyles(reportStyles, coverStyles));
        }

        return writePackage(output);
    }

    // ------------------------------------------------------------------
    // Package helpers
    // ------------------------------------------------------------------

    private static Map<String, byte[]> readPackage(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new IOException("The selected file does not exist: " + path);
        }
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            java.util.Enumeration<? extends ZipEntry> it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry entry = it.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    entries.put(entry.getName(), in.readAllBytes());
                }
            }
            return entries;
        }
    }

    private static Map<String, byte[]> readPackage(byte[] bytes) throws IOException {
        try (java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(bytes);
             ZipInputStream zis = new ZipInputStream(in)) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                entries.put(entry.getName(), zis.readAllBytes());
            }
            if (entries.isEmpty()) {
                throw new IOException("The cover page could not be read as a Word document. "
                        + "A Word cover page can only be merged into a .docx report.");
            }
            return entries;
        }
    }

    private static byte[] writePackage(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, byte[]> entry : parts.entrySet()) {
                ZipEntry zipEntry = new ZipEntry(entry.getKey());
                zos.putNextEntry(zipEntry);
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // Relationships
    // ------------------------------------------------------------------

    private static Map<String, String> parseRelationships(String relsXml) {
        Map<String, String> result = new LinkedHashMap<>();
        if (relsXml == null) {
            return result;
        }
        Matcher m = RELATIONSHIP_PATTERN.matcher(relsXml);
        while (m.find()) {
            result.put(m.group(1), m.group(2));
        }
        return result;
    }

    private static int nextFreeRelationshipId(Map<String, String> existing) {
        int max = 0;
        for (String id : existing.keySet()) {
            if (id.startsWith("rId")) {
                try {
                    max = Math.max(max, Integer.parseInt(id.substring(3)));
                } catch (NumberFormatException ignored) {
                    // Not a numeric id.
                }
            }
        }
        return max + 1;
    }

    private static String rewriteRelationshipIds(String documentXml, Map<String, String> relIdMap) {
        if (relIdMap.isEmpty()) {
            return documentXml;
        }
        String result = documentXml;
        for (Map.Entry<String, String> entry : relIdMap.entrySet()) {
            // The attribute name is captured so only the value of the attribute is replaced.
            // The id is quoted, so a value with a dollar sign cannot break the replacement.
            result = result.replaceAll("(r:(?:embed|link|id)=\")" + Pattern.quote(entry.getKey()) + "\"",
                    "$1" + Matcher.quoteReplacement(entry.getValue()) + "\"");
        }
        return result;
    }

    private static String mergeRelationships(String reportRelsXml, Map<String, String> coverRels,
                                             Map<String, String> relIdMap,
                                             Map<String, String> relTargetMap) {
        StringBuilder added = new StringBuilder();
        for (Map.Entry<String, String> entry : coverRels.entrySet()) {
            String newId = relIdMap.get(entry.getKey());
            if (newId == null) {
                continue;
            }
            // The target changes when the part had to be renamed.
            String target = relTargetMap.getOrDefault(entry.getKey(), entry.getValue());
            added.append("  <Relationship Id=\"").append(newId)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/")
                    .append(relationshipTypeOf(target))
                    .append("\" Target=\"").append(target).append("\"/>\n");
        }
        if (reportRelsXml == null) {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
                    + added
                    + "</Relationships>\n";
        }
        int close = reportRelsXml.lastIndexOf("</Relationships>");
        if (close < 0) {
            return reportRelsXml;
        }
        return reportRelsXml.substring(0, close) + added + reportRelsXml.substring(close);
    }

    private static String relationshipTypeOf(String target) {
        String lower = target.toLowerCase();
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".bmp")) {
            return "image";
        }
        if (lower.endsWith(".xml")) {
            return "officeDocument";
        }
        return "image";
    }

    // ------------------------------------------------------------------
    // Content types
    // ------------------------------------------------------------------

    private static String mergeContentTypes(String reportTypes, String coverTypes,
                                            Iterable<String> importedParts) {
        StringBuilder result = new StringBuilder();
        result.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
                .append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n");

        // Defaults from both parts.
        result.append("  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n")
                .append("  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n")
                .append("  <Default Extension=\"png\" ContentType=\"image/png\"/>\n")
                .append("  <Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>\n")
                .append("  <Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>\n");

        // Overrides from the report.
        if (reportTypes != null) {
            Matcher m = Pattern.compile("<Override\\s+PartName=\"([^\"]+)\"[^>]*/>").matcher(reportTypes);
            while (m.find()) {
                String part = m.group(1);
                if (part.startsWith("/word/document.xml") || part.startsWith("/word/styles.xml")
                        || part.startsWith("/word/numbering.xml") || part.startsWith("/word/settings.xml")
                        || part.startsWith("/word/fontTable.xml") || part.startsWith("/word/webSettings.xml")
                        || part.startsWith("/word/theme/")) {
                    result.append("  <Override PartName=\"").append(part).append("\"")
                            .append(" ContentType=\"").append(contentTypeOf(reportTypes, part)).append("\"/>\n");
                }
            }
        }

        // Content types of the imported parts.
        for (String part : importedParts) {
            String partName = "/" + part;
            String type = contentTypeOf(coverTypes, partName);
            if (type == null) {
                type = contentTypeForExtension(part);
            }
            if (type != null) {
                result.append("  <Override PartName=\"").append(partName).append("\"")
                        .append(" ContentType=\"").append(type).append("\"/>\n");
            }
        }
        result.append("</Types>\n");
        return result.toString();
    }

    private static String contentTypeOf(String contentTypes, String partName) {
        if (contentTypes == null) {
            return null;
        }
        Pattern p = Pattern.compile("<Override\\s+PartName=\"" + Pattern.quote(partName)
                + "\"\\s+ContentType=\"([^\"]+)\"");
        Matcher m = p.matcher(contentTypes);
        return m.find() ? m.group(1) : null;
    }

    private static String contentTypeForExtension(String partName) {
        String lower = partName.toLowerCase();
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        if (lower.endsWith(".bmp")) {
            return "image/bmp";
        }
        if (lower.endsWith(".emf")) {
            return "image/x-emf";
        }
        if (lower.endsWith(".wmf")) {
            return "image/x-wmf";
        }
        return null;
    }

    private static String uniqueName(Map<String, byte[]> existing, String name) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int counter = 1;
        String candidate = base + "_cover" + ext;
        while (existing.containsKey(candidate)) {
            counter++;
            candidate = base + "_cover" + counter + ext;
        }
        return candidate;
    }

    /**
     * The target of a relationship, which points at the renamed part when the part had to be
     * renamed.
     */
    private static String targetOf(String newPartName, String originalTarget) {
        String prefix = "word/";
        if (newPartName.startsWith(prefix)) {
            return newPartName.substring(prefix.length());
        }
        return originalTarget;
    }

    // ------------------------------------------------------------------
    // Body splicing
    // ------------------------------------------------------------------


    /**
     * Inserts the cover page body in front of the report body.
     *
     * <p>The report's section properties ({@code <w:sectPr>}) are kept at the very end of the
     * merged body, because the cover page inherits the report's page setup. The cover page's
     * own section properties are dropped.</p>
     */
    private static String spliceBodies(String coverBody, String reportBody) {
        String coverInner = bodyContent(coverBody);
        String reportInner = bodyContent(reportBody);
        String reportSectPr = extractTrailingSectPr(reportBody);

        StringBuilder merged = new StringBuilder();
        merged.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        merged.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" ")
                .append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" ")
                .append("xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" ")
                .append("xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" ")
                .append("xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\n");
        merged.append("  <w:body>\n");
        merged.append(coverInner);
        // A page break so the report starts on a fresh sheet.
        merged.append("    <w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>\n");
        merged.append(reportInner);
        if (reportSectPr != null) {
            merged.append(reportSectPr);
        }
        merged.append("  </w:body>\n");
        merged.append("</w:document>\n");
        return merged.toString();
    }

    /** Returns everything between {@code <w:body>} and {@code </w:body>}. */
    private static String bodyContent(String documentXml) {
        int start = documentXml.indexOf("<w:body>");
        if (start < 0) {
            start = documentXml.indexOf("<w:body ");
        }
        if (start < 0) {
            return "";
        }
        int bodyStart = documentXml.indexOf('>', start) + 1;
        int end = documentXml.lastIndexOf("</w:body>");
        if (end < 0 || end < bodyStart) {
            return "";
        }
        String inner = documentXml.substring(bodyStart, end);
        // The cover page's own section properties are dropped; the report's are used instead.
        return inner.replaceAll("<w:sectPr\\b.*?</w:sectPr>", "").trim();
    }

    /** Extracts the trailing {@code <w:sectPr>} element of a document, if any. */
    private static String extractTrailingSectPr(String documentXml) {
        Matcher m = Pattern.compile("<w:sectPr\\b.*?</w:sectPr>", Pattern.DOTALL).matcher(documentXml);
        String last = null;
        while (m.find()) {
            last = m.group();
        }
        if (last == null) {
            return "    <w:sectPr>\n"
                    + "      <w:pgSz w:w=\"11906\" w:h=\"16838\"/>\n"
                    + "      <w:pgMar w:top=\"1000\" w:right=\"1080\" w:bottom=\"960\" w:left=\"1080\""
                    + " w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/>\n"
                    + "    </w:sectPr>\n";
        }
        return "    " + last + "\n";
    }

    // ------------------------------------------------------------------
    // Styles
    // ------------------------------------------------------------------

    /**
     * Adds the cover page styles that the report does not define yet.
     */
    private static byte[] mergeStyles(byte[] reportStyles, byte[] coverStyles) {
        if (reportStyles == null) {
            return coverStyles;
        }
        String report = new String(reportStyles, StandardCharsets.UTF_8);
        String cover = new String(coverStyles, StandardCharsets.UTF_8);

        List<String> coverStyleIds = styleIds(cover);
        StringBuilder extra = new StringBuilder();
        Matcher m = Pattern.compile("<w:style\\b.*?</w:style>", Pattern.DOTALL).matcher(cover);
        while (m.find()) {
            String style = m.group();
            String id = styleId(style);
            if (id == null || coverStyleIds.contains(id)) {
                continue;
            }
            if (report.contains("w:styleId=\"" + id + "\"")) {
                continue;
            }
            extra.append("  ").append(style.trim()).append('\n');
        }
        if (extra.length() == 0) {
            return reportStyles;
        }
        int close = report.lastIndexOf("</w:styles>");
        if (close < 0) {
            return reportStyles;
        }
        String merged = report.substring(0, close) + extra + report.substring(close);
        return merged.getBytes(StandardCharsets.UTF_8);
    }

    private static List<String> styleIds(String stylesXml) {
        List<String> ids = new ArrayList<>();
        Matcher m = Pattern.compile("w:styleId=\"([^\"]+)\"").matcher(stylesXml);
        while (m.find()) {
            ids.add(m.group(1));
        }
        return ids;
    }

    private static String styleId(String styleXml) {
        Matcher m = Pattern.compile("w:styleId=\"([^\"]+)\"").matcher(styleXml);
        return m.find() ? m.group(1) : null;
    }
}
