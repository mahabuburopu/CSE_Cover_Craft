package com.ruet.covergen.model;

import java.util.Objects;

/**
 * Complete data transfer object representing all fields of a RUET cover page.
 */
public final class CoverPageData {
    private final String universityHeader;
    private final String departmentHeader;
    private final String documentType;
    private final String courseNo;
    private final String courseTitle;
    private final String itemLabel;
    private final String itemNumber;
    private final String topicLabel;
    private final String topicValue;
    private final StudentInfo studentInfo;
    private final Teacher teacher;
    private final String dateOfExperiment;
    private final String dateOfSubmission;

    private CoverPageData(Builder builder) {
        this.universityHeader = builder.universityHeader;
        this.departmentHeader = builder.departmentHeader;
        this.documentType = builder.documentType;
        this.courseNo = builder.courseNo;
        this.courseTitle = builder.courseTitle;
        this.itemLabel = builder.itemLabel;
        this.itemNumber = builder.itemNumber;
        this.topicLabel = builder.topicLabel;
        this.topicValue = builder.topicValue;
        this.studentInfo = Objects.requireNonNull(builder.studentInfo, "StudentInfo must not be null");
        this.teacher = Objects.requireNonNull(builder.teacher, "Teacher must not be null");
        this.dateOfExperiment = builder.dateOfExperiment;
        this.dateOfSubmission = builder.dateOfSubmission;
    }

    public String getUniversityHeader() { return universityHeader; }
    public String getDepartmentHeader() { return departmentHeader; }
    public String getDocumentType() { return documentType; }
    public String getCourseNo() { return courseNo; }
    public String getCourseTitle() { return courseTitle; }
    public String getItemLabel() { return itemLabel; }
    public String getItemNumber() { return itemNumber; }
    public String getTopicLabel() { return topicLabel; }
    public String getTopicValue() { return topicValue; }
    public StudentInfo getStudentInfo() { return studentInfo; }
    public Teacher getTeacher() { return teacher; }
    public String getDateOfExperiment() { return dateOfExperiment; }
    public String getDateOfSubmission() { return dateOfSubmission; }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String universityHeader = "RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY";
        private String departmentHeader = "Department of Computer Science and Engineering";
        private String documentType = "LAB REPORT";
        private String courseNo = "";
        private String courseTitle = "";
        private String itemLabel = "Experiment no";
        private String itemNumber = "";
        private String topicLabel = "Experiment name";
        private String topicValue = "";
        private StudentInfo studentInfo;
        private Teacher teacher;
        private String dateOfExperiment = "";
        private String dateOfSubmission = "";

        public Builder universityHeader(String val) {
            this.universityHeader = safe(val);
            return this;
        }

        public Builder departmentHeader(String val) {
            this.departmentHeader = safe(val);
            return this;
        }

        public Builder documentType(String val) {
            this.documentType = safe(val);
            return this;
        }

        public Builder courseNo(String val) {
            this.courseNo = safe(val);
            return this;
        }

        public Builder courseTitle(String val) {
            this.courseTitle = safe(val);
            return this;
        }

        public Builder itemLabel(String val) {
            this.itemLabel = safe(val);
            return this;
        }

        public Builder itemNumber(String val) {
            this.itemNumber = safe(val);
            return this;
        }

        public Builder topicLabel(String val) {
            this.topicLabel = safe(val);
            return this;
        }

        public Builder topicValue(String val) {
            this.topicValue = safe(val);
            return this;
        }

        public Builder studentInfo(StudentInfo val) {
            this.studentInfo = val;
            return this;
        }

        public Builder teacher(Teacher val) {
            this.teacher = val;
            return this;
        }

        public Builder dateOfExperiment(String val) {
            this.dateOfExperiment = safe(val);
            return this;
        }

        public Builder dateOfSubmission(String val) {
            this.dateOfSubmission = safe(val);
            return this;
        }

        public CoverPageData build() {
            return new CoverPageData(this);
        }

        private static String safe(String s) {
            return s == null ? "" : s.trim();
        }
    }
}
