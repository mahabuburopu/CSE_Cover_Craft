package com.ruet.covergen.repository;

import com.ruet.covergen.model.StudentInfo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Persists default student profile details so students do not have to re-enter them every launch.
 */
public class ProfileStore {
    private final Path profilePath;

    public ProfileStore(Path baseDir) {
        this.profilePath = baseDir.resolve("data").resolve("student_profile.properties");
    }

    public StudentInfo load() {
        Properties props = new Properties();
        if (Files.exists(profilePath)) {
            try (InputStream in = Files.newInputStream(profilePath)) {
                props.load(in);
            } catch (IOException ignored) {
                // Use default profile
            }
        }
        return new StudentInfo(
                props.getProperty("name", ""),
                props.getProperty("roll", ""),
                props.getProperty("section", ""),
                props.getProperty("session", "2024-25"),
                props.getProperty("department", "COMPUTER SCIENCE & ENGINEERING")
        );
    }

    public void save(StudentInfo info) throws IOException {
        Files.createDirectories(profilePath.getParent());
        Properties props = new Properties();
        props.setProperty("name", info.getName());
        props.setProperty("roll", info.getRoll());
        props.setProperty("section", info.getSection());
        props.setProperty("session", info.getSession());
        props.setProperty("department", info.getDepartment());
        try (OutputStream out = Files.newOutputStream(profilePath)) {
            props.store(out, "CSE Cover Craft - Default Student Profile");
        }
    }
}
