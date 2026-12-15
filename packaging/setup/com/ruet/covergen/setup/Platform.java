package com.ruet.covergen.setup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * The parts of the setup that differ between operating systems.
 *
 * <p>Windows and macOS keep shortcuts in completely different ways: Windows uses
 * {@code .lnk} files made by a shell script, macOS uses aliases or a small launcher
 * on the Desktop. The two are kept apart here so the rest of the setup program can
 * stay the same on both.</p>
 */
public interface Platform {

    /** The name of the program, used for folder and file names. */
    String APP_NAME = "CSE Cover Craft";

    /** True when running on macOS. */
    boolean isMac();

    /** Where the program is installed when the user does not pick a folder. */
    Path defaultInstallFolder();

    /** The folder that holds the desktop items. */
    Path desktopFolder();

    /** The folder that holds the applications list, used for the launcher entry. */
    Path applicationsFolder();

    /** The wording of the "add to the applications list" checkbox. */
    String launcherCheckboxText();

    /** Creates the shortcut or launcher that points at the installed program. */
    void createLauncher(Path linkPath, Path installFolder) throws IOException;

    /**
     * The name of the program file that starts the application, which differs
     * between the .exe and the .app.
     */
    String programFileName();

    /**
     * The name of the shortcut that is created on the desktop and in the
     * applications list. Windows insists on the .lnk extension, macOS uses a
     * .app bundle.
     */
    String launcherFileName();

    /**
     * The icon file inside the installed folder, or null when there is none.
     */
    default Path iconFile(Path installFolder) {
        return null;
    }

    /**
     * The platform the program is running on.
     */
    static Platform current() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac") || os.contains("darwin")) {
            return new MacPlatform();
        }
        return new WindowsPlatform();
    }

    /**
     * The Windows implementation, using .lnk files made by PowerShell.
     */
    final class WindowsPlatform implements Platform {

        @Override
        public boolean isMac() {
            return false;
        }

        @Override
        public Path defaultInstallFolder() {
            String appData = System.getenv("LOCALAPPDATA");
            if (appData == null || appData.isEmpty()) {
                appData = System.getProperty("user.home");
            }
            return Path.of(appData, "Programs", APP_NAME);
        }

        @Override
        public Path desktopFolder() {
            return Path.of(System.getProperty("user.home"), "Desktop");
        }

        @Override
        public Path applicationsFolder() {
            return Path.of(System.getenv("APPDATA"), "Microsoft", "Windows", "Start Menu", "Programs");
        }

        @Override
        public String launcherCheckboxText() {
            return "Add to the Start Menu";
        }

        @Override
        public String programFileName() {
            return APP_NAME + ".exe";
        }

        @Override
        public String launcherFileName() {
            return APP_NAME + ".lnk";
        }

        @Override
        public Path iconFile(Path installFolder) {
            return installFolder.resolve("app").resolve("app_icon.ico");
        }

        @Override
        public void createLauncher(Path linkPath, Path installFolder) throws IOException {
            Path exe = installFolder.resolve(programFileName());
            Path icon = iconFile(installFolder);
            try {
                Files.createDirectories(linkPath.getParent());
                String script = "$sh = New-Object -ComObject WScript.Shell;"
                        + "$l = $sh.CreateShortcut($env:SHORTCUT_PATH);"
                        + "$l.TargetPath = $env:SHORTCUT_TARGET;"
                        + "$l.WorkingDirectory = $env:SHORTCUT_WORKDIR;"
                        + "$l.IconLocation = $env:SHORTCUT_ICON;"
                        + "$l.Description = 'CSE Cover Craft (Word and PDF)';"
                        + "$l.Save();";
                ProcessBuilder builder = new ProcessBuilder("powershell", "-NoProfile",
                        "-ExecutionPolicy", "Bypass", "-Command", script);
                builder.environment().put("SHORTCUT_PATH", linkPath.toString());
                builder.environment().put("SHORTCUT_TARGET", exe.toString());
                builder.environment().put("SHORTCUT_WORKDIR", installFolder.toString());
                builder.environment().put("SHORTCUT_ICON", icon + ",0");
                builder.redirectErrorStream(true);
                Process process = builder.start();
                String output = new String(process.getInputStream().readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
                if (process.waitFor() != 0) {
                    throw new IOException("The shortcut could not be created: " + output);
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("The shortcut could not be created: " + e.getMessage(), e);
            }
        }
    }

    /**
     * The macOS implementation, using a small launcher script on the Desktop.
     *
     * <p>macOS has no equivalent of a Windows .lnk that can be written without extra
     * tools, so a launcher shell script is written instead. It starts the .app and
     * keeps the icon by pointing Finder at the .app bundle.</p>
     */
    final class MacPlatform implements Platform {

        @Override
        public boolean isMac() {
            return true;
        }

        @Override
        public Path defaultInstallFolder() {
            return Path.of(System.getProperty("user.home"), "Applications", APP_NAME);
        }

        @Override
        public Path desktopFolder() {
            return Path.of(System.getProperty("user.home"), "Desktop");
        }

        @Override
        public Path applicationsFolder() {
            return Path.of(System.getProperty("user.home"), "Applications");
        }

        @Override
        public String launcherCheckboxText() {
            return "Add to the Applications folder";
        }

        @Override
        public String programFileName() {
            return APP_NAME + ".app";
        }

        @Override
        public String launcherFileName() {
            return APP_NAME + ".app";
        }

        @Override
        public Path iconFile(Path installFolder) {
            return installFolder.resolve(APP_NAME + ".app").resolve("Contents")
                    .resolve("Resources").resolve("app_icon.icns");
        }

        @Override
        public void createLauncher(Path linkPath, Path installFolder) throws IOException {
            Path app = installFolder.resolve(programFileName());
            Files.createDirectories(linkPath.getParent());
            Path script = linkPath.resolveSibling(linkPath.getFileName().toString() + ".command");
            String body = "#!/bin/sh\n"
                    + "# Starts " + APP_NAME + ".\n"
                    + "exec \"" + app.toString() + "\" \"$@\"\n";
            Files.writeString(script, body);
            script.toFile().setExecutable(true);
            // The .command file is the launcher; the icon beside it is a copy of
            // the .app so Finder can show the crest.
            if (!Files.exists(linkPath)) {
                try {
                    Files.copy(app, linkPath, StandardCopyOption.COPY_ATTRIBUTES);
                } catch (IOException ignored) {
                    // The launcher script is still there, so this is not fatal.
                }
            }
        }

        /**
         * Copies the list of files that must not be installed, used by the setup
         * when it decides what to leave behind.
         */
        static List<Path> nothing() {
            return new ArrayList<>();
        }
    }
}
