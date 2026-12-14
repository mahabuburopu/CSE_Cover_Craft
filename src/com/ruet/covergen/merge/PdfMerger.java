package com.ruet.covergen.merge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Merges a generated cover page PDF in front of an existing report PDF.
 *
 * <p>The merger is dependency free. It parses both documents, copies every indirect object of
 * the report into a new file, renumbers the objects so the two files can live side by side,
 * and rebuilds a single page tree whose first page is the cover page.</p>
 */
public final class PdfMerger {

    /** The result of a merge: the merged bytes and the number of pages. */
    public static final class Result {
        private final byte[] bytes;
        private final int pageCount;

        Result(byte[] bytes, int pageCount) {
            this.bytes = bytes;
            this.pageCount = pageCount;
        }

        /** The merged PDF file content. */
        public byte[] getBytes() {
            return bytes;
        }

        /** The total number of pages in the merged document. */
        public int getPageCount() {
            return pageCount;
        }
    }

    private PdfMerger() {
    }

    /**
     * Merges a cover page PDF and a report PDF into a single document.
     *
     * @param coverBytes the generated cover page PDF
     * @param reportBytes the existing report PDF
     * @return the merged document
     * @throws IOException when one of the documents cannot be parsed or merged
     */
    public static Result merge(byte[] coverBytes, byte[] reportBytes) throws IOException {
        PdfDocument cover = PdfDocument.parse(coverBytes);
        PdfDocument report = PdfDocument.parse(reportBytes);

        if (report.isEncrypted()) {
            throw new IOException("The selected PDF is password protected and cannot be merged. "
                    + "Remove the password and try again.");
        }
        if (cover.getPages().isEmpty()) {
            throw new IOException("The generated cover page has no pages.");
        }

        Writer writer = new Writer();
        writer.addDocument(cover, true);
        writer.addDocument(report, false);
        return new Result(writer.write(), writer.pageCount);
    }

    /**
     * Incremental writer that renumbers objects while copying them.
     */
    private static final class Writer {
        private final List<byte[]> objects = new ArrayList<>();
        private final Map<Integer, Integer> numberMap = new HashMap<>();
        private int nextNumber = 1;

        int pageCount;
        int rootNumber;
        private int firstPagesNumber = -1;

        /**
         * Copies every object of a document into the output, remapping all references.
         *
         * <p>Only the first document contributes the catalog and the page tree; the later
         * documents contribute their pages, so the merged file ends up with exactly one root
         * and one page tree listing every page in order.</p>
         */
        void addDocument(PdfDocument document, boolean isFirst) throws IOException {
            int rootNumberInSource = findCatalogNumber(document);
            if (rootNumberInSource < 0) {
                throw new IOException("The PDF has no document catalog.");
            }
            PdfObject root = document.getObjects().get(rootNumberInSource);
            PdfObject pageTree = document.resolve(((PdfObject.PdfDictionary) root).get("Pages"));
            if (!(pageTree instanceof PdfObject.PdfDictionary)) {
                throw new IOException("The PDF has no page tree.");
            }
            PdfObject.PdfDictionary pageTreeDict = (PdfObject.PdfDictionary) pageTree;

            // The catalog and the page tree of the source are replaced by the merged ones, so
            // they are not copied; their child pages are.
            Set<Integer> skipped = new HashSet<>();
            skipped.add(rootNumberInSource);
            if (pageTree instanceof PdfObject.PdfReference) {
                skipped.add(((PdfObject.PdfReference) pageTree).getObjectNumber());
            } else {
                for (Map.Entry<Integer, PdfObject> entry : document.getObjects().entrySet()) {
                    if (entry.getValue() == pageTree) {
                        skipped.add(entry.getKey());
                        break;
                    }
                }
            }

            Map<Integer, Integer> localMap = new HashMap<>();
            for (Map.Entry<Integer, PdfObject> entry : document.getObjects().entrySet()) {
                if (skipped.contains(entry.getKey())) {
                    continue;
                }
                localMap.put(entry.getKey(), reserve());
            }
            for (Map.Entry<Integer, PdfObject> entry : document.getObjects().entrySet()) {
                Integer target = localMap.get(entry.getKey());
                if (target == null) {
                    continue;
                }
                writeObject(target, remap(entry.getValue(), localMap));
            }

            int pagesNumber = reserve();
            List<Integer> kidNumbers = new ArrayList<>();
            PdfObject kids = pageTreeDict.get("Kids");
            if (kids instanceof PdfObject.PdfArray) {
                for (PdfObject kid : ((PdfObject.PdfArray) kids).getItems()) {
                    if (kid instanceof PdfObject.PdfReference) {
                        Integer mapped = localMap.get(((PdfObject.PdfReference) kid).getObjectNumber());
                        if (mapped != null) {
                            kidNumbers.add(mapped);
                        }
                    }
                }
            }
            int count = kidNumbers.size();

            StringBuilder kidsText = new StringBuilder();
            for (Integer kid : kidNumbers) {
                kidsText.append(kid).append(" 0 R ");
            }

            if (isFirst) {
                String pagesDict = "<< /Type /Pages /Kids [" + kidsText.toString().trim()
                        + "] /Count " + count + " >>";
                writeObject(pagesNumber, pagesDict.getBytes(StandardCharsets.US_ASCII));

                int catalogNumber = reserve();
                String catalog = "<< /Type /Catalog /Pages " + pagesNumber + " 0 R >>";
                writeObject(catalogNumber, catalog.getBytes(StandardCharsets.US_ASCII));

                rootNumber = catalogNumber;
                firstPagesNumber = pagesNumber;
                pageCount += count;
            } else {
                appendKids(firstPagesNumber, kidNumbers);
            }
        }

        /**
         * Appends page references to the already written page tree of the first document.
         */
        private void appendKids(int pagesNumber, List<Integer> kidNumbers) {
            if (kidNumbers.isEmpty()) {
                return;
            }
            StringBuilder kidsText = new StringBuilder();
            for (Integer kid : kidNumbers) {
                kidsText.append(kid).append(" 0 R ");
            }
            for (int i = 0; i < objects.size(); i++) {
                if (!objectNumbers.get(i).equals(pagesNumber)) {
                    continue;
                }
                String existing = new String(objects.get(i), StandardCharsets.ISO_8859_1);
                int insertAt = existing.indexOf("/Kids [");
                if (insertAt < 0) {
                    return;
                }
                int closeAt = existing.indexOf(']', insertAt);
                if (closeAt < 0) {
                    return;
                }
                String updated = existing.substring(0, closeAt) + " " + kidsText.toString().trim() + " "
                        + existing.substring(closeAt);
                updated = updated.replaceFirst("/Count \\d+", "/Count " + (pageCount + kidNumbers.size()));
                objects.set(i, updated.getBytes(StandardCharsets.ISO_8859_1));
                pageCount += kidNumbers.size();
                return;
            }
        }

        private int reserve() {
            return nextNumber++;
        }

        private void writeObject(int number, PdfObject value) throws IOException {
            writeObject(number, serialize(value));
        }

        private void writeObject(int number, byte[] raw) {
            objects.add(raw);
            objectNumbers.add(number);
        }

        private final List<Integer> objectNumbers = new ArrayList<>();

        /** Rewrites every reference of a copied object to the new object numbers. */
        private PdfObject remap(PdfObject value, Map<Integer, Integer> localMap) {
            if (value instanceof PdfObject.PdfReference) {
                int original = ((PdfObject.PdfReference) value).getObjectNumber();
                Integer mapped = localMap.get(original);
                if (mapped == null) {
                    mapped = original;
                }
                return new PdfObject.PdfReference(mapped, 0);
            }
            if (value instanceof PdfObject.PdfDictionary) {
                PdfObject.PdfDictionary source = (PdfObject.PdfDictionary) value;
                PdfObject.PdfDictionary copy = new PdfObject.PdfDictionary();
                for (Map.Entry<String, PdfObject> entry : source.getEntries().entrySet()) {
                    copy.put(entry.getKey(), remap(entry.getValue(), localMap));
                }
                return copy;
            }
            if (value instanceof PdfObject.PdfArray) {
                PdfObject.PdfArray source = (PdfObject.PdfArray) value;
                PdfObject.PdfArray copy = new PdfObject.PdfArray();
                for (PdfObject item : source.getItems()) {
                    copy.add(remap(item, localMap));
                }
                return copy;
            }
            return value;
        }

        private byte[] serialize(PdfObject value) throws IOException {
            if (value instanceof PdfObject.PdfStream) {
                PdfObject.PdfStream stream = (PdfObject.PdfStream) value;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(serializeDictionary(stream.getDictionary()).getBytes(StandardCharsets.ISO_8859_1));
                out.write('\n');
                out.write("stream\n".getBytes(StandardCharsets.ISO_8859_1));
                out.write(stream.getRawData());
                out.write("\nendstream".getBytes(StandardCharsets.ISO_8859_1));
                return out.toByteArray();
            }
            return serializeValue(value).getBytes(StandardCharsets.ISO_8859_1);
        }

        private String serializeDictionary(PdfObject.PdfDictionary dict) {
            StringBuilder sb = new StringBuilder("<<");
            for (Map.Entry<String, PdfObject> entry : dict.getEntries().entrySet()) {
                sb.append(' ').append('/').append(entry.getKey()).append(' ');
                sb.append(serializeValue(entry.getValue()));
            }
            sb.append(" >>");
            return sb.toString();
        }

        private String serializeValue(PdfObject value) {
            if (value instanceof PdfObject.PdfDictionary) {
                return serializeDictionary((PdfObject.PdfDictionary) value);
            }
            if (value instanceof PdfObject.PdfArray) {
                StringBuilder sb = new StringBuilder("[");
                for (PdfObject item : ((PdfObject.PdfArray) value).getItems()) {
                    sb.append(serializeValue(item)).append(' ');
                }
                sb.append(']');
                return sb.toString();
            }
            if (value instanceof PdfObject.PdfName) {
                return "/" + ((PdfObject.PdfName) value).getName();
            }
            if (value instanceof PdfObject.PdfNumber) {
                return value.toString();
            }
            if (value instanceof PdfObject.PdfBoolean) {
                return ((PdfObject.PdfBoolean) value).getValue() ? "true" : "false";
            }
            if (value instanceof PdfObject.PdfNull) {
                return "null";
            }
            if (value instanceof PdfObject.PdfReference) {
                return value.toString();
            }
            if (value instanceof PdfObject.PdfString) {
                PdfObject.PdfString str = (PdfObject.PdfString) value;
                if (str.isHexadecimal()) {
                    StringBuilder hex = new StringBuilder("<");
                    for (byte b : str.getBytes()) {
                        hex.append(String.format("%02X", b & 0xFF));
                    }
                    hex.append('>');
                    return hex.toString();
                }
                return "(" + escapeLiteral(new String(str.getBytes(), StandardCharsets.ISO_8859_1)) + ")";
            }
            return "null";
        }

        private static String escapeLiteral(String text) {
            StringBuilder out = new StringBuilder(text.length() + 8);
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '(' || c == ')' || c == '\\') {
                    out.append('\\').append(c);
                } else if (c < 32 || c > 126) {
                    out.append(String.format("\\%03o", c & 0xFF));
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }

        /**
         * Finds the object number of the document catalog.
         */
        private static int findCatalogNumber(PdfDocument document) {
            for (Map.Entry<Integer, PdfObject> entry : document.getObjects().entrySet()) {
                PdfObject value = entry.getValue();
                if (value instanceof PdfObject.PdfDictionary) {
                    PdfObject.PdfDictionary dict = (PdfObject.PdfDictionary) value;
                    PdfObject type = dict.get("Type");
                    if (type instanceof PdfObject.PdfName
                            && "Catalog".equals(((PdfObject.PdfName) type).getName())) {
                        return entry.getKey();
                    }
                }
            }
            return -1;
        }

        /**
         * Serializes the merged document with a fresh cross-reference table.
         */
        byte[] write() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n".getBytes(StandardCharsets.ISO_8859_1));

            Map<Integer, Integer> offsets = new LinkedHashMap<>();
            for (int i = 0; i < objects.size(); i++) {
                int number = objectNumbers.get(i);
                offsets.put(number, out.size());
                out.write((number + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
                out.write(objects.get(i));
                out.write("endobj\n".getBytes(StandardCharsets.US_ASCII));
            }

            int xrefOffset = out.size();
            int size = nextNumber;
            StringBuilder xref = new StringBuilder();
            xref.append("xref\n");
            xref.append("0 ").append(size).append('\n');
            xref.append("0000000000 65535 f \n");
            for (int number = 1; number < size; number++) {
                Integer offset = offsets.get(number);
                if (offset == null) {
                    xref.append("0000000000 65535 f \n");
                } else {
                    xref.append(String.format("%010d 00000 n \n", offset));
                }
            }
            xref.append("trailer\n");
            xref.append("<< /Size ").append(size).append(" /Root ").append(rootNumber).append(" 0 R >>\n");
            xref.append("startxref\n");
            xref.append(xrefOffset).append('\n');
            xref.append("%%EOF\n");
            out.write(xref.toString().getBytes(StandardCharsets.US_ASCII));
            return out.toByteArray();
        }
    }
}
