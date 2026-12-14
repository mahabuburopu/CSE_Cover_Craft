package com.ruet.covergen;

import com.ruet.covergen.generator.DocxCoverPageGenerator;
import com.ruet.covergen.generator.DocumentGenerator;
import com.ruet.covergen.generator.PdfCoverPageGenerator;
import com.ruet.covergen.repository.CourseRepository;
import com.ruet.covergen.repository.ProfileStore;
import com.ruet.covergen.repository.TeacherRepository;
import com.ruet.covergen.ui.CoverPageFrame;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Application entry point for CSE Cover Craft.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        configureLookAndFeel();
        Path baseDir = Paths.get("").toAbsolutePath();

        CourseRepository courseRepository = new CourseRepository(baseDir);
        TeacherRepository teacherRepository = new TeacherRepository(baseDir);
        ProfileStore profileStore = new ProfileStore(baseDir);
        DocumentGenerator docxGenerator = new DocxCoverPageGenerator(baseDir);
        DocumentGenerator pdfGenerator = new PdfCoverPageGenerator(baseDir);

        SwingUtilities.invokeLater(() -> {
            CoverPageFrame frame = new CoverPageFrame(
                    baseDir,
                    courseRepository,
                    teacherRepository,
                    profileStore,
                    docxGenerator,
                    pdfGenerator
            );
            frame.setVisible(true);
        });
    }

    private static void configureLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to default Swing L&F
        }
    }
}
