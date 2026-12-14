package com.ruet.covergen.merge;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.GeneralPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

/**
 * Draws the non-text parts of a PDF page: embedded images, filled rectangles and stroked lines.
 *
 * <p>The PDF preview is an approximation, so this renderer follows the operators that carry
 * the visible structure of a report — the {@code Do} operator that paints an image, the
 * {@code re}/{@code S}/{@code f} rectangle and line operators and the {@code cm} matrix used to
 * place them.</p>
 *
 * <p>Everything is drawn into the caller's canvas, in the PDF coordinate system: the caller
 * applies the flip from the bottom-left origin to the top-left origin of the canvas.</p>
 */
final class PdfGraphicsRenderer {

    /** One image placed on the page. */
    private static final class PlacedImage {
        BufferedImage image;
        double x;
        double y;
        double width;
        double height;
    }

    /** One rectangle or line drawn on the page. */
    private static final class Shape {
        double x;
        double y;
        double width;
        double height;
        Color fillColor;
        Color strokeColor;
        boolean filled;
        double lineWidth;
    }

    private final PdfDocument document;
    private final Graphics2D g;
    private final List<PlacedImage> images = new ArrayList<>();
    private final List<Shape> shapes = new ArrayList<>();
    private final Map<String, PdfObject> xObjects = new HashMap<>();

    /** The current transformation matrix, as {@code [a b c d e f]}. */
    private double[] matrix = {1, 0, 0, 1, 0, 0};

    private double fillRed = 0;
    private double fillGreen = 0;
    private double fillBlue = 0;
    private double strokeRed = 0;
    private double strokeGreen = 0;
    private double strokeBlue = 0;
    private double lineWidth = 1;

    /** The saved graphics states, pushed by {@code q} and popped by {@code Q}. */
    private final java.util.ArrayDeque<double[]> stateStack = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Color> fillStack = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Color> strokeStack = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Double> widthStack = new java.util.ArrayDeque<>();

    PdfGraphicsRenderer(PdfDocument document, Graphics2D g) {
        this.document = document;
        this.g = g;
    }

    /**
     * Reads the graphics operators of a content stream and paints them onto the canvas.
     *
     * @param content the decoded content stream of the page
     * @param resources the resource dictionary of the page
     * @param scale the scale from PDF points to canvas pixels
     * @param pageHeight the height of the page in PDF points
     */
    void draw(byte[] content, PdfObject resources, double scale, double pageHeight) {
        PdfObject resolvedResources = document.resolve(resources);
        if (resolvedResources instanceof PdfObject.PdfDictionary) {
            PdfObject xObjectDict = ((PdfObject.PdfDictionary) resolvedResources).get("XObject");
            PdfObject resolvedXObjects = document.resolve(xObjectDict);
            if (resolvedXObjects instanceof PdfObject.PdfDictionary) {
                for (Map.Entry<String, PdfObject> entry
                        : ((PdfObject.PdfDictionary) resolvedXObjects).getEntries().entrySet()) {
                    xObjects.put(entry.getKey(), entry.getValue());
                }
            }
        }

        List<String> tokens = tokenize(content);
        List<Object> operands = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            String token = tokens.get(i);
            if (isOperator(token)) {
                applyOperator(token, operands);
                operands.clear();
                i++;
            } else {
                operands.add(parseOperand(token));
                i++;
            }
        }
        paint(scale, pageHeight);
    }

    /**
     * Decodes the content stream into operator and operand tokens.
     */
    private static List<String> tokenize(byte[] content) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inString = false;
        int depth = 0;
        for (byte raw : content) {
            char c = (char) (raw & 0xFF);
            if (inString) {
                current.append(c);
                if (c == '\\') {
                    // The escaped character is appended on the next pass.
                    current.setLength(current.length() - 1);
                    current.append('\u0000');
                    continue;
                }
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) {
                        tokens.add(current.toString());
                        current.setLength(0);
                        inString = false;
                    }
                }
                continue;
            }
            if (c == '(') {
                flush(tokens, current);
                current.setLength(0);
                current.append(c);
                inString = true;
                depth = 1;
                continue;
            }
            if (c == '%') {
                // A comment runs to the end of the line.
                flush(tokens, current);
                while (current.length() > 0) {
                    current.setLength(0);
                }
                continue;
            }
            if (Character.isWhitespace(c)) {
                flush(tokens, current);
                continue;
            }
            current.append(c);
        }
        flush(tokens, current);
        return tokens;
    }

    private static void flush(List<String> tokens, StringBuilder current) {
        if (current.length() > 0) {
            tokens.add(current.toString());
            current.setLength(0);
        }
    }

    private static boolean isOperator(String token) {
        if (token.isEmpty()) {
            return false;
        }
        // Numbers, references and names are operands, everything else is an operator.
        if (isNumber(token) || isReference(token)) {
            return false;
        }
        char c = token.charAt(0);
        if (c == '/' || c == '(' || c == '<' || c == '[' || c == '{') {
            return false;
        }
        return true;
    }

    private static boolean isNumber(String token) {
        try {
            Double.parseDouble(token);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static boolean isReference(String token) {
        return token.endsWith("R") && token.length() > 1;
    }

    private static Object parseOperand(String token) {
        if (isNumber(token)) {
            return Double.parseDouble(token);
        }
        if (token.startsWith("/")) {
            return new PdfObject.PdfName(token.substring(1));
        }
        return token;
    }

    private double number(List<Object> operands, int index) {
        if (index < 0 || index >= operands.size()) {
            return 0;
        }
        Object value = operands.get(index);
        return value instanceof Double ? (Double) value : 0;
    }

    private void applyOperator(String operator, List<Object> operands) {
        switch (operator) {
            case "q": {
                stateStack.push(matrix.clone());
                fillStack.push(new Color(clamp(fillRed), clamp(fillGreen), clamp(fillBlue)));
                strokeStack.push(new Color(clamp(strokeRed), clamp(strokeGreen), clamp(strokeBlue)));
                widthStack.push(lineWidth);
                break;
            }
            case "Q": {
                if (!stateStack.isEmpty()) {
                    matrix = stateStack.pop();
                }
                if (!fillStack.isEmpty()) {
                    Color c = fillStack.pop();
                    fillRed = c.getRed() / 255.0;
                    fillGreen = c.getGreen() / 255.0;
                    fillBlue = c.getBlue() / 255.0;
                }
                if (!strokeStack.isEmpty()) {
                    Color c = strokeStack.pop();
                    strokeRed = c.getRed() / 255.0;
                    strokeGreen = c.getGreen() / 255.0;
                    strokeBlue = c.getBlue() / 255.0;
                }
                if (!widthStack.isEmpty()) {
                    lineWidth = widthStack.pop();
                }
                break;
            }
            case "cm": {
                double[] m = new double[6];
                for (int i = 0; i < 6; i++) {
                    m[i] = number(operands, operands.size() - 6 + i);
                }
                matrix = multiply(matrix, m);
                break;
            }
            case "re": {
                double x = number(operands, operands.size() - 4);
                double y = number(operands, operands.size() - 3);
                double w = number(operands, operands.size() - 2);
                double h = number(operands, operands.size() - 1);
                Shape shape = new Shape();
                shape.x = x;
                shape.y = y;
                shape.width = w;
                shape.height = h;
                shape.fillColor = new Color(clamp(fillRed), clamp(fillGreen), clamp(fillBlue));
                shape.strokeColor = new Color(clamp(strokeRed), clamp(strokeGreen), clamp(strokeBlue));
                shape.lineWidth = lineWidth;
                shapes.add(shape);
                break;
            }
            case "m": {
                double x = number(operands, operands.size() - 2);
                double y = number(operands, operands.size() - 1);
                pendingX = x;
                pendingY = y;
                break;
            }
            case "l": {
                double x = number(operands, operands.size() - 2);
                double y = number(operands, operands.size() - 1);
                Shape shape = new Shape();
                shape.x = pendingX;
                shape.y = pendingY;
                shape.width = x - pendingX;
                shape.height = y - pendingY;
                shape.fillColor = new Color(clamp(fillRed), clamp(fillGreen), clamp(fillBlue));
                shape.strokeColor = new Color(clamp(strokeRed), clamp(strokeGreen), clamp(strokeBlue));
                shape.lineWidth = lineWidth;
                shapes.add(shape);
                pendingX = x;
                pendingY = y;
                break;
            }
            case "f":
            case "F":
            case "f*": {
                if (!shapes.isEmpty()) {
                    shapes.get(shapes.size() - 1).filled = true;
                }
                break;
            }
            case "S": {
                if (!shapes.isEmpty()) {
                    shapes.get(shapes.size() - 1).filled = false;
                }
                break;
            }
            case "w": {
                lineWidth = number(operands, operands.size() - 1);
                break;
            }
            case "rg": {
                fillRed = number(operands, operands.size() - 3);
                fillGreen = number(operands, operands.size() - 2);
                fillBlue = number(operands, operands.size() - 1);
                break;
            }
            case "g": {
                fillRed = fillGreen = fillBlue = number(operands, operands.size() - 1);
                break;
            }
            case "RG": {
                strokeRed = number(operands, operands.size() - 3);
                strokeGreen = number(operands, operands.size() - 2);
                strokeBlue = number(operands, operands.size() - 1);
                break;
            }
            case "G": {
                strokeRed = strokeGreen = strokeBlue = number(operands, operands.size() - 1);
                break;
            }
            case "k": {
                double c = number(operands, operands.size() - 4);
                double m = number(operands, operands.size() - 3);
                double y = number(operands, operands.size() - 2);
                double kk = number(operands, operands.size() - 1);
                fillRed = (1 - c) * (1 - kk);
                fillGreen = (1 - m) * (1 - kk);
                fillBlue = (1 - y) * (1 - kk);
                break;
            }
            case "K": {
                double c = number(operands, operands.size() - 4);
                double m = number(operands, operands.size() - 3);
                double y = number(operands, operands.size() - 2);
                double kk = number(operands, operands.size() - 1);
                strokeRed = (1 - c) * (1 - kk);
                strokeGreen = (1 - m) * (1 - kk);
                strokeBlue = (1 - y) * (1 - kk);
                break;
            }
            case "Do": {
                if (!operands.isEmpty() && operands.get(operands.size() - 1) instanceof PdfObject.PdfName) {
                    drawImage(((PdfObject.PdfName) operands.get(operands.size() - 1)).getName());
                }
                break;
            }
            default:
                break;
        }
    }

    private double pendingX;
    private double pendingY;

    /**
     * Multiplies two transformation matrices given as {@code [a b c d e f]}.
     */
    private static double[] multiply(double[] first, double[] second) {
        return new double[] {
                first[0] * second[0] + first[1] * second[2],
                first[0] * second[1] + first[1] * second[3],
                first[2] * second[0] + first[3] * second[2],
                first[2] * second[1] + first[3] * second[3],
                first[4] * second[0] + first[5] * second[2] + second[4],
                first[4] * second[1] + first[5] * second[3] + second[5]
        };
    }

    /**
     * Reads an image XObject and places it on the page.
     */
    private void drawImage(String name) {
        PdfObject reference = xObjects.get(name);
        PdfObject resolved = document.resolve(reference);
        if (!(resolved instanceof PdfObject.PdfStream)) {
            return;
        }
        PdfObject.PdfStream stream = (PdfObject.PdfStream) resolved;
        PdfObject.PdfDictionary dict = stream.getDictionary();
        PdfObject subtype = dict.get("Subtype");
        if (!(subtype instanceof PdfObject.PdfName)
                || !"Image".equals(((PdfObject.PdfName) subtype).getName())) {
            return;
        }
        BufferedImage image = decodeImage(stream, dict);
        if (image == null) {
            return;
        }
        double w = numberOf(dict, "Width", image.getWidth());
        double h = numberOf(dict, "Height", image.getHeight());
        double[] m = matrix;
        PlacedImage placed = new PlacedImage();
        placed.image = image;
        // The image is painted into the unit square, so the matrix gives its size and place.
        placed.x = m[4];
        placed.y = m[5];
        placed.width = Math.abs(m[0]) + Math.abs(m[1]);
        placed.height = Math.abs(m[3]) + Math.abs(m[2]);
        if (placed.width <= 0 || placed.height <= 0) {
            // A matrix without a scale keeps the image at its own size.
            placed.width = w;
            placed.height = h;
        }
        images.add(placed);
    }

    private double numberOf(PdfObject.PdfDictionary dict, String key, double fallback) {
        PdfObject value = document.resolve(dict.get(key));
        if (value instanceof PdfObject.PdfNumber) {
            return ((PdfObject.PdfNumber) value).getValue();
        }
        return fallback;
    }

    /**
     * Turns the raw image data of an XObject into a bitmap.
     *
     * <p>Flate-encoded images are decoded through the normal stream decoding; the colour space
     * is interpreted for the common cases (greyscale, RGB, indexed with a palette, and the
     * CMYK approximation).</p>
     */
    private BufferedImage decodeImage(PdfObject.PdfStream stream, PdfObject.PdfDictionary dict) {
        int width = (int) numberOf(dict, "Width", 0);
        int height = (int) numberOf(dict, "Height", 0);
        if (width <= 0 || height <= 0 || width > 4000 || height > 4000) {
            return null;
        }
        byte[] data;
        try {
            data = document.decodeStream(stream);
        } catch (RuntimeException ex) {
            return null;
        }
        // A JPEG or a PNG image is stored as a complete file and is read as it is.
        if (isJpeg(stream, data)) {
            try {
                return ImageIO.read(new ByteArrayInputStream(data));
            } catch (Exception ex) {
                return null;
            }
        }
        if (isPng(data)) {
            try {
                return ImageIO.read(new ByteArrayInputStream(data));
            } catch (Exception ex) {
                return null;
            }
        }
        int bitsPerComponent = (int) numberOf(dict, "BitsPerComponent", 8);
        boolean mask = isName(dict, "ImageMask", "true");
        int components = mask ? 1 : componentsOf(dict);
        int rowBytes = (width * components * bitsPerComponent + 7) / 8;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        byte[] palette = readPalette(dict, width, height);
        for (int row = 0; row < height; row++) {
            int offset = row * rowBytes;
            for (int col = 0; col < width; col++) {
                if (mask) {
                    int bitIndex = 7 - (col % 8);
                    int byteIndex = offset + col / 8;
                    int bit = byteIndex < data.length ? (data[byteIndex] >> bitIndex) & 1 : 0;
                    // In an image mask a set bit means "paint nothing".
                    image.setRGB(col, height - 1 - row, bit == 0 ? 0xFFFFFFFF : 0x00FFFFFF);
                    continue;
                }
                int rgb = toRgb(data, offset, col, components, bitsPerComponent, palette);
                image.setRGB(col, height - 1 - row, rgb);
            }
        }
        return image;
    }

    /**
     * Whether the image data is a PNG file, which some writers put into a PDF unchanged.
     */
    private static boolean isPng(byte[] data) {
        return data.length > 8
                && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
    }

    /**
     * Whether the image data is a JPEG file, which is stored as {@code /DCTDecode}.
     */
    private static boolean isJpeg(PdfObject.PdfStream stream, byte[] data) {
        PdfObject filter = stream.getDictionary().get("Filter");
        if (filter instanceof PdfObject.PdfName
                && "DCTDecode".equals(((PdfObject.PdfName) filter).getName())) {
            return true;
        }
        return data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
    }

    private int componentsOf(PdfObject.PdfDictionary dict) {        PdfObject colorSpace = document.resolve(dict.get("ColorSpace"));
        if (colorSpace instanceof PdfObject.PdfArray) {
            List<PdfObject> items = ((PdfObject.PdfArray) colorSpace).getItems();
            if (!items.isEmpty() && items.get(0) instanceof PdfObject.PdfName) {
                String name = ((PdfObject.PdfName) items.get(0)).getName();
                if ("DeviceRGB".equals(name) || "RGB".equals(name) || "CalRGB".equals(name)) {
                    return 3;
                }
                if ("DeviceCMYK".equals(name) || "CMYK".equals(name)) {
                    return 4;
                }
                if ("DeviceGray".equals(name) || "G".equals(name) || "CalGray".equals(name)) {
                    return 1;
                }
                if ("Indexed".equals(name) || "I".equals(name)) {
                    return 1;
                }
            }
        }
        if (isName(dict, "ImageMask", "true")) {
            return 1;
        }
        return 3;
    }

    private byte[] readPalette(PdfObject.PdfDictionary dict, int width, int height) {
        PdfObject colorSpace = document.resolve(dict.get("ColorSpace"));
        if (!(colorSpace instanceof PdfObject.PdfArray)) {
            return null;
        }
        List<PdfObject> items = ((PdfObject.PdfArray) colorSpace).getItems();
        if (items.size() < 4 || !(items.get(0) instanceof PdfObject.PdfName)
                || !"Indexed".equals(((PdfObject.PdfName) items.get(0)).getName())) {
            return null;
        }
        PdfObject lookup = document.resolve(items.get(3));
        if (!(lookup instanceof PdfObject.PdfString)) {
            return null;
        }
        return ((PdfObject.PdfString) lookup).getBytes();
    }

    private boolean isName(PdfObject.PdfDictionary dict, String key, String expected) {
        PdfObject value = document.resolve(dict.get(key));
        return value instanceof PdfObject.PdfName
                && expected.equals(((PdfObject.PdfName) value).getName());
    }

    /**
     * Reads one colour of a pixel.
     *
     * @param data the image samples
     * @param rowOffset the offset of the row in the samples
     * @param col the column of the pixel
     * @param component the number of the colour component, counted from 0
     * @param bits the number of bits of one component
     * @return the value of the component, scaled to 0..255
     */
    private int sampleAt(byte[] data, int rowOffset, int col, int component, int bits) {
        if (bits == 8) {
            int index = rowOffset + col * 3 + component;
            if (index >= data.length) {
                return 0;
            }
            return data[index] & 0xFF;
        }
        if (bits == 1) {
            int byteIndex = rowOffset + col / 8;
            if (byteIndex >= data.length) {
                return 0;
            }
            return (data[byteIndex] >> (7 - (col % 8))) & 1;
        }
        if (bits == 4) {
            int byteIndex = rowOffset + col / 2;
            if (byteIndex >= data.length) {
                return 0;
            }
            int value = data[byteIndex] & 0xFF;
            return (col % 2 == 0) ? (value >> 4) : (value & 0x0F);
        }
        return 0;
    }

    /**
     * Turns the colour samples of one pixel into a colour.
     */
    private int toRgb(byte[] data, int rowOffset, int col, int components, int bits, byte[] palette) {
        if (palette != null) {
            int index = sampleAt(data, rowOffset, col, 0, bits) * 3;
            if (index + 2 < palette.length) {
                return 0xFF000000 | ((palette[index] & 0xFF) << 16)
                        | ((palette[index + 1] & 0xFF) << 8) | (palette[index + 2] & 0xFF);
            }
            return 0xFF000000;
        }
        if (components == 1) {
            int max = (1 << bits) - 1;
            int gray = max == 0 ? 0 : sampleAt(data, rowOffset, col, 0, bits) * 255 / max;
            return 0xFF000000 | (gray << 16) | (gray << 8) | gray;
        }
        if (components == 4) {
            int c = sampleAt(data, rowOffset, col, 0, bits);
            int m = sampleAt(data, rowOffset, col, 1, bits);
            int y = sampleAt(data, rowOffset, col, 2, bits);
            int k = sampleAt(data, rowOffset, col, 3, bits);
            int r = 255 - Math.min(255, c + k);
            int gg = 255 - Math.min(255, m + k);
            int b = 255 - Math.min(255, y + k);
            return 0xFF000000 | (r << 16) | (gg << 8) | b;
        }
        int r = sampleAt(data, rowOffset, col, 0, bits);
        int gg = sampleAt(data, rowOffset, col, 1, bits);
        int b = sampleAt(data, rowOffset, col, 2, bits);
        return 0xFF000000 | (r << 16) | (gg << 8) | b;
    }

    /**
     * Paints the collected shapes and images onto the canvas.
     */
    private void paint(double scale, double pageHeight) {
        for (PlacedImage placed : images) {
            int x = (int) Math.round(placed.x * scale);
            int y = (int) Math.round((pageHeight - placed.y - placed.height) * scale);
            int w = Math.max(1, (int) Math.round(placed.width * scale));
            int h = Math.max(1, (int) Math.round(placed.height * scale));
            g.drawImage(placed.image, x, y, w, h, null);
        }
        for (Shape shape : shapes) {
            if (shape.width == 0 && shape.height == 0) {
                continue;
            }
            int x = (int) Math.round(shape.x * scale);
            int y = (int) Math.round((pageHeight - shape.y - shape.height) * scale);
            int w = Math.max(1, (int) Math.round(Math.abs(shape.width) * scale));
            int h = Math.max(1, (int) Math.round(Math.abs(shape.height) * scale));
            if (shape.filled) {
                g.setColor(shape.fillColor);
                g.fillRect(x, y, w, h);
            } else {
                g.setColor(shape.strokeColor);
                int stroke = Math.max(1, (int) Math.round(Math.abs(shape.lineWidth) * scale));
                g.setStroke(new java.awt.BasicStroke(stroke));
                g.drawRect(x, y, w, h);
            }
        }
    }

    private static int clamp(double value) {
        int v = (int) Math.round(value * 255);
        return Math.max(0, Math.min(255, v));
    }
}
