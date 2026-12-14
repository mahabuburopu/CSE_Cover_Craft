package com.ruet.covergen;

import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;

/**
 * The sample cover page that the verification runs use.
 */
public final class TestData {
    private TestData() {
    }

    /**
     * A cover page with the same data the application uses by default.
     */
    public static CoverPageData cover() {
        return CoverPageData.builder()
                .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
                .departmentHeader("DEPARTMENT OF COMPUTER SCIENCE & ENGINEERING")
                .documentType("LAB REPORT")
                .courseNo("CSE 2206")
                .courseTitle("Microprocessors, Microcontrollers and Assembly Language Sessional")
                .itemLabel("Experiment no")
                .itemNumber("02")
                .studentInfo(new StudentInfo("Md. Mahabubur Rahman Raihan", "2403027", "A",
                        "2024-25", "COMPUTER SCIENCE & ENGINEERING"))
                .teacher(new Teacher("Sadia Zaman Mishu", "Assistant Professor",
                        "Computer Science & Engineering"))
                .dateOfExperiment("02/12/2026")
                .dateOfSubmission("09/12/2026")
                .build();
    }
}
