package com.ruet.covergen.repository;

import com.ruet.covergen.model.Teacher;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Loads RUET faculty members from the bundled directory and persists user-added custom teachers.
 */
public class TeacherRepository implements Repository<Teacher> {
    private static final String BUNDLED_RESOURCE = "/teachers.tsv";
    private final Path fallbackResourcePath;
    private final Path customDataPath;
    private final List<Teacher> teachers = new ArrayList<>();

    public TeacherRepository(Path resourceDir, Path dataDir) {
        this.fallbackResourcePath = resourceDir.resolve("teachers.tsv");
        this.customDataPath = dataDir.resolve("custom_teachers.tsv");
        loadAll();
    }

    private void loadAll() {
        teachers.clear();
        loadFromBundled();
        loadFromFile(customDataPath);
        sortTeachers();
    }

    private void sortTeachers() {
        teachers.sort(Comparator.comparing(Teacher::getName, String.CASE_INSENSITIVE_ORDER));
    }

    private void loadFromBundled() {
        try (InputStream stream = TeacherRepository.class.getResourceAsStream(BUNDLED_RESOURCE)) {
            if (stream != null) {
                parseStream(stream);
                return;
            }
        } catch (IOException ignored) {
            // Fall through to filesystem fallback
        }
        loadFromFile(fallbackResourcePath);
    }

    private void loadFromFile(Path filePath) {
        if (filePath == null || !Files.exists(filePath)) {
            return;
        }
        try (InputStream stream = Files.newInputStream(filePath)) {
            parseStream(stream);
        } catch (IOException e) {
            System.err.println("Failed to read teachers from " + filePath + ": " + e.getMessage());
        }
    }

    private void parseStream(InputStream stream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = trimmed.split("\t", -1);
                if (parts.length >= 3) {
                    Teacher teacher = new Teacher(parts[0], parts[1], parts[2]);
                    if (!teachers.contains(teacher)) {
                        teachers.add(teacher);
                    }
                }
            }
        }
    }

    @Override
    public List<Teacher> findAll() {
        return Collections.unmodifiableList(teachers);
    }

    public List<String> findAllDepartments() {
        Set<String> departments = new LinkedHashSet<>();
        for (Teacher teacher : teachers) {
            if (!teacher.getDepartment().isEmpty()) {
                departments.add(teacher.getDepartment());
            }
        }
        return new ArrayList<>(departments);
    }

    public List<Teacher> findByDepartment(String department) {
        if (department == null || department.isBlank() || "All Departments".equalsIgnoreCase(department)) {
            return findAll();
        }
        List<Teacher> filtered = new ArrayList<>();
        for (Teacher teacher : teachers) {
            if (teacher.getDepartment().equalsIgnoreCase(department.trim())) {
                filtered.add(teacher);
            }
        }
        return filtered;
    }

    @Override
    public void add(Teacher teacher) {
        if (teacher == null || teachers.contains(teacher)) {
            return;
        }
        teachers.add(teacher);
        sortTeachers();
        appendCustomTeacher(teacher);
    }

    private void appendCustomTeacher(Teacher teacher) {
        try {
            Files.createDirectories(customDataPath.getParent());
            boolean needsHeader = !Files.exists(customDataPath);
            try (BufferedWriter writer = Files.newBufferedWriter(
                    customDataPath,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                if (needsHeader) {
                    writer.write("# Name\tDesignation\tDepartment");
                    writer.newLine();
                }
                writer.write(String.join("\t",
                        teacher.getName(),
                        teacher.getDesignation(),
                        teacher.getDepartment()));
                writer.newLine();
            }
        } catch (IOException e) {
            System.err.println("Could not save custom teacher: " + e.getMessage());
        }
    }
}
