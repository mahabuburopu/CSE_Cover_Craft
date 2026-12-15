package com.ruet.covergen.repository;

import com.ruet.covergen.model.Course;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Loads RUET courses from the bundled catalog and persists user-added custom courses.
 */
public class CourseRepository implements Repository<Course> {
    private static final String BUNDLED_RESOURCE = "/courses.tsv";
    private final Path fallbackResourcePath;
    private final Path customDataPath;
    private final List<Course> courses = new ArrayList<>();

    public CourseRepository(Path resourceDir, Path dataDir) {
        this.fallbackResourcePath = resourceDir.resolve("courses.tsv");
        this.customDataPath = dataDir.resolve("custom_courses.tsv");
        loadAll();
    }

    private void loadAll() {
        courses.clear();
        loadFromBundled();
        loadFromFile(customDataPath);
    }

    private void loadFromBundled() {
        try (InputStream stream = CourseRepository.class.getResourceAsStream(BUNDLED_RESOURCE)) {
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
            System.err.println("Failed to read courses from " + filePath + ": " + e.getMessage());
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
                if (parts.length >= 2) {
                    String code = parts[0].trim();
                    String title = parts[1].trim();
                    String semester = parts.length >= 3 ? parts[2].trim() : "";
                    String type = parts.length >= 4 ? parts[3].trim() : "";
                    Course course = new Course(code, title, semester, type);
                    if (!courses.contains(course)) {
                        courses.add(course);
                    }
                }
            }
        }
    }

    @Override
    public List<Course> findAll() {
        return Collections.unmodifiableList(courses);
    }

    public List<String> findAllSemesters() {
        Set<String> semesters = new LinkedHashSet<>();
        for (Course course : courses) {
            if (!course.getSemester().isEmpty()) {
                semesters.add(course.getSemester());
            }
        }
        return new ArrayList<>(semesters);
    }

    public List<Course> findBySemester(String semester) {
        if (semester == null || semester.isBlank() || "All Semesters".equalsIgnoreCase(semester)) {
            return findAll();
        }
        List<Course> filtered = new ArrayList<>();
        for (Course c : courses) {
            if (c.getSemester().equalsIgnoreCase(semester.trim())) {
                filtered.add(c);
            }
        }
        return filtered;
    }

    public Optional<Course> findByCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = normalizeCode(code);
        for (Course c : courses) {
            if (normalizeCode(c.getCode()).equals(normalized)
                    || normalizeCode(c.getPrintedCode()).equals(normalized)) {
                return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    @Override
    public void add(Course course) {
        if (course == null || courses.contains(course)) {
            return;
        }
        courses.add(course);
        appendCustomCourse(course);
    }

    private void appendCustomCourse(Course course) {
        try {
            Files.createDirectories(customDataPath.getParent());
            boolean needsHeader = !Files.exists(customDataPath);
            try (BufferedWriter writer = Files.newBufferedWriter(
                    customDataPath,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                if (needsHeader) {
                    writer.write("# CourseCode\tCourseTitle\tSemester\tType");
                    writer.newLine();
                }
                writer.write(String.join("\t",
                        course.getCode(),
                        course.getTitle(),
                        course.getSemester(),
                        course.getType()));
                writer.newLine();
            }
        } catch (IOException e) {
            System.err.println("Could not save custom course: " + e.getMessage());
        }
    }

    private static String normalizeCode(String code) {
        return code.replaceAll("\\s+", "").toUpperCase();
    }
}
