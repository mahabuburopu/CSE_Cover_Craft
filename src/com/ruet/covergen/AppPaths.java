package com.ruet.covergen;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Works out where the application files and the user's own data live.
 *
 * <p>The application is started in three different ways and the current working
 * directory is not the same in all of them:
 *
 * <ul>
 *   <li>Windows, double-clicking the .exe: the working directory is the folder
 *       that holds the .exe, but that folder may sit somewhere read-only.</li>
 *   <li>macOS, double-clicking the app in Finder: the working directory is
 *       {@code /}, so anything relative would land at the root of the disk.</li>
 *   <li>Running the jar with {@code java -jar}: the working directory is
 *       wherever the user happened to type the command.</li>
 * </ul>
 *
 * <p>So the folder that holds the program is taken from the jar location rather
 * than from the working directory, and the user's own data is kept separately
 * in a per-user folder that is always writable.
 */
public final class AppPaths {

    private static final String APP_NAME = "CSE Cover Craft";

    private AppPaths() {
    }

    /**
     * The folder that holds the program: the .exe, the .app, or the jar.
     */
    public static Path appDir() {
        Path fromJar = fromCodeSource();
        if (fromJar != null) {
            return fromJar;
        }
        // No jar to inspect (running from classes): fall back to the working
        // directory, which is the best guess left.
        return Paths.get("").toAbsolutePath();
    }

    /**
     * The folder the user may write to. It holds the saved student profile and
     * any courses or teachers they add themselves.
     */
    public static Path dataDir() {
        String os = System.getProperty("os.name", "").toLowerCase();
        Path base;
        if (os.contains("mac") || os.contains("darwin")) {
            base = Paths.get(System.getProperty("user.home"), "Library",
                    "Application Support", APP_NAME);
        } else if (os.contains("win")) {
            String appData = System.getenv("LOCALAPPDATA");
            if (appData == null || appData.isEmpty()) {
                appData = Paths.get(System.getProperty("user.home"), "AppData", "Local").toString();
            }
            base = Paths.get(appData, APP_NAME);
        } else {
            base = Paths.get(System.getProperty("user.home"), ".config", APP_NAME);
        }
        try {
            Files.createDirectories(base);
        } catch (IOException ignored) {
            // Fall back to the working directory if the per-user folder cannot be made.
            return Paths.get("").toAbsolutePath().resolve("data");
        }
        return base;
    }

    /**
     * The folder holding the bundled resources, such as the logo and the
     * course list. These are read from the jar, so this only matters when the
     * program runs from loose files.
     */
    public static Path resourceDir() {
        Path fromJar = fromCodeSource();
        if (fromJar != null) {
            Path sibling = fromJar.getParent().resolve("resources");
            if (Files.isDirectory(sibling)) {
                return sibling;
            }
            // The jpackage layout keeps the resources next to the jar in "app".
            Path inside = fromJar.getParent().resolve("app").resolve("resources");
            if (Files.isDirectory(inside)) {
                return inside;
            }
        }
        return Paths.get("").toAbsolutePath().resolve("resources");
    }

    /**
     * The folder the program was started from, used to find loose resources.
     */
    public static Path workingDir() {
        return Paths.get("").toAbsolutePath();
    }

    /**
     * The folder that holds the jar or the class files, or null when it cannot
     * be worked out.
     */
    private static Path fromCodeSource() {
        try {
            URL location = AppPaths.class.getProtectionDomain().getCodeSource().getLocation();
            if (location == null) {
                return null;
            }
            Path path = Paths.get(location.toURI());
            if (Files.isDirectory(path)) {
                // Running from classes: the code source is the classes folder.
                return path.toAbsolutePath();
            }
            return path.getParent().toAbsolutePath();
        } catch (URISyntaxException | IllegalArgumentException | SecurityException e) {
            return null;
        }
    }
}
