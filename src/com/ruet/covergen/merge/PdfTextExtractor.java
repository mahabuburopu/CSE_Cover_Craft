package com.ruet.covergen.merge;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Extracts the visible text of a PDF content stream, decoding it with the fonts the page
 * actually uses.
 *
 * <p>The extractor follows the operators that matter for a preview: {@code BT}/{@code ET} text
 * objects, {@code Tj}, {@code TJ}, {@code '}, {@code "}, the {@code Td}/{@code TD}/{@code Tm}
 * positioning operators, {@code T*}/{@code TL} line advances and {@code Tf} font selection.</p>
 *
 * <p>The character codes are decoded through the page's fonts, so a report that uses a
 * two-byte CID font shows its real text instead of garbage.</p>
 */
final class PdfTextExtractor {

    /** One piece of positioned text. */
    static final class Positioned {
        final String text;
        final double x;
        final double y;
        final double size;
        /** The fill colour of the text, or {@code null} when the colour is not known. */
        final java.awt.Color color;

        Positioned(String text, double x, double y, double size) {
            this(text, x, y, size, null);
        }

        Positioned(String text, double x, double y, double size, java.awt.Color color) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.size = size;
            this.color = color;
        }
    }

    private PdfTextExtractor() {
    }

    /**
     * Extracts the visible text of a content stream, one entry per visual line.
     *
     * @param content the decoded content stream of the page
     * @param fonts the fonts of the page, keyed by their resource name
     */
    static List<String> extract(byte[] content, Map<String, PdfFontDecoder.Font> fonts) {
        return groupIntoLines(extractPositioned(content, fonts));
    }

    /**
     * Groups positioned text into visual lines, sorted from the top of the page downwards.
     */
    static List<String> groupIntoLines(List<Positioned> pieces) {
        List<Positioned> sorted = new ArrayList<>(pieces);
        // In PDF space y grows upwards, so the highest y is the topmost line.
        sorted.sort((a, b) -> {
            int byY = Double.compare(b.y, a.y);
            return byY != 0 ? byY : Double.compare(a.x, b.x);
        });

        List<String> lines = new ArrayList<>();
        double currentY = Double.NaN;
        StringBuilder current = new StringBuilder();
        double lastX = Double.NaN;

        for (Positioned piece : sorted) {
            if (piece.text.isEmpty()) {
                continue;
            }
            if (Double.isNaN(currentY)) {
                currentY = piece.y;
            } else if (Math.abs(piece.y - currentY) > 2.5) {
                flush(lines, current);
                currentY = piece.y;
                lastX = Double.NaN;
            }
            if (!Double.isNaN(lastX) && piece.x > lastX + 1.5) {
                current.append(' ');
            }
            current.append(piece.text);
            lastX = piece.x;
        }
        flush(lines, current);
        return lines;
    }

    private static void flush(List<String> lines, StringBuilder current) {
        String text = current.toString().trim();
        current.setLength(0);
        if (!text.isEmpty()) {
            lines.add(text);
        }
    }

    /**
     * Extracts the positioned text of a content stream.
     */
    static List<Positioned> extractPositioned(byte[] content, Map<String, PdfFontDecoder.Font> fonts) {
        List<Positioned> pieces = new ArrayList<>();
        if (content == null || content.length == 0) {
            return pieces;
        }
        String source = new String(content, StandardCharsets.ISO_8859_1);

        PdfFontDecoder.Font font = null;
        double fontSize = 12;
        double textX = 0;
        double textY = 0;
        double lineX = 0;
        double lineY = 0;
        double leading = 0;
        // The fill colour of the text, kept so the preview can draw it in the right colour.
        java.awt.Color textColor = java.awt.Color.BLACK;

        // The operand buffer of the operator that is being read.
        StringBuilder operands = new StringBuilder();
        // The bytes of the text string that is being read.
        java.io.ByteArrayOutputStream stringBuffer = new java.io.ByteArrayOutputStream();
        boolean inString = false;
        boolean hexString = false;

        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);

            if (inString) {
                if (hexString) {
                    if (c == '>') {
                        hexString = false;
                        inString = false;
                        operands.append(decodeBytes(stringBuffer.toByteArray(), true, font));
                        stringBuffer.reset();
                    } else {
                        stringBuffer.write(c);
                    }
                    i++;
                    continue;
                }
                if (c == '\\') {
                    // The escaped character is written to the buffer as it is.
                    if (i + 1 < n) {
                        stringBuffer.write(unescapeChar(source.charAt(i + 1)));
                    }
                    i += 2;
                    continue;
                }
                if (c == ')') {
                    inString = false;
                    operands.append(decodeBytes(stringBuffer.toByteArray(), false, font));
                    stringBuffer.reset();
                    i++;
                    continue;
                }
                stringBuffer.write(c);
                i++;
                continue;
            }

            if (c == '(') {
                inString = true;
                hexString = false;
                i++;
                continue;
            }
            if (c == '<' && i + 1 < n && source.charAt(i + 1) != '<') {
                inString = true;
                hexString = true;
                i++;
                continue;
            }
            if (c == '<' && i + 1 < n && source.charAt(i + 1) == '<') {
                i += 2;
                continue;
            }
            if (c == '>' && i + 1 < n && source.charAt(i + 1) == '>') {
                i += 2;
                continue;
            }
            if (c == '[' || c == ']') {
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }

            int start = i;
            while (i < n && !Character.isWhitespace(source.charAt(i)) && !isOperatorDelimiter(source.charAt(i))) {
                i++;
            }
            if (i == start) {
                i++;
                continue;
            }
            String token = source.substring(start, i);

            switch (token) {
                case "Tj":
                case "TJ":
                case "'":
                case "\"": {
                    if ("'".equals(token) || "\"".equals(token)) {
                        textY -= leading;
                    }
                    String text = operands.toString();
                    operands.setLength(0);
                    if (!text.isEmpty()) {
                        pieces.add(new Positioned(text, textX, textY, fontSize, textColor));
                    }
                    break;
                }
                case "Td":
                case "TD": {
                    // The operands are "tx ty": the translation in x, then in y.
                    double dx = secondLastNumber(operands);
                    double dy = lastNumber(operands);
                    operands.setLength(0);
                    lineX += dx;
                    lineY += dy;
                    textX = lineX;
                    textY = lineY;
                    if ("TD".equals(token)) {
                        leading = -dy;
                    }
                    break;
                }
                case "Tm": {
                    // The operands are "a b c d e f"; e is x and f is y.
                    double x = secondLastNumber(operands);
                    double y = lastNumber(operands);
                    operands.setLength(0);
                    lineX = x;
                    lineY = y;
                    textX = x;
                    textY = y;
                    break;
                }
                case "TL": {
                    leading = lastNumber(operands);
                    operands.setLength(0);
                    break;
                }
                case "T*": {
                    textY -= leading;
                    operands.setLength(0);
                    break;
                }
                case "Tf": {
                    String name = lastName(operands);
                    fontSize = lastNumber(operands);
                    operands.setLength(0);
                    if (name != null && fonts != null) {
                        PdfFontDecoder.Font selected = fonts.get(name);
                        if (selected != null) {
                            font = selected;
                        }
                    }
                    break;
                }
                case "BT":
                    operands.setLength(0);
                    textX = 0;
                    textY = 0;
                    lineX = 0;
                    lineY = 0;
                    break;
                case "ET":
                    operands.setLength(0);
                    break;
                case "rg": {
                    // The fill colour of the following text.
                    textColor = new java.awt.Color(clamp(lastNumberOf(operands, 3)),
                            clamp(lastNumberOf(operands, 2)), clamp(lastNumberOf(operands, 1)));
                    operands.setLength(0);
                    break;
                }
                case "g": {
                    int gray = clamp(lastNumberOf(operands, 1));
                    textColor = new java.awt.Color(gray, gray, gray);
                    operands.setLength(0);
                    break;
                }
                case "sc":
                case "scn": {
                    int gray = clamp(lastNumberOf(operands, 1));
                    if (operands.toString().trim().split("\\s+").length >= 3) {
                        textColor = new java.awt.Color(clamp(lastNumberOf(operands, 3)),
                                clamp(lastNumberOf(operands, 2)), clamp(lastNumberOf(operands, 1)));
                    } else {
                        textColor = new java.awt.Color(gray, gray, gray);
                    }
                    operands.setLength(0);
                    break;
                }
                case "q":
                case "Q":
                case "cm":
                case "RG":
                case "gs":
                case "re":
                case "f":
                case "S":
                case "s":
                case "w":
                case "m":
                case "l":
                case "c":
                case "v":
                case "y":
                case "h":
                case "n":
                case "W":
                case "W*":
                case "BI":
                case "EI":
                case "Do":
                case "BX":
                case "EX":
                    operands.setLength(0);
                    break;
                default:
                    operands.append(token).append(' ');
                    break;
            }
        }
        return pieces;
    }

    /**
     * Reads the n-th of the last numbers of an operand buffer, counting from the end.
     */
    private static double lastNumberOf(CharSequence operands, int fromEnd) {
        String[] parts = operands.toString().trim().split("\\s+");
        int index = parts.length - fromEnd;
        if (index < 0 || index >= parts.length) {
            return 0;
        }
        try {
            return Double.parseDouble(parts[index]);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * Turns a colour channel from the 0..1 range of a PDF into a 0..255 value.
     */
    private static int clamp(double value) {
        int v = (int) Math.round(value * 255);
        return Math.max(0, Math.min(255, v));
    }

    /**
     * Writes the byte of an escaped character of a literal string.
     */
    private static int unescapeChar(char escaped) {
        switch (escaped) {
            case 'n': return '\n';
            case 'r': return '\r';
            case 't': return '\t';
            case 'b': return '\b';
            case 'f': return '\f';
            case '(': return '(';
            case ')': return ')';
            case '\\': return '\\';
            default:
                return escaped;
        }
    }

    /**
     * Decodes the bytes of a text string into characters using the current font.
     */
    private static String decodeBytes(byte[] bytes, boolean hex, PdfFontDecoder.Font font) {
        byte[] raw = hex ? hexToBytes(bytes) : bytes;
        if (raw.length == 0) {
            return "";
        }
        if (font == null) {
            return new String(raw, StandardCharsets.ISO_8859_1);
        }
        StringBuilder sb = new StringBuilder();
        if (font.kind == PdfFontDecoder.Kind.TWO_BYTE) {
            for (int i = 0; i + 1 < raw.length; i += 2) {
                int code = ((raw[i] & 0xFF) << 8) | (raw[i + 1] & 0xFF);
                sb.append(font.decode(code));
            }
            if (raw.length % 2 == 1) {
                sb.append(font.decode(raw[raw.length - 1] & 0xFF));
            }
        } else {
            for (byte b : raw) {
                sb.append(font.decode(b & 0xFF));
            }
        }
        return sb.toString();
    }

    private static byte[] hexToBytes(byte[] hexChars) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int high = -1;
        for (byte b : hexChars) {
            int c = b & 0xFF;
            int value = Character.digit((char) c, 16);
            if (value < 0) {
                continue;
            }
            if (high < 0) {
                high = value;
            } else {
                out.write((high << 4) | value);
                high = -1;
            }
        }
        if (high >= 0) {
            out.write(high << 4);
        }
        return out.toByteArray();
    }

    private static boolean isOperatorDelimiter(char c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}';
    }

    private static double lastNumber(StringBuilder operands) {
        String[] parts = operands.toString().trim().split("[\\s]+");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (parts[i].isEmpty()) {
                continue;
            }
            try {
                return Double.parseDouble(parts[i]);
            } catch (NumberFormatException ignored) {
                // Keep looking backwards.
            }
        }
        return 0;
    }

    private static double secondLastNumber(StringBuilder operands) {
        String[] parts = operands.toString().trim().split("[\\s]+");
        int seen = 0;
        for (int i = parts.length - 1; i >= 0; i--) {
            if (parts[i].isEmpty()) {
                continue;
            }
            seen++;
            if (seen == 2) {
                try {
                    return Double.parseDouble(parts[i]);
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /**
     * Reads the last name operand, for example {@code /F1}.
     */
    private static String lastName(StringBuilder operands) {
        String[] parts = operands.toString().trim().split("[\\s]+");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (parts[i].isEmpty()) {
                continue;
            }
            if (parts[i].startsWith("/")) {
                return parts[i].substring(1);
            }
        }
        return null;
    }
}
