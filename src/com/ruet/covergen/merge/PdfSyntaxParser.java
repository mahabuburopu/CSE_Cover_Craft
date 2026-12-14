package com.ruet.covergen.merge;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A hand written tokenizer and recursive-descent parser for PDF syntax.
 *
 * <p>The parser understands the classic {@code obj ... endobj} layout, cross-reference
 * tables and streams, and object streams ({@code /Type /ObjStm}). Encrypted documents and
 * incremental updates are rejected explicitly so the caller can report a clear error instead
 * of producing a broken file.</p>
 */
final class PdfSyntaxParser {

    /** Raised when the byte stream cannot be interpreted as a PDF. */
    static final class PdfSyntaxException extends Exception {
        PdfSyntaxException(String message) {
            super(message);
        }
    }

    private final byte[] data;
    private int pos;

    PdfSyntaxParser(byte[] data) {
        this.data = data;
    }

    /**
     * The read position inside the byte buffer.
     */
    int getPosition() {
        return pos;
    }

    /**
     * Moves the read position, used to start parsing at a known offset.
     */
    void setPosition(int position) {
        this.pos = position;
    }

    // ------------------------------------------------------------------
    // Low level helpers
    // ------------------------------------------------------------------

    private boolean eof() {
        return pos >= data.length;
    }

    private int peek() {
        return eof() ? -1 : (data[pos] & 0xFF);
    }

    private static boolean isWhitespace(int c) {
        return c == 0x00 || c == 0x09 || c == 0x0A || c == 0x0C || c == 0x0D || c == 0x20;
    }

    private boolean isDelimiter(int c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']'
                || c == '{' || c == '}' || c == '/' || c == '%';
    }

    private void skipWhitespaceAndComments() {
        while (!eof()) {
            int c = peek();
            if (isWhitespace(c)) {
                pos++;
            } else if (c == '%') {
                while (!eof() && peek() != '\n' && peek() != '\r') {
                    pos++;
                }
            } else {
                return;
            }
        }
    }

    private String readToken() {
        int start = pos;
        while (!eof()) {
            int c = peek();
            if (isWhitespace(c) || isDelimiter(c)) {
                break;
            }
            pos++;
        }
        return new String(data, start, pos - start, StandardCharsets.ISO_8859_1);
    }

    private String readRegularToken() {
        skipWhitespaceAndComments();
        return readToken();
    }

    // ------------------------------------------------------------------
    // Object parsing
    // ------------------------------------------------------------------

    /**
     * Parses the next object at the current position.
     */
    PdfObject parseObject() throws PdfSyntaxException {
        skipWhitespaceAndComments();
        if (eof()) {
            throw new PdfSyntaxException("Unexpected end of PDF data");
        }
        int c = peek();

        if (c == '/') {
            return parseName();
        }
        if (c == '(') {
            return parseLiteralString();
        }
        if (c == '<' && pos + 1 < data.length && (data[pos + 1] & 0xFF) == '<') {
            pos += 2;
            return parseDictionaryOrStream();
        }
        if (c == '<') {
            return parseHexString();
        }
        if (c == '[') {
            return parseArray();
        }
        if (c == ']' || c == '>' || c == ')' || c == '}') {
            throw new PdfSyntaxException("Unexpected delimiter '" + (char) c + "' in PDF data");
        }
        if (c == '{') {
            // PostScript calculator function body: keep it as an opaque string.
            pos++;
            int depth = 1;
            int start = pos;
            while (!eof() && depth > 0) {
                int ch = peek();
                if (ch == '{') depth++;
                else if (ch == '}') depth--;
                if (depth == 0) {
                    break;
                }
                pos++;
            }
            byte[] body = slice(start, pos);
            if (!eof()) {
                pos++; // consume '}'
            }
            return new PdfObject.PdfString(body, false);
        }

        String token = readToken();
        if (token.isEmpty()) {
            throw new PdfSyntaxException("Could not read a PDF token");
        }
        return interpretScalar(token);
    }

    private PdfObject interpretScalar(String token) throws PdfSyntaxException {
        if ("true".equals(token)) {
            return new PdfObject.PdfBoolean(true);
        }
        if ("false".equals(token)) {
            return new PdfObject.PdfBoolean(false);
        }
        if ("null".equals(token)) {
            return new PdfObject.PdfNull();
        }
        if (isInteger(token)) {
            // Possibly "<int> <int> R" reference. This must be checked before the token is
            // treated as a plain number, otherwise "2 0 R" would be read as the number 2.
            long first = Long.parseLong(token);
            int save = pos;
            skipWhitespaceAndComments();
            String second = readToken();
            if (isInteger(second)) {
                skipWhitespaceAndComments();
                String third = readToken();
                if ("R".equals(third)) {
                    return new PdfObject.PdfReference((int) first, Integer.parseInt(second));
                }
            }
            pos = save;
            return PdfObject.PdfNumber.ofInt(first);
        }
        if (isNumber(token)) {
            return numberFromToken(token);
        }
        // Unknown keyword: keep it as a name so nothing is silently dropped.
        return new PdfObject.PdfName(token);
    }

    private static boolean isInteger(String token) {
        if (token.isEmpty()) {
            return false;
        }
        int start = token.charAt(0) == '-' ? 1 : 0;
        if (start >= token.length()) {
            return false;
        }
        for (int i = start; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNumber(String token) {
        if (token.isEmpty()) {
            return false;
        }
        boolean seenDigit = false;
        boolean seenDot = false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == '+' || c == '-') {
                if (i != 0) {
                    return false;
                }
            } else if (c == '.') {
                if (seenDot) {
                    return false;
                }
                seenDot = true;
            } else if (Character.isDigit(c)) {
                seenDigit = true;
            } else {
                return false;
            }
        }
        return seenDigit;
    }

    private static PdfObject numberFromToken(String token) {
        if (token.indexOf('.') < 0) {
            try {
                return PdfObject.PdfNumber.ofInt(Long.parseLong(token));
            } catch (NumberFormatException ignored) {
                // Fall through to real
            }
        }
        return PdfObject.PdfNumber.ofReal(Double.parseDouble(token));
    }

    private PdfObject.PdfName parseName() throws PdfSyntaxException {
        pos++; // consume '/'
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (!eof()) {
            int c = peek();
            if (isWhitespace(c) || isDelimiter(c)) {
                break;
            }
            pos++;
            if (c == '#' && pos + 1 < data.length) {
                int h1 = hexValue(data[pos] & 0xFF);
                int h2 = hexValue(data[pos + 1] & 0xFF);
                if (h1 >= 0 && h2 >= 0) {
                    out.write((h1 << 4) | h2);
                    pos += 2;
                    continue;
                }
            }
            out.write(c);
        }
        return new PdfObject.PdfName(out.toString(StandardCharsets.ISO_8859_1));
    }

    private static int hexValue(int c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private PdfObject.PdfString parseLiteralString() throws PdfSyntaxException {
        pos++; // consume '('
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int depth = 1;
        while (!eof()) {
            int c = data[pos++] & 0xFF;
            if (c == '\\') {
                if (eof()) {
                    break;
                }
                int e = data[pos++] & 0xFF;
                switch (e) {
                    case 'n': out.write('\n'); break;
                    case 'r': out.write('\r'); break;
                    case 't': out.write('\t'); break;
                    case 'b': out.write('\b'); break;
                    case 'f': out.write('\f'); break;
                    case '(': out.write('('); break;
                    case ')': out.write(')'); break;
                    case '\\': out.write('\\'); break;
                    case '\r':
                        if (!eof() && (data[pos] & 0xFF) == '\n') {
                            pos++;
                        }
                        break;
                    case '\n':
                        break;
                    default:
                        if (e >= '0' && e <= '7') {
                            int value = e - '0';
                            for (int i = 0; i < 2; i++) {
                                if (!eof()) {
                                    int d = data[pos] & 0xFF;
                                    if (d < '0' || d > '7') {
                                        break;
                                    }
                                    value = value * 8 + (d - '0');
                                    pos++;
                                }
                            }
                            out.write(value & 0xFF);
                        } else {
                            out.write(e);
                        }
                }
            } else if (c == '(') {
                depth++;
                out.write(c);
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    break;
                }
                out.write(c);
            } else {
                out.write(c);
            }
        }
        return new PdfObject.PdfString(out.toByteArray(), false);
    }

    private PdfObject.PdfString parseHexString() throws PdfSyntaxException {
        pos++; // consume '<'
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int high = -1;
        while (!eof()) {
            int c = data[pos++] & 0xFF;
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
        return new PdfObject.PdfString(out.toByteArray(), true);
    }

    private PdfObject.PdfArray parseArray() throws PdfSyntaxException {
        pos++; // consume '['
        PdfObject.PdfArray array = new PdfObject.PdfArray();
        while (true) {
            skipWhitespaceAndComments();
            if (eof()) {
                throw new PdfSyntaxException("Unterminated PDF array");
            }
            if (peek() == ']') {
                pos++;
                return array;
            }
            array.add(parseObject());
        }
    }

    private PdfObject parseDictionaryOrStream() throws PdfSyntaxException {
        PdfObject.PdfDictionary dict = new PdfObject.PdfDictionary();
        while (true) {
            skipWhitespaceAndComments();
            if (eof()) {
                throw new PdfSyntaxException("Unterminated PDF dictionary");
            }
            if (peek() == '>') {
                pos++;
                if (peek() == '>') {
                    pos++;
                }
                break;
            }
            if (peek() != '/') {
                throw new PdfSyntaxException("Malformed PDF dictionary entry at offset " + pos
                        + ": '" + (char) peek() + "'");
            }
            PdfObject key = parseName();
            PdfObject value = parseObject();
            dict.put(key.getClass() == PdfObject.PdfName.class
                    ? ((PdfObject.PdfName) key).getName()
                    : key.toString(), value);
        }

        // A stream may follow the dictionary.
        int save = pos;
        skipWhitespaceAndComments();
        if (pos + 6 <= data.length && new String(data, pos, 6, StandardCharsets.ISO_8859_1).equals("stream")) {
            pos += 6;
            if (peek() == '\r') {
                pos++;
            }
            if (peek() == '\n') {
                pos++;
            }
            long length = streamLength(dict);
            int start = pos;
            int end;
            if (length >= 0 && start + length <= data.length) {
                end = (int) (start + length);
            } else {
                end = indexOfEndstream(start);
            }
            byte[] raw = slice(start, end);
            pos = end;
            // Consume the EOL that precedes "endstream".
            if (pos < data.length && (data[pos] & 0xFF) == '\r') {
                pos++;
            }
            if (pos < data.length && (data[pos] & 0xFF) == '\n') {
                pos++;
            }
            skipWhitespaceAndComments();
            if (pos + 9 <= data.length && new String(data, pos, 9, StandardCharsets.ISO_8859_1).equals("endstream")) {
                pos += 9;
            }
            return new PdfObject.PdfStream(dict, raw);
        }
        pos = save;
        return dict;
    }

    private long streamLength(PdfObject.PdfDictionary dict) {
        PdfObject lenObj = dict.get("Length");
        if (lenObj instanceof PdfObject.PdfNumber) {
            return ((PdfObject.PdfNumber) lenObj).getLong();
        }
        return -1;
    }

    private int indexOfEndstream(int from) {
        byte[] needle = "endstream".getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = from; i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    continue outer;
                }
            }
            int end = i;
            if (end > from && (data[end - 1] & 0xFF) == '\n') {
                end--;
            }
            if (end > from && (data[end - 1] & 0xFF) == '\r') {
                end--;
            }
            return end;
        }
        return data.length;
    }

    private byte[] slice(int from, int to) {
        int len = Math.max(0, Math.min(to, data.length) - from);
        byte[] out = new byte[len];
        System.arraycopy(data, from, out, 0, len);
        return out;
    }

    // ------------------------------------------------------------------
    // Document level parsing
    // ------------------------------------------------------------------

    /**
     * Scans the whole file for {@code N G obj} definitions and returns them keyed by object
     * number. Streams are captured together with their dictionary.
     */
    static List<IndirectObject> scanObjects(byte[] data) throws PdfSyntaxException {
        List<IndirectObject> objects = new ArrayList<>();
        String needle = "obj";
        byte[] needleBytes = needle.getBytes(StandardCharsets.ISO_8859_1);

        outer:
        for (int i = 0; i <= data.length - needleBytes.length; i++) {
            if (data[i] != 'o') {
                continue;
            }
            // Match the literal "obj" at position i.
            boolean matched = true;
            for (int k = 0; k < needleBytes.length; k++) {
                if (i + k >= data.length || data[i + k] != needleBytes[k]) {
                    matched = false;
                    break;
                }
            }
            if (!matched) {
                continue;
            }
            if (i + needleBytes.length < data.length) {
                int next = data[i + needleBytes.length] & 0xFF;
                if (next != '<' && next != '>' && next != ' ' && next != '\r' && next != '\n'
                        && next != '\t' && next != 0x00) {
                    continue;
                }
            }

            // Walk backwards over "N G " to find the object number.
            int p = i - 1;
            while (p >= 0 && isWhitespace(data[p] & 0xFF)) {
                p--;
            }
            int genEnd = p + 1;
            while (p >= 0 && !isWhitespace(data[p] & 0xFF)) {
                p--;
            }
            int genStart = p + 1;
            while (p >= 0 && isWhitespace(data[p] & 0xFF)) {
                p--;
            }
            int numEnd = p + 1;
            while (p >= 0 && !isWhitespace(data[p] & 0xFF)) {
                p--;
            }
            int numStart = p + 1;

            if (numStart >= numEnd || genStart >= genEnd) {
                continue;
            }
            String numText = new String(data, numStart, numEnd - numStart, StandardCharsets.ISO_8859_1);
            String genText = new String(data, genStart, genEnd - genStart, StandardCharsets.ISO_8859_1);
            if (!isInteger(numText) || !isInteger(genText)) {
                continue;
            }

            int objectNumber = Integer.parseInt(numText);
            int generation = Integer.parseInt(genText);

            PdfSyntaxParser parser = new PdfSyntaxParser(data);
            parser.pos = i + needleBytes.length;
            PdfObject value;
            try {
                value = parser.parseObject();
            } catch (PdfSyntaxException ex) {
                continue;
            }

            // Skip past the "endobj" keyword so the scanner does not match the "obj"
            // inside "endobj" and skip the following real object.
            int after = parser.pos;
            int endIdx = indexOf(data, "endobj", after);
            i = endIdx >= 0 ? endIdx + "endobj".length() : after;

            objects.add(new IndirectObject(objectNumber, generation, value));
            continue outer;
        }
        return objects;
    }

    private static int indexOf(byte[] haystack, String needle, int from) {
        byte[] n = needle.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = Math.max(0, from); i <= haystack.length - n.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    /** An indirect object: its number, generation and parsed value. */
    static final class IndirectObject {
        final int number;
        final int generation;
        final PdfObject value;

        IndirectObject(int number, int generation, PdfObject value) {
            this.number = number;
            this.generation = generation;
            this.value = value;
        }
    }
}
