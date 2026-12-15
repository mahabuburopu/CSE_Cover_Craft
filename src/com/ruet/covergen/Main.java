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

/**
 * Application entry point for CSE Cover Craft.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        configureLookAndFeel();
        // The program files and the user's own files live in different places:
        // the app folder can be read-only, so the data folder is per user.
        Path baseDir = AppPaths.appDir();
        Path dataDir = AppPaths.dataDir();

        CourseRepository courseRepository = new CourseRepository(baseDir, dataDir);
        TeacherRepository teacherRepository = new TeacherRepository(baseDir, dataDir);
        ProfileStore profileStore = new ProfileStore(dataDir);
        DocumentGenerator docxGenerator = new DocxCoverPageGenerator(AppPaths.resourceDir());
        DocumentGenerator pdfGenerator = new PdfCoverPageGenerator(AppPaths.resourceDir());

        SwingUtilities.invokeLater(() -> {
            CoverPageFrame frame = new CoverPageFrame(
                    AppPaths.resourceDir(),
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
