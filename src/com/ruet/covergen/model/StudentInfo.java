package com.ruet.covergen.model;

/**
 * Encapsulates student identity details shown under "Submitted by".
 *
 * <p>The student carries no department: the university name at the top of the cover page
 * already says which department the report belongs to, so printing it again under the
 * session would only repeat itself.</p>
 */
public final class StudentInfo {
    private final String name;
    private final String roll;
    private final String section;
    private final String session;

    public StudentInfo(String name, String roll, String section, String session) {
        this.name = safeTrim(name);
        this.roll = safeTrim(roll);
        this.section = safeTrim(section);
        this.session = safeTrim(session);
    }

    public StudentInfo(String name, String roll, String session) {
        this(name, roll, "", session);
    }

    public StudentInfo(String name, String roll) {
        this(name, roll, "", "");
    }

    public String getName() {
        return name;
    }

    public String getRoll() {
        return roll;
    }

    public String getSection() {
        return section;
    }

    public String getSession() {
        return session;
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }
}
