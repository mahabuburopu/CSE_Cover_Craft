package com.ruet.covergen.merge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Decodes the text of a PDF page into readable Unicode.
 *
 * <p>PDF text can be encoded in several ways, and a preview is only useful if all of them are
 * handled:</p>
 * <ul>
 *   <li><b>Simple fonts</b> with a standard encoding: the byte is the character code.</li>
 *   <li><b>Simple fonts</b> with a custom {@code /Differences} encoding: the byte is looked up
 *       in the glyph list of the font.</li>
 *   <li><b>Composite (Type0) fonts</b> with {@code /Identity-H}: every character is a two-byte
 *       code, so the bytes must be read in pairs.</li>
 *   <li><b>Any font</b> that carries a {@code /ToUnicode} CMap: the code is looked up in that
 *       map, which is the only reliable source of the real characters.</li>
 * </ul>
 *
 * <p>Without this, a scanned or Word-generated report shows garbage such as
 * {@code 0 g□G} instead of its text.</p>
 */
final class PdfFontDecoder {

    /** How the character codes of a font map to text. */
    enum Kind {
        /** One byte per character, standard encoding. */
        SIMPLE,
        /** One byte per character, custom /Differences encoding. */
        DIFFERENCES,
        /** Two bytes per character (Identity-H and friends). */
        TWO_BYTE
    }

    /** Everything needed to turn character codes into text. */
    static final class Font {
        final Kind kind;
        /** Maps a character code to the glyph name, for /Differences fonts. */
        private final Map<Integer, String> differences;
        /** Maps a character code to the Unicode text, for fonts with a /ToUnicode CMap. */
        private final Map<Integer, String> toUnicode;
        /** The base font name, used to pick a sensible fallback glyph. */
        final String baseFont;
        /** Whether the two-byte code is the Unicode code point itself. */
        final boolean unicodeCMap;

        Font(Kind kind, Map<Integer, String> differences, Map<Integer, String> toUnicode,
             String baseFont, boolean unicodeCMap) {
            this.kind = kind;
            this.differences = differences;
            this.toUnicode = toUnicode;
            this.baseFont = baseFont;
            this.unicodeCMap = unicodeCMap;
        }

        /**
         * The number of entries in the /ToUnicode map, used by the tests.
         */
        int toUnicodeSize() {
            return toUnicode == null ? 0 : toUnicode.size();
        }

        /**
         * Decodes one character code into text.
         */
        String decode(int code) {
            if (toUnicode != null) {
                String mapped = toUnicode.get(code);
                if (mapped != null) {
                    return mapped;
                }
            }
            switch (kind) {
                case TWO_BYTE:
                    if (unicodeCMap) {
                        // The code is the Unicode code point.
                        return String.valueOf((char) code);
                    }
                    // Without a usable ToUnicode map the code cannot be read; the replacement
                    // character is the honest answer.
                    return "�";
                case DIFFERENCES: {
                    String glyph = differences.get(code);
                    if (glyph != null) {
                        String text = glyphToText(glyph);
                        if (text != null) {
                            return text;
                        }
                    }
                    return String.valueOf((char) code);
                }
                case SIMPLE:
                default:
                    return String.valueOf((char) code);
            }
        }

        /**
         * Whether this font can be decoded at all.
         *
         * <p>A two-byte font without a {@code /ToUnicode} map carries codes that cannot be
         * turned back into characters, so the preview cannot show its text.</p>
         */
        boolean isDecodable() {
            if (kind != Kind.TWO_BYTE) {
                return true;
            }
            if (unicodeCMap) {
                return true;
            }
            return toUnicode != null && !toUnicode.isEmpty();
        }
    }

    private PdfFontDecoder() {
    }

    /**
     * Converts a PDF glyph name into the character it stands for.
     *
     * <p>Handles the {@code uniXXXX} and {@code uXXXX[XX]} forms, the {@code /name} form and
     * the common Latin glyph names.</p>
     */
    static String glyphToText(String glyph) {
        if (glyph == null || glyph.isEmpty()) {
            return null;
        }
        String name = glyph.startsWith("/") ? glyph.substring(1) : glyph;

        if (name.startsWith("uni") && name.length() >= 7) {
            StringBuilder sb = new StringBuilder();
            for (int i = 3; i + 3 < name.length() + 1 && i + 4 <= name.length(); i += 4) {
                int code = hex(name.substring(i, i + 4));
                if (code < 0) {
                    return null;
                }
                sb.append((char) code);
            }
            return sb.length() > 0 ? sb.toString() : null;
        }
        if (name.startsWith("u") && name.length() >= 5 && name.length() <= 7) {
            int code = hex(name.substring(1));
            return code >= 0 ? String.valueOf((char) code) : null;
        }
        if (name.length() == 1) {
            return name;
        }
        String standard = STANDARD_GLYPHS.get(name);
        return standard;
    }

    private static int hex(String text) {
        int value = 0;
        for (int i = 0; i < text.length(); i++) {
            int digit = Character.digit(text.charAt(i), 16);
            if (digit < 0) {
                return -1;
            }
            value = value * 16 + digit;
        }
        return value;
    }

    /**
     * The glyph names that appear often enough in report documents to be worth naming.
     */
    private static final Map<String, String> STANDARD_GLYPHS = new HashMap<>();

    static {
        STANDARD_GLYPHS.put("space", " ");
        STANDARD_GLYPHS.put("hyphen", "-");
        STANDARD_GLYPHS.put("period", ".");
        STANDARD_GLYPHS.put("comma", ",");
        STANDARD_GLYPHS.put("colon", ":");
        STANDARD_GLYPHS.put("semicolon", ";");
        STANDARD_GLYPHS.put("exclam", "!");
        STANDARD_GLYPHS.put("question", "?");
        STANDARD_GLYPHS.put("quotesingle", "'");
        STANDARD_GLYPHS.put("quotedbl", "\"");
        STANDARD_GLYPHS.put("parenleft", "(");
        STANDARD_GLYPHS.put("parenright", ")");
        STANDARD_GLYPHS.put("bracketleft", "[");
        STANDARD_GLYPHS.put("bracketright", "]");
        STANDARD_GLYPHS.put("slash", "/");
        STANDARD_GLYPHS.put("backslash", "\\");
        STANDARD_GLYPHS.put("plus", "+");
        STANDARD_GLYPHS.put("equal", "=");
        STANDARD_GLYPHS.put("less", "<");
        STANDARD_GLYPHS.put("greater", ">");
        STANDARD_GLYPHS.put("asterisk", "*");
        STANDARD_GLYPHS.put("at", "@");
        STANDARD_GLYPHS.put("numbersign", "#");
        STANDARD_GLYPHS.put("dollar", "$");
        STANDARD_GLYPHS.put("percent", "%");
        STANDARD_GLYPHS.put("ampersand", "&");
        STANDARD_GLYPHS.put("underscore", "_");
        STANDARD_GLYPHS.put("quoteright", "’");
        STANDARD_GLYPHS.put("quoteleft", "‘");
        STANDARD_GLYPHS.put("quotedblleft", "“");
        STANDARD_GLYPHS.put("quotedblright", "”");
        STANDARD_GLYPHS.put("endash", "–");
        STANDARD_GLYPHS.put("emdash", "—");
        STANDARD_GLYPHS.put("bullet", "•");
        STANDARD_GLYPHS.put("degree", "°");
        STANDARD_GLYPHS.put("minus", "−");
        STANDARD_GLYPHS.put("multiply", "×");
        STANDARD_GLYPHS.put("divide", "÷");
        STANDARD_GLYPHS.put("zero", "0");
        STANDARD_GLYPHS.put("one", "1");
        STANDARD_GLYPHS.put("two", "2");
        STANDARD_GLYPHS.put("three", "3");
        STANDARD_GLYPHS.put("four", "4");
        STANDARD_GLYPHS.put("five", "5");
        STANDARD_GLYPHS.put("six", "6");
        STANDARD_GLYPHS.put("seven", "7");
        STANDARD_GLYPHS.put("eight", "8");
        STANDARD_GLYPHS.put("nine", "9");
        for (char c = 'A'; c <= 'Z'; c++) {
            STANDARD_GLYPHS.put(String.valueOf(c), String.valueOf(c));
        }
        for (char c = 'a'; c <= 'z'; c++) {
            STANDARD_GLYPHS.put(String.valueOf(c), String.valueOf(c));
        }
    }

    /**
     * Parses a {@code /ToUnicode} CMap into a code-to-text table.
     *
     * <p>Both the {@code beginbfchar} and the {@code beginbfrange} forms are supported.</p>
     */
    static Map<Integer, String> parseToUnicode(byte[] cmapBytes) {
        Map<Integer, String> map = new HashMap<>();
        if (cmapBytes == null) {
            return map;
        }
        String cmap = new String(cmapBytes, java.nio.charset.StandardCharsets.ISO_8859_1);

        // beginbfchar: <src> <dst> pairs.
        java.util.regex.Matcher charMatcher = java.util.regex.Pattern
                .compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
                .matcher(section(cmap, "beginbfchar", "endbfchar"));
        while (charMatcher.find()) {
            int code = hex(charMatcher.group(1));
            String text = utf16Of(charMatcher.group(2));
            if (code >= 0 && text != null) {
                map.put(code, text);
            }
        }

        // beginbfrange: <lo> <hi> <dst> or <lo> <hi> [<d1> <d2> ...].
        java.util.regex.Matcher rangeMatcher = java.util.regex.Pattern
                .compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(?:<([0-9A-Fa-f]+)>|\\[(.*?)\\])",
                        java.util.regex.Pattern.DOTALL)
                .matcher(section(cmap, "beginbfrange", "endbfrange"));
        while (rangeMatcher.find()) {
            int low = hex(rangeMatcher.group(1));
            int high = hex(rangeMatcher.group(2));
            if (low < 0 || high < 0 || high < low) {
                continue;
            }
            if (rangeMatcher.group(3) != null) {
                String base = rangeMatcher.group(3);
                int baseValue = hex(base);
                if (baseValue < 0) {
                    continue;
                }
                for (int code = low; code <= high && code - low < 65536; code++) {
                    int shifted = baseValue + (code - low);
                    map.put(code, utf16Value(shifted));
                }
            } else if (rangeMatcher.group(4) != null) {
                java.util.regex.Matcher itemMatcher = java.util.regex.Pattern
                        .compile("<([0-9A-Fa-f]+)>")
                        .matcher(rangeMatcher.group(4));
                int code = low;
                while (itemMatcher.find() && code <= high) {
                    String text = utf16Of(itemMatcher.group(1));
                    if (text != null) {
                        map.put(code, text);
                    }
                    code++;
                }
            }
        }
        return map;
    }

    /** Returns the text between two CMap section markers. */
    private static String section(String cmap, String begin, String end) {
        int start = cmap.indexOf(begin);
        if (start < 0) {
            return "";
        }
        start += begin.length();
        int stop = cmap.indexOf(end, start);
        return stop < 0 ? cmap.substring(start) : cmap.substring(start, stop);
    }

    /**
     * Converts a hex string of UTF-16 code units into text.
     */
    private static String utf16Of(String hexText) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 3 < hexText.length() + 1 && i + 4 <= hexText.length(); i += 4) {
            int unit = hex(hexText.substring(i, i + 4));
            if (unit < 0) {
                return null;
            }
            sb.append((char) unit);
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    /**
     * Converts a single UTF-16 code unit into text.
     */
    private static String utf16Value(int unit) {
        return String.valueOf((char) unit);
    }

    /**
     * Reads the {@code /Differences} array of a simple font into a code-to-glyph map.
     */
    static Map<Integer, String> parseDifferences(List<PdfObject> differences) {
        Map<Integer, String> map = new HashMap<>();
        int code = 0;
        for (PdfObject item : differences) {
            if (item instanceof PdfObject.PdfNumber) {
                code = (int) ((PdfObject.PdfNumber) item).getLong();
            } else if (item instanceof PdfObject.PdfName) {
                map.put(code, ((PdfObject.PdfName) item).getName());
                code++;
            }
        }
        return map;
    }

    /**
     * Builds the font description of every font in a page's resource dictionary.
     */
    static Map<String, Font> readFonts(PdfDocument document, PdfObject resources) {
        Map<String, Font> fonts = new HashMap<>();
        PdfObject resolved = document.resolve(resources);
        if (!(resolved instanceof PdfObject.PdfDictionary)) {
            return fonts;
        }
        PdfObject fontDict = document.resolve(((PdfObject.PdfDictionary) resolved).get("Font"));
        if (!(fontDict instanceof PdfObject.PdfDictionary)) {
            return fonts;
        }
        for (Map.Entry<String, PdfObject> entry : ((PdfObject.PdfDictionary) fontDict).getEntries().entrySet()) {
            PdfObject fontObject = document.resolve(entry.getValue());
            if (fontObject instanceof PdfObject.PdfDictionary) {
                fonts.put(entry.getKey(), describe(document, (PdfObject.PdfDictionary) fontObject));
            }
        }
        return fonts;
    }

    private static Font describe(PdfDocument document, PdfObject.PdfDictionary font) {
        String baseFont = "";
        PdfObject base = font.get("BaseFont");
        if (base instanceof PdfObject.PdfName) {
            baseFont = ((PdfObject.PdfName) base).getName();
        }

        Kind kind = Kind.SIMPLE;
        Map<Integer, String> differences = new HashMap<>();
        boolean unicodeCMap = false;

        PdfObject subtype = font.get("Subtype");
        String subtypeName = subtype instanceof PdfObject.PdfName ? ((PdfObject.PdfName) subtype).getName() : "";

        if ("Type0".equals(subtypeName)) {
            kind = Kind.TWO_BYTE;
            PdfObject encoding = document.resolve(font.get("Encoding"));
            if (encoding instanceof PdfObject.PdfName) {
                String name = ((PdfObject.PdfName) encoding).getName();
                if (name.startsWith("Uni")) {
                    // A predefined CMap such as UniGB-UCS2-H: the two-byte code is the
                    // Unicode code point itself, so it can be read without a ToUnicode map.
                    unicodeCMap = true;
                } else if (!"Identity-H".equals(name) && !"Identity-V".equals(name)) {
                    // Any other predefined CMap still uses two-byte codes.
                    kind = Kind.TWO_BYTE;
                }
            }
        } else {
            PdfObject encoding = document.resolve(font.get("Encoding"));
            if (encoding instanceof PdfObject.PdfDictionary) {
                PdfObject differencesObject = ((PdfObject.PdfDictionary) encoding).get("Differences");
                PdfObject resolved = document.resolve(differencesObject);
                if (resolved instanceof PdfObject.PdfArray) {
                    kind = Kind.DIFFERENCES;
                    differences = parseDifferences(((PdfObject.PdfArray) resolved).getItems());
                }
            }
        }

        Map<Integer, String> toUnicode = new HashMap<>();
        PdfObject toUnicodeObject = font.get("ToUnicode");
        PdfObject resolvedToUnicode = document.resolve(toUnicodeObject);
        if (resolvedToUnicode instanceof PdfObject.PdfStream) {
            byte[] bytes = document.decodeStream((PdfObject.PdfStream) resolvedToUnicode);
            toUnicode = parseToUnicode(bytes);
        }

        return new Font(kind, differences, toUnicode, baseFont, unicodeCMap);
    }
}
