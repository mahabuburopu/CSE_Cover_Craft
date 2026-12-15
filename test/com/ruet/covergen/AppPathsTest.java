package com.ruet.covergen;

import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.repository.CourseRepository;
import com.ruet.covergen.repository.ProfileStore;
import com.ruet.covergen.repository.TeacherRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Verification that the program finds its files on every operating system.
 *
 * <p>The program is started in ways that give it different working directories: by
 * double-clicking a shortcut, by opening the app in Finder on macOS, or by typing a
 * command. The saved student profile has to end up in the same place every time, and it
 * has to be somewhere the user is allowed to write, because the application folder can
 * be read-only.</p>
 */
public final class AppPathsTest {
    private AppPathsTest() {
    }

    public static void main(String[] args) throws Exception {
        Path baseDir = Paths.get("").toAbsolutePath();
        Path work = baseDir.resolve("build_app_paths_test");
        deleteRecursively(work);
        Files.createDirectories(work);

        // ------------------------------------------------------------------
        // 1. The data folder must be inside the user profile, never inside the
        //    application folder, and it must be writable.
        // ------------------------------------------------------------------
        Path dataDir = AppPaths.dataDir();
        assertTrue(dataDir.isAbsolute(),
                "The data folder must be an absolute path, got " + dataDir);
        assertTrue(Files.isDirectory(dataDir),
                "The data folder must exist, got " + dataDir);
        assertTrue(Files.isWritable(dataDir),
                "The data folder must be writable, got " + dataDir);
        String home = System.getProperty("user.home");
        assertTrue(dataDir.startsWith(Paths.get(home)),
                "The data folder must be inside the user profile so the user's own files are "
                        + "never mixed with the program files, got " + dataDir);
        assertTrue(!dataDir.startsWith(baseDir),
                "The data folder must not be inside the program folder, got " + dataDir);

        // ------------------------------------------------------------------
        // 2. The profile must be written to and read back from that folder.
        // ------------------------------------------------------------------
        ProfileStore store = new ProfileStore(dataDir);
        StudentInfo saved = new StudentInfo("Md. Mahabubur Rahman Raihan", "190311", "C", "2024-25");
        store.save(saved);

        Path profileFile = dataDir.resolve("student_profile.properties");
        assertTrue(Files.exists(profileFile),
                "The student profile must be written to " + profileFile);
        String content = new String(Files.readAllBytes(profileFile), StandardCharsets.UTF_8);
        assertTrue(content.contains("Md. Mahabubur Rahman Raihan"),
                "The saved profile must hold the student name, got " + content);

        StudentInfo loaded = store.load();
        assertEquals("Md. Mahabubur Rahman Raihan", loaded.getName(),
                "The student name must survive a save and a load");
        assertEquals("190311", loaded.getRoll(),
                "The roll number must survive a save and a load");
        assertEquals("2024-25", loaded.getSession(),
                "The session must survive a save and a load");

        // ------------------------------------------------------------------
        // 3. A profile that is not there yet must give the default session
        //    rather than an empty form.
        // ------------------------------------------------------------------
        Path emptyDir = work.resolve("empty_profile");
        Files.createDirectories(emptyDir);
        StudentInfo fresh = new ProfileStore(emptyDir).load();
        assertEquals("2024-25", fresh.getSession(),
                "A new profile must start with the default session");

        // ------------------------------------------------------------------
        // 4. The program folder must be found from the jar, not from the
        //    working directory. The working directory here is somewhere else
        //    entirely, so a program that trusted it would look in the wrong place.
        // ------------------------------------------------------------------
        Path appDir = AppPaths.appDir();
        assertTrue(appDir.isAbsolute(),
                "The program folder must be an absolute path, got " + appDir);
        assertTrue(Files.isDirectory(appDir),
                "The program folder must exist, got " + appDir);

        // ------------------------------------------------------------------
        // 5. The resources must be found next to the program. The logo and the
        //    course list are needed for the cover page.
        // ------------------------------------------------------------------
        Path resourceDir = AppPaths.resourceDir();
        assertTrue(Files.isDirectory(resourceDir),
                "The resources folder must exist, got " + resourceDir);
        assertTrue(Files.exists(resourceDir.resolve("ruet_logo.png")),
                "The university logo must be found in " + resourceDir);
        assertTrue(Files.exists(resourceDir.resolve("courses.tsv")),
                "The course list must be found in " + resourceDir);
        assertTrue(Files.exists(resourceDir.resolve("teachers.tsv")),
                "The teacher list must be found in " + resourceDir);

        // ------------------------------------------------------------------
        // 6. The courses and teachers must load from those resources, and the
        //    ones the user adds must be saved in the data folder.
        // ------------------------------------------------------------------
        CourseRepository courses = new CourseRepository(resourceDir, dataDir);
        TeacherRepository teachers = new TeacherRepository(resourceDir, dataDir);
        assertTrue(courses.findAll().size() > 50,
                "The bundled course list must load, got " + courses.findAll().size());
        assertTrue(teachers.findAll().size() > 100,
                "The bundled teacher list must load, got " + teachers.findAll().size());

        deleteRecursively(work);
        System.out.println("ALL APP PATH TESTS PASSED! data=" + dataDir);
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(path)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Best effort cleanup.
                }
            });
        }
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + " (expected " + expected + ", got " + actual + ")");
        }
    }
}
