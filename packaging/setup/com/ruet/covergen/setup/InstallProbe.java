package com.ruet.covergen.setup;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the install the setup window performs, without the window, so the copy and the
 * shortcut creation can be checked on their own.
 */
public final class InstallProbe {
    private InstallProbe() {
    }

    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]);
        Path target = Path.of(args[1]);

        long started = System.currentTimeMillis();
        copyTree(source, target);
        long copyMs = System.currentTimeMillis() - started;

        int failures = 0;
        Path exe = target.resolve("CSE Cover Craft.exe");
        if (Files.exists(exe)) {
            System.out.println("OK  : application copied, exe present at " + exe);
        } else {
            System.out.println("FAIL: application exe missing at " + exe);
            failures++;
        }
        for (String needed : new String[]{"app/CSE_Cover_Craft.jar", "app/courses.tsv",
                "app/teachers.tsv", "app/ruet_logo.png", "app/app_icon.ico", "runtime/bin/java.exe"}) {
            if (Files.exists(target.resolve(needed))) {
                System.out.println("OK  : " + needed);
            } else {
                System.out.println("FAIL: " + needed + " missing");
                failures++;
            }
        }
        System.out.println("copy took " + copyMs + " ms");

        // The shortcut creation, exactly as the setup window does it.
        Path desktop = desktopFolder();
        System.out.println("desktop resolved to: " + desktop);
        Path link = desktop.resolve("CSE Cover Craft.lnk");
        createShortcut(link, target);
        if (Files.exists(link)) {
            System.out.println("OK  : desktop shortcut created at " + link);
        } else {
            System.out.println("FAIL: desktop shortcut was not created");
            failures++;
        }

        System.out.println(failures == 0 ? "PROBE_OK" : "PROBE_FAILED count=" + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Path desktopFolder() throws Exception {
        Process process = new ProcessBuilder("reg", "query",
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders",
                "/v", "Desktop")
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        process.waitFor();
        for (String line : output.split("\\R")) {
            String marker = line.contains("REG_EXPAND_SZ") ? "REG_EXPAND_SZ" : "REG_SZ";
            int start = line.indexOf(marker);
            if (start < 0) {
                continue;
            }
            String value = line.substring(start + marker.length()).trim();
            if (!value.isEmpty()) {
                return Path.of(expandEnvironment(value));
            }
        }
        return Path.of(System.getProperty("user.home"), "Desktop");
    }

    private static String expandEnvironment(String value) {
        return value.replace("%USERPROFILE%", System.getProperty("user.home"))
                .replace("%HOMEDRIVE%", System.getenv("HOMEDRIVE") == null ? "C:" : System.getenv("HOMEDRIVE"))
                .replace("%HOMEPATH%", System.getenv("HOMEPATH") == null ? "" : System.getenv("HOMEPATH"));
    }

    private static void createShortcut(Path linkPath, Path installFolder) throws Exception {
        Path exe = installFolder.resolve("CSE Cover Craft.exe");
        Path icon = installFolder.resolve("app").resolve("app_icon.ico");

        String script = "$sh = New-Object -ComObject WScript.Shell;"
                + "$l = $sh.CreateShortcut($env:SHORTCUT_PATH);"
                + "$l.TargetPath = $env:SHORTCUT_TARGET;"
                + "$l.WorkingDirectory = $env:SHORTCUT_WORKDIR;"
                + "$l.IconLocation = $env:SHORTCUT_ICON;"
                + "$l.Description = 'CSE Cover Craft (Word and PDF)';"
                + "$l.Save()";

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
        int code = process.waitFor();
        if (code != 0) {
            throw new IOException("shortcut failed: " + output);
        }
    }

    private static void copyTree(Path source, Path target) throws IOException {
        final List<Path> files = new ArrayList<>();
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                // The same rule the setup window uses: the setup program stays behind.
                String name = file.getFileName().toString();
                boolean isSetupFile = name.startsWith("Install CSE Cover Craft")
                        || name.startsWith("CSE_Cover_Craft_Setup");
                if (!isSetupFile) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        for (Path file : files) {
            Path destination = target.resolve(source.relativize(file).toString());
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
