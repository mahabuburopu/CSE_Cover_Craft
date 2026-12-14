package com.ruet.covergen.merge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal in-memory model of the PDF object types the merger has to understand.
 *
 * <p>Only the subset needed for page-tree manipulation is modelled: dictionaries, arrays,
 * names, numbers, strings, booleans, references and raw streams. Everything else is kept as
 * a {@link PdfName} of {@code null} so unknown constructs survive a merge untouched.</p>
 */
public abstract class PdfObject {

    /** A PDF name such as {@code /Type}. */
    public static final class PdfName extends PdfObject {
        private final String name;

        public PdfName(String name) {
            this.name = name.startsWith("/") ? name.substring(1) : name;
        }

        public String getName() {
            return name;
        }

        @Override
        public String toString() {
            return "/" + name;
        }
    }

    /** A PDF number (integer or real). */
    public static final class PdfNumber extends PdfObject {
        private final double value;
        private final boolean integral;

        public PdfNumber(double value, boolean integral) {
            this.value = value;
            this.integral = integral;
        }

        public static PdfNumber ofInt(long value) {
            return new PdfNumber(value, true);
        }

        public static PdfNumber ofReal(double value) {
            return new PdfNumber(value, false);
        }

        public double getValue() {
            return value;
        }

        public boolean isIntegral() {
            return integral;
        }

        public long getLong() {
            return (long) value;
        }

        @Override
        public String toString() {
            return integral ? Long.toString((long) value) : formatReal(value);
        }

        private static String formatReal(double v) {
            if (v == Math.rint(v) && Math.abs(v) < 1e15) {
                return Long.toString((long) v);
            }
            String s = Double.toString(v);
            return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
        }
    }

    /** A PDF string literal ({@code (...)}) or hexadecimal string ({@code <...>}). */
    public static final class PdfString extends PdfObject {
        private final byte[] bytes;
        private final boolean hexadecimal;

        public PdfString(byte[] bytes, boolean hexadecimal) {
            this.bytes = bytes;
            this.hexadecimal = hexadecimal;
        }

        public byte[] getBytes() {
            return bytes;
        }

        public boolean isHexadecimal() {
            return hexadecimal;
        }
    }

    /** A PDF boolean. */
    public static final class PdfBoolean extends PdfObject {
        private final boolean value;

        public PdfBoolean(boolean value) {
            this.value = value;
        }

        public boolean getValue() {
            return value;
        }
    }

    /** An indirect reference such as {@code 12 0 R}. */
    public static final class PdfReference extends PdfObject {
        private final int objectNumber;
        private final int generation;

        public PdfReference(int objectNumber, int generation) {
            this.objectNumber = objectNumber;
            this.generation = generation;
        }

        public int getObjectNumber() {
            return objectNumber;
        }

        public int getGeneration() {
            return generation;
        }

        @Override
        public String toString() {
            return objectNumber + " " + generation + " R";
        }
    }

    /** The PDF null object. */
    public static final class PdfNull extends PdfObject {
        @Override
        public String toString() {
            return "null";
        }
    }

    /** A PDF dictionary. */
    public static final class PdfDictionary extends PdfObject {
        private final Map<String, PdfObject> entries = new LinkedHashMap<>();

        public PdfObject get(String key) {
            return entries.get(key);
        }

        public void put(String key, PdfObject value) {
            entries.put(key, value);
        }

        public Map<String, PdfObject> getEntries() {
            return entries;
        }

        public boolean has(String key) {
            return entries.containsKey(key);
        }
    }

    /** A PDF array. */
    public static final class PdfArray extends PdfObject {
        private final List<PdfObject> items = new ArrayList<>();

        public List<PdfObject> getItems() {
            return items;
        }

        public void add(PdfObject item) {
            items.add(item);
        }
    }

    /** A PDF stream: a dictionary plus raw (still encoded) stream bytes. */
    public static final class PdfStream extends PdfObject {
        private final PdfDictionary dictionary;
        private final byte[] rawData;

        public PdfStream(PdfDictionary dictionary, byte[] rawData) {
            this.dictionary = dictionary;
            this.rawData = rawData;
        }

        public PdfDictionary getDictionary() {
            return dictionary;
        }

        public byte[] getRawData() {
            return rawData;
        }
    }
}
