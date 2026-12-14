package com.ruet.covergen.merge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The entry point of the report attachment feature.
 *
 * <p>A student who already finished the report in a Word or PDF file picks that file in the
 * application. The cover page is then generated in front of the report and the combined
 * document is saved under the name of the original report.</p>
 *
 * <p>More than one file can be attached. They are merged in the order they were attached: the
 * cover page comes first, then the first attached file, then the second one, and so on.</p>
 */
public final class ReportAttachment {

    /** The kind of report file that was attached. */
    public enum Kind {
        /** A Word document (.docx). */
        DOCX,
        /** A PDF document (.pdf). */
        PDF
    }

    /** Everything the UI needs to know about the attached report. */
    public static final class Attachment {
        private final Path path;
        private final Kind kind;
        private final String fileName;
        private final int pageCount;

        Attachment(Path path, Kind kind, String fileName, int pageCount) {
            this.path = path;
            this.kind = kind;
            this.fileName = fileName;
            this.pageCount = pageCount;
        }

        /** The path of the attached report. */
        public Path getPath() {
            return path;
        }

        /** Whether the attached report is a Word or a PDF file. */
        public Kind getKind() {
            return kind;
        }

        /** The file name of the attached report. */
        public String getFileName() {
            return fileName;
        }

        /** The full address of the attached report, shown to the user in the file list. */
        public String getFileAddress() {
            return path.toAbsolutePath().toString();
        }

        /** The number of pages of the report. */
        public int getPageCount() {
            return pageCount;
        }

        /** The file name the merged document must be saved under. */
        public String getMergedFileName() {
            return fileName;
        }
    }

    /**
     * The reports the user attached, in the order they were attached.
     */
    public static final class Attachments {
        private final List<Attachment> items;

        Attachments(List<Attachment> items) {
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
        }

        /** The attached reports, in the order they were attached. */
        public List<Attachment> getItems() {
            return items;
        }

        /** How many reports are attached. */
        public int size() {
            return items.size();
        }

        /** Whether no report is attached. */
        public boolean isEmpty() {
            return items.isEmpty();
        }

        /** The kind of the attached reports, which must all be the same. */
        public Kind getKind() {
            return items.isEmpty() ? null : items.get(0).getKind();
        }

        /** The file name the merged document must be saved under. */
        public String getMergedFileName() {
            return items.isEmpty() ? "" : items.get(0).getMergedFileName();
        }

        /** The total number of pages of all the attached reports. */
        public int getPageCount() {
            int total = 0;
            for (Attachment item : items) {
                total += item.getPageCount();
            }
            return total;
        }
    }

    private ReportAttachment() {
    }

    /**
     * Detects whether a file is a Word or a PDF report.
     *
     * @return the kind of the report, or {@code null} when the file is not supported
     */
    public static Kind detectKind(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return null;
        }
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".docx")) {
            return Kind.DOCX;
        }
        if (name.endsWith(".pdf")) {
            return Kind.PDF;
        }
        // Fall back to the file signature so a mislabelled file still works.
        try {
            byte[] header = readHeader(path);
            if (header.length >= 4 && header[0] == '%' && header[1] == 'P' && header[2] == 'D' && header[3] == 'F') {
                return Kind.PDF;
            }
            if (header.length >= 2 && header[0] == 'P' && header[1] == 'K') {
                return Kind.DOCX;
            }
        } catch (IOException ignored) {
            // Fall through.
        }
        return null;
    }

    private static byte[] readHeader(Path path) throws IOException {
        try (java.io.InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[8];
            int read = in.readNBytes(buffer, 0, buffer.length);
            if (read <= 0) {
                return new byte[0];
            }
            byte[] out = new byte[read];
            System.arraycopy(buffer, 0, out, 0, read);
            return out;
        }
    }

    /**
     * Attaches a report and checks that it can be merged.
     *
     * <p>The report is only validated here. Its pages are not drawn, because the report is
     * merged as it is and never previewed.</p>
     *
     * @throws IOException when the file cannot be read or the format is not supported
     */
    public static Attachment attach(Path path) throws IOException {
        Kind kind = detectKind(path);
        if (kind == null) {
            throw new IOException("Only .docx and .pdf report files can be attached.");
        }
        if (kind == Kind.DOCX) {
            int pages = DocxPageCounter.count(path);
            if (pages <= 0) {
                throw new IOException("The selected Word file appears to be empty.");
            }
            return new Attachment(path, kind, path.getFileName().toString(), pages);
        }

        PdfDocument document = PdfDocument.parse(path);
        if (document.isEncrypted()) {
            throw new IOException("The selected PDF is password protected and cannot be merged.");
        }
        if (document.getPages().isEmpty()) {
            throw new IOException("The selected PDF does not contain any pages.");
        }
        return new Attachment(path, kind, path.getFileName().toString(), document.getPages().size());
    }

    /**
     * Adds a report to the list of attached reports.
     *
     * @param current the reports that are already attached
     * @param path the report to add
     * @return the new list of attached reports
     * @throws IOException when the file cannot be read or the format does not match
     */
    public static Attachments add(Attachments current, Path path) throws IOException {
        Attachment attachment = attach(path);
        List<Attachment> items = new ArrayList<>();
        if (current != null) {
            items.addAll(current.getItems());
        }
        if (!items.isEmpty() && items.get(0).getKind() != attachment.getKind()) {
            throw new IOException("All attached files must be of the same kind. "
                    + "A " + (attachment.getKind() == Kind.PDF ? "PDF" : "Word")
                    + " file cannot be merged with the "
                    + (items.get(0).getKind() == Kind.PDF ? "PDF" : "Word")
                    + " file(s) already attached.");
        }
        items.add(attachment);
        return new Attachments(items);
    }

    /**
     * Builds the attachment list of the given files.
     *
     * <p>Used by the UI when a file is removed from the list.</p>
     */
    public static Attachments createAttachments(List<Attachment> items) {
        return new Attachments(items);
    }

    /**
     * Checks whether the bytes are a PDF document.
     */
    private static boolean looksLikePdf(byte[] bytes) {
        return bytes != null && bytes.length >= 4
                && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F';
    }

    /**
     * Merges the generated cover page with the attached reports and writes the result.
     *
     * <p>The merged document is written under the name of the first attached report, next to
     * it, so the original file is never overwritten.</p>
     *
     * @param coverBytes the generated cover page document
     * @param attachments the attached reports, in the order they were attached
     * @param targetDirectory the directory the merged document is written to
     * @return the path of the merged document
     * @throws IOException when the merge fails
     */
    public static Path mergeInto(byte[] coverBytes, Attachments attachments, Path targetDirectory)
            throws IOException {
        if (attachments == null || attachments.isEmpty()) {
            throw new IOException("No report is attached.");
        }
        boolean coverIsPdf = looksLikePdf(coverBytes);
        if (coverIsPdf != (attachments.getKind() == Kind.PDF)) {
            throw new IOException("The cover page format does not match the report format. "
                    + "A " + (coverIsPdf ? "PDF" : "Word") + " cover page can only be merged into a "
                    + (coverIsPdf ? ".pdf" : ".docx") + " report.");
        }

        Path target = resolveTarget(attachments, targetDirectory);
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }

        // The reports are merged one after the other, so the cover page comes first and
        // the attached files follow in the order the user attached them.
        byte[] merged = coverBytes;
        for (Attachment attachment : attachments.getItems()) {
            if (attachment.getKind() == Kind.DOCX) {
                merged = DocxMerger.merge(merged, attachment.getPath());
            } else {
                PdfMerger.Result result = PdfMerger.merge(merged, Files.readAllBytes(attachment.getPath()));
                merged = result.getBytes();
            }
        }
        Files.write(target, merged);
        return target;
    }

    /**
     * Builds the path of the merged document: the first report's own file name inside the
     * target directory. A suffix is added when that would overwrite the original report.
     */
    static Path resolveTarget(Attachments attachments, Path targetDirectory) {
        String fileName = attachments.getMergedFileName();
        Path candidate = targetDirectory.resolve(fileName);
        Path original = attachments.getItems().get(0).getPath();
        if (!candidate.toAbsolutePath().normalize().equals(original.toAbsolutePath().normalize())) {
            return candidate;
        }
        // The user chose the folder of the report itself: keep the original safe.
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        return targetDirectory.resolve(base + "_with_cover" + ext);
    }
}
