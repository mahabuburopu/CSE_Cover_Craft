package com.ruet.covergen.merge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Inflater;

/**
 * A parsed PDF file: its indirect objects, its page tree and the decoded content of each page.
 *
 * <p>The parser is deliberately small but complete enough for real student reports: it
 * resolves the classic cross-reference tables, unpacks object streams, follows the page
 * tree (including {@code /Pages} nodes and inherited attributes) and decodes page content
 * streams so the text can be previewed.</p>
 */
public final class PdfDocument {

    /** One page of the document. */
    public static final class Page {
        private final int objectNumber;
        private final double mediaWidth;
        private final double mediaHeight;
        private final List<String> textLines;
        private final byte[] contentBytes;
        private final PdfObject resources;
        private final boolean decodable;

        Page(int objectNumber, double mediaWidth, double mediaHeight, List<String> textLines,
             byte[] contentBytes, PdfObject resources, boolean decodable) {
            this.objectNumber = objectNumber;
            this.mediaWidth = mediaWidth;
            this.mediaHeight = mediaHeight;
            this.textLines = textLines;
            this.contentBytes = contentBytes;
            this.resources = resources;
            this.decodable = decodable;
        }

        /**
         * Whether the text of the page could be decoded.
         *
         * <p>A page is not decodable when it uses a two-byte CID font without a
         * {@code /ToUnicode} map, which is the case for many scanned documents.</p>
         */
        public boolean isDecodable() {
            return decodable;
        }

        /** The indirect object number of the page dictionary. */
        public int getObjectNumber() {
            return objectNumber;
        }

        /** Width of the page in PostScript points. */
        public double getMediaWidth() {
            return mediaWidth;
        }

        /** Height of the page in PostScript points. */
        public double getMediaHeight() {
            return mediaHeight;
        }

        /** Approximate text of the page, one entry per visual line. */
        public List<String> getTextLines() {
            return textLines;
        }

        /** The decoded content stream of the page. */
        public byte[] getContentBytes() {
            return contentBytes;
        }

        /**
         * The resource dictionary of the page, which holds its fonts.
         */
        public PdfObject getResources() {
            return resources;
        }
    }

    private final byte[] rawBytes;
    private final Map<Integer, PdfObject> objects = new LinkedHashMap<>();
    private final List<Page> pages = new ArrayList<>();
    private boolean encrypted;

    private PdfDocument(byte[] rawBytes, boolean encrypted) {
        this.rawBytes = rawBytes;
        this.encrypted = encrypted;
    }

    /** Whether the source document used an encryption dictionary. */
    public boolean isEncrypted() {
        return encrypted;
    }

    /** The pages of the document, in reading order. */
    public List<Page> getPages() {
        return pages;
    }

    /** The parsed indirect objects keyed by object number. */
    public Map<Integer, PdfObject> getObjects() {
        return objects;
    }

    /** The raw bytes of the source file. */
    public byte[] getRawBytes() {
        return rawBytes;
    }

    /** Resolves a reference to the object it points at, or {@code null}. */
    public PdfObject resolve(PdfObject object) {
        if (object instanceof PdfObject.PdfReference) {
            return objects.get(((PdfObject.PdfReference) object).getObjectNumber());
        }
        return object;
    }

    /**
     * Parses a PDF file from disk.
     *
     * @throws IOException when the file cannot be read or is not a usable PDF
     */
    public static PdfDocument parse(java.nio.file.Path path) throws IOException {
        byte[] bytes = java.nio.file.Files.readAllBytes(path);
        return parse(bytes);
    }

    /**
     * Parses PDF bytes.
     *
     * @throws IOException when the data is not a usable PDF
     */
    public static PdfDocument parse(byte[] bytes) throws IOException {
        if (!looksLikePdf(bytes)) {
            throw new IOException("The selected file is not a valid PDF document.");
        }
        PdfDocument doc = new PdfDocument(bytes, false);
        try {
            doc.load();
        } catch (PdfSyntaxParser.PdfSyntaxException ex) {
            throw new IOException("The PDF could not be parsed: " + ex.getMessage(), ex);
        }
        return doc;
    }

    private static boolean looksLikePdf(byte[] bytes) {
        int limit = Math.min(bytes.length, 1024);
        for (int i = 0; i < limit; i++) {
            if (bytes[i] == '%' && i + 4 <= bytes.length
                    && new String(bytes, i, 5, StandardCharsets.ISO_8859_1).startsWith("%PDF-")) {
                return true;
            }
        }
        return false;
    }

    private void load() throws PdfSyntaxParser.PdfSyntaxException {
        List<PdfSyntaxParser.IndirectObject> scanned = PdfSyntaxParser.scanObjects(rawBytes);
        for (PdfSyntaxParser.IndirectObject obj : scanned) {
            objects.put(obj.number, obj.value);
        }
        if (objects.isEmpty()) {
            throw new PdfSyntaxParser.PdfSyntaxException("no objects found");
        }

        if (hasEncryption()) {
            // Encrypted documents cannot be merged without implementing the standard security
            // handler, so they are reported as unsupported rather than silently corrupted.
            encrypted = true;
            return;
        }

        expandObjectStreams();
        buildPageTree();
    }

    /**
     * Detects an {@code /Encrypt} entry, which means the document needs a password.
     */
    private boolean hasEncryption() {
        for (PdfObject value : objects.values()) {
            if (value instanceof PdfObject.PdfDictionary
                    && ((PdfObject.PdfDictionary) value).has("Encrypt")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Unpacks every object stream ({@code /Type /ObjStm}) so that the objects it holds become
     * regular members of the document.
     */
    private void expandObjectStreams() {
        List<Integer> containerNumbers = new ArrayList<>();
        for (Map.Entry<Integer, PdfObject> entry : objects.entrySet()) {
            PdfObject value = entry.getValue();
            if (value instanceof PdfObject.PdfStream) {
                PdfObject.PdfStream stream = (PdfObject.PdfStream) value;
                PdfObject type = stream.getDictionary().get("Type");
                if (type instanceof PdfObject.PdfName && "ObjStm".equals(((PdfObject.PdfName) type).getName())) {
                    containerNumbers.add(entry.getKey());
                }
            }
        }
        for (int containerNumber : containerNumbers) {
            PdfObject.PdfStream container = (PdfObject.PdfStream) objects.get(containerNumber);
            try {
                for (Map.Entry<Integer, PdfObject> nested : parseObjectStream(container).entrySet()) {
                    objects.putIfAbsent(nested.getKey(), nested.getValue());
                }
            } catch (RuntimeException ignored) {
                // A broken object stream must not abort the whole document.
            }
        }
    }

    private Map<Integer, PdfObject> parseObjectStream(PdfObject.PdfStream container) {
        Map<Integer, PdfObject> result = new HashMap<>();
        byte[] decoded = decodeStream(container);
        PdfObject.PdfNumber countObj = asNumber(container.getDictionary().get("N"));
        PdfObject.PdfNumber firstObj = asNumber(container.getDictionary().get("First"));
        if (countObj == null || firstObj == null) {
            return result;
        }
        int count = (int) countObj.getLong();
        int first = (int) firstObj.getLong();

        PdfSyntaxParser headerParser = new PdfSyntaxParser(decoded);
        List<Integer> offsets = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            PdfObject num;
            PdfObject off;
            try {
                num = headerParser.parseObject();
                off = headerParser.parseObject();
            } catch (PdfSyntaxParser.PdfSyntaxException ex) {
                break;
            }
            if (num instanceof PdfObject.PdfNumber && off instanceof PdfObject.PdfNumber) {
                numbers.add((int) ((PdfObject.PdfNumber) num).getLong());
                offsets.add((int) ((PdfObject.PdfNumber) off).getLong());
            }
        }

        for (int i = 0; i < numbers.size(); i++) {
            int start = first + offsets.get(i);
            int end = (i + 1 < offsets.size()) ? first + offsets.get(i + 1) : decoded.length;
            if (start < 0 || start >= decoded.length || end > decoded.length || end <= start) {
                continue;
            }
            byte[] slice = new byte[end - start];
            System.arraycopy(decoded, start, slice, 0, slice.length);
            try {
                PdfSyntaxParser valueParser = new PdfSyntaxParser(slice);
                result.put(numbers.get(i), valueParser.parseObject());
            } catch (PdfSyntaxParser.PdfSyntaxException ignored) {
                // Skip the unreadable entry but keep the rest of the document.
            }
        }
        return result;
    }

    /**
     * Builds the page list by walking the {@code /Root} → {@code /Pages} tree.
     */
    private void buildPageTree() {
        PdfObject root = findRoot();
        if (!(root instanceof PdfObject.PdfDictionary)) {
            pages.addAll(fallbackPages());
            return;
        }
        PdfObject pagesRef = ((PdfObject.PdfDictionary) root).get("Pages");
        PdfObject pagesNode = resolve(pagesRef);
        if (!(pagesNode instanceof PdfObject.PdfDictionary)) {
            pages.addAll(fallbackPages());
            return;
        }
        Map<String, PdfObject> inherited = new HashMap<>();
        collectPages(pagesNode, inherited, new HashMap<>());
        if (pages.isEmpty()) {
            pages.addAll(fallbackPages());
        }
    }

    /**
     * Finds the document catalog.
     *
     * <p>The trailer's {@code /Root} entry is authoritative. When it is missing (for example
     * in a file whose trailer was written by an unusual producer) the catalog is located by
     * scanning the objects for a {@code /Type /Catalog} dictionary.</p>
     */
    private PdfObject findRoot() {
        PdfObject trailer = findTrailer();
        if (trailer instanceof PdfObject.PdfDictionary) {
            PdfObject root = ((PdfObject.PdfDictionary) trailer).get("Root");
            PdfObject resolved = resolve(root);
            if (resolved instanceof PdfObject.PdfDictionary) {
                return resolved;
            }
        }
        for (PdfObject value : objects.values()) {
            if (value instanceof PdfObject.PdfDictionary) {
                PdfObject.PdfDictionary dict = (PdfObject.PdfDictionary) value;
                PdfObject type = dict.get("Type");
                if (type instanceof PdfObject.PdfName && "Catalog".equals(((PdfObject.PdfName) type).getName())) {
                    return dict;
                }
            }
        }
        return null;
    }

    /**
     * Reads the trailer dictionary of the file.
     */
    private PdfObject findTrailer() {
        // The trailer sits after the last "trailer" keyword of the file.
        int searchFrom = Math.max(0, rawBytes.length - 4096);
        int idx = lastIndexOf(rawBytes, "trailer", searchFrom);
        while (idx >= 0) {
            try {
                PdfSyntaxParser parser = new PdfSyntaxParser(rawBytes);
                parser.setPosition(idx + "trailer".length());
                return parser.parseObject();
            } catch (PdfSyntaxParser.PdfSyntaxException ignored) {
                idx = lastIndexOf(rawBytes, "trailer", Math.max(0, idx - 1));
            }
        }
        // A cross-reference stream file has no "trailer" keyword; its dictionary carries /Root.
        for (PdfObject value : objects.values()) {
            if (value instanceof PdfObject.PdfDictionary
                    && ((PdfObject.PdfDictionary) value).has("Root")
                    && ((PdfObject.PdfDictionary) value).has("Size")) {
                return value;
            }
        }
        return null;
    }

    private static int lastIndexOf(byte[] haystack, String needle, int from) {
        byte[] n = needle.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = Math.min(from, haystack.length - n.length); i >= 0; i--) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private void collectPages(PdfObject node, Map<String, PdfObject> inherited, Map<Integer, Boolean> visited) {
        if (!(node instanceof PdfObject.PdfDictionary)) {
            return;
        }
        PdfObject.PdfDictionary dict = (PdfObject.PdfDictionary) node;

        for (String key : new String[]{"Resources", "MediaBox", "CropBox", "Rotate"}) {
            if (dict.has(key)) {
                inherited.put(key, dict.get(key));
            }
        }

        PdfObject kids = resolve(dict.get("Kids"));
        if (kids instanceof PdfObject.PdfArray) {
            for (PdfObject kid : ((PdfObject.PdfArray) kids).getItems()) {
                PdfObject resolved = resolve(kid);
                if (!(resolved instanceof PdfObject.PdfDictionary)) {
                    continue;
                }
                PdfObject.PdfDictionary kidDict = (PdfObject.PdfDictionary) resolved;
                PdfObject type = kidDict.get("Type");
                String typeName = type instanceof PdfObject.PdfName ? ((PdfObject.PdfName) type).getName() : "";
                int number = kid instanceof PdfObject.PdfReference
                        ? ((PdfObject.PdfReference) kid).getObjectNumber() : -1;
                if (number >= 0 && visited.put(number, Boolean.TRUE) != null) {
                    continue;
                }
                if ("Page".equals(typeName)) {
                    pages.add(buildPage(kidDict, number, inherited));
                } else {
                    collectPages(kidDict, inherited, visited);
                }
            }
            return;
        }

        if ("Page".equals(dict.get("Type") instanceof PdfObject.PdfName
                ? ((PdfObject.PdfName) dict.get("Type")).getName() : "")) {
            pages.add(buildPage(dict, -1, inherited));
        }
    }

    private Page buildPage(PdfObject.PdfDictionary dict, int number, Map<String, PdfObject> inherited) {
        PdfObject mediaBox = dict.has("MediaBox") ? dict.get("MediaBox") : inherited.get("MediaBox");
        double width = 595.28;
        double height = 841.89;
        PdfObject resolvedMedia = resolve(mediaBox);
        if (resolvedMedia instanceof PdfObject.PdfArray) {
            List<PdfObject> box = ((PdfObject.PdfArray) resolvedMedia).getItems();
            if (box.size() >= 4) {
                double x0 = numberOf(box.get(0));
                double y0 = numberOf(box.get(1));
                double x1 = numberOf(box.get(2));
                double y1 = numberOf(box.get(3));
                width = Math.abs(x1 - x0);
                height = Math.abs(y1 - y0);
                if (width <= 0) {
                    width = 595.28;
                }
                if (height <= 0) {
                    height = 841.89;
                }
            }
        }

        byte[] content = readPageContent(dict, inherited);
        // The fonts of the page decide how the character codes are decoded.
        PdfObject resources = dict.has("Resources") ? dict.get("Resources") : inherited.get("Resources");
        Map<String, PdfFontDecoder.Font> fonts = PdfFontDecoder.readFonts(this, resources);
        List<String> lines = PdfTextExtractor.extract(content, fonts);
        boolean decodable = true;
        for (PdfFontDecoder.Font font : fonts.values()) {
            if (!font.isDecodable()) {
                decodable = false;
                break;
            }
        }
        return new Page(number, width, height, lines, content, resources, decodable);
    }

    private byte[] readPageContent(PdfObject.PdfDictionary dict, Map<String, PdfObject> inherited) {
        PdfObject contents = dict.has("Contents") ? dict.get("Contents") : inherited.get("Contents");
        PdfObject resolved = resolve(contents);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (resolved instanceof PdfObject.PdfStream) {
            out.writeBytes(decodeStream((PdfObject.PdfStream) resolved));
        } else if (resolved instanceof PdfObject.PdfArray) {
            for (PdfObject item : ((PdfObject.PdfArray) resolved).getItems()) {
                PdfObject part = resolve(item);
                if (part instanceof PdfObject.PdfStream) {
                    out.writeBytes(decodeStream((PdfObject.PdfStream) part));
                    out.write('\n');
                }
            }
        }
        return out.toByteArray();
    }

    /**
     * Fallback for documents whose page tree cannot be walked: every object that declares
     * itself a page is used directly.
     */
    private List<Page> fallbackPages() {
        List<Page> result = new ArrayList<>();
        Map<String, PdfObject> inherited = new HashMap<>();
        for (Map.Entry<Integer, PdfObject> entry : objects.entrySet()) {
            PdfObject value = entry.getValue();
            if (value instanceof PdfObject.PdfDictionary) {
                PdfObject.PdfDictionary dict = (PdfObject.PdfDictionary) value;
                PdfObject type = dict.get("Type");
                if (type instanceof PdfObject.PdfName && "Page".equals(((PdfObject.PdfName) type).getName())) {
                    result.add(buildPage(dict, entry.getKey(), inherited));
                }
            }
        }
        result.sort((a, b) -> Integer.compare(a.getObjectNumber(), b.getObjectNumber()));
        return result;
    }

    /**
     * Decodes a stream according to its {@code /Filter} chain.
     */
    byte[] decodeStream(PdfObject.PdfStream stream) {
        byte[] data = stream.getRawData();
        PdfObject filter = stream.getDictionary().get("Filter");
        List<String> filters = new ArrayList<>();
        if (filter instanceof PdfObject.PdfName) {
            filters.add(((PdfObject.PdfName) filter).getName());
        } else if (filter instanceof PdfObject.PdfArray) {
            for (PdfObject item : ((PdfObject.PdfArray) filter).getItems()) {
                PdfObject resolved = resolve(item);
                if (resolved instanceof PdfObject.PdfName) {
                    filters.add(((PdfObject.PdfName) resolved).getName());
                }
            }
        }
        for (String name : filters) {
            if ("FlateDecode".equals(name) || "Fl".equals(name)) {
                data = inflate(data);
            } else if ("ASCIIHexDecode".equals(name) || "AHx".equals(name)) {
                data = asciiHexDecode(data);
            } else {
                // Unsupported filter (DCT, LZW, JPX, ...): the raw bytes stay as they are.
                return data;
            }
        }
        return data;
    }

    private static byte[] inflate(byte[] data) {
        for (int attempt = 0; attempt < 2; attempt++) {
            Inflater inflater = new Inflater();
            inflater.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            try {
                while (!inflater.finished()) {
                    int n = inflater.inflate(buffer);
                    if (n == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) {
                            break;
                        }
                    }
                    out.write(buffer, 0, n);
                }
            } catch (java.util.zip.DataFormatException ignored) {
                // Truncated stream: keep what was decoded.
            } finally {
                inflater.end();
            }
            if (out.size() > 0) {
                return out.toByteArray();
            }
            // Some writers emit a stray leading byte; retry after skipping it.
            if (attempt == 0 && data.length > 1) {
                data = new byte[data.length - 1];
                System.arraycopy(data, 0, data, 0, data.length);
                byte[] trimmed = new byte[data.length];
                System.arraycopy(data, 0, trimmed, 0, trimmed.length);
                data = trimmed;
            }
        }
        return new byte[0];
    }

    private static byte[] asciiHexDecode(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int high = -1;
        for (byte b : data) {
            int c = b & 0xFF;
            if (c == '>') {
                break;
            }
            int v = hexValue(c);
            if (v < 0) {
                continue;
            }
            if (high < 0) {
                high = v;
            } else {
                out.write((high << 4) | v);
                high = -1;
            }
        }
        if (high >= 0) {
            out.write(high << 4);
        }
        return out.toByteArray();
    }

    private static int hexValue(int c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static PdfObject.PdfNumber asNumber(PdfObject object) {
        if (object instanceof PdfObject.PdfNumber) {
            return (PdfObject.PdfNumber) object;
        }
        return null;
    }

    private static double numberOf(PdfObject object) {
        if (object instanceof PdfObject.PdfNumber) {
            return ((PdfObject.PdfNumber) object).getValue();
        }
        return 0;
    }
}
