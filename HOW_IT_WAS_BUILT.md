# How CSE Cover Craft Was Built — A Complete Rebuild Guide

This document explains, in order, exactly how this project was put together: which file to
create first, what each file depends on, how to run it, how to test it, and how to package it
into the Windows and macOS releases.

Read it top to bottom the first time. It is written so you can follow it from an empty folder.

---

## 0. The one-paragraph summary

The app is a plain Java Swing desktop program with **zero third-party libraries**. Every
format it reads or writes — DOCX, PDF — is implemented from scratch on top of the JDK. The
build is deliberately dumb: `javac` compiles the sources, `jar` packages them, `jlink` trims a
Java runtime down to what the app actually uses, and `jpackage` wraps that into a native
`.exe` (Windows) or `.app` (macOS) that runs on a machine with no Java installed.

```
model  →  layout  →  generator  →  merge  →  repository  →  ui  →  Main  →  test  →  package
```

---

## 1. Prerequisites

| Tool | Version | Why |
| --- | --- | --- |
| JDK | 17 or newer | `javac`, `jar`, `jlink`, `jpackage` all come from it |
| Git | any | version control |
| Windows | for the `.exe` build | `jpackage` builds for the host OS only |
| macOS | for the `.app` build | same reason |

> **A JRE is not enough.** You need the full JDK, because `jlink` and `jpackage` are JDK-only
> tools. Check with `javac -version` and `jpackage --version`.

You do **not** need a build tool like Maven or Gradle. There is no `pom.xml` and no
`build.gradle`. `javac` compiles every `.java` file under `src/` in one go.

---

## 2. The folder layout

Create this structure. Every path in this guide is relative to the project root.

```
ruet-cover-page-generator/
├── src/com/ruet/covergen/          ← all application code
│   ├── Main.java                   entry point
│   ├── AppPaths.java               where the program and user files live
│   ├── model/                      plain data classes
│   ├── layout/                     shared page measurements
│   ├── generator/                  writes the cover page to DOCX and PDF
│   ├── merge/                      reads PDFs/DOCX and joins documents
│   ├── repository/                 loads and saves courses, teachers, profile
│   └── ui/                         the Swing window
├── test/com/ruet/covergen/         ← the test suites
├── packaging/setup/                ← the installer program (separate app)
├── resources/                      ← logo, icons, course list, teacher list
├── data/                           ← created at runtime, holds saved settings
├── run.bat                         compile and launch
├── test.bat                        compile and run every test suite
├── build_jar.bat                   package CSE_Cover_Craft.jar
├── create_shortcut.bat             put a shortcut on the desktop
├── build_exe.bat                   build the Windows release
└── build_macos.sh                  build the macOS release (run on a Mac)
```

The package name `com.ruet.covergen` is not cosmetic. `javac` and `jar` both work from the
folder structure, so `src/com/ruet/covergen/Main.java` **must** declare
`package com.ruet.covergen;` as its very first line, and the folder must sit at exactly that
depth. If you move a file, you must move it to the matching folder or the compile fails.

---

## 3. Step-by-step: the code, in dependency order

Build it in this order. Each layer only uses the layers above it, so at every moment the
project still compiles.

### Step 1 — The data model (no dependencies)

Create `src/com/ruet/covergen/model/`. These are plain immutable classes with getters. They
know nothing about Swing, files, or PDF.

**`model/Course.java`** — one academic course.

```java
package com.ruet.covergen.model;

import java.util.Objects;

public final class Course {
    private final String code;      // "CSE 4000 (II)"
    private final String title;     // "Computer Graphics"
    private final String semester;  // "4th Year"
    private final String type;      // "Theory" / "Lab"

    public Course(String code, String title, String semester, String type) {
        this.code = Objects.requireNonNull(code, "Course code must not be null").trim();
        this.title = Objects.requireNonNull(title, "Course title must not be null").trim();
        this.semester = semester == null ? "" : semester.trim();
        this.type = type == null ? "" : type.trim();
    }

    public String getCode() { return code; }
    public String getTitle() { return title; }
    public String getSemester() { return semester; }
    public String getType() { return type; }

    /** The code as printed on the cover page: "CSE 4000 (II)" becomes "CSE 4000". */
    public String getPrintedCode() {
        int idx = code.indexOf(" (");
        return idx > 0 ? code.substring(0, idx).trim() : code;
    }

    @Override
    public String toString() { return code + " — " + title; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Course)) return false;
        Course course = (Course) o;
        return code.equalsIgnoreCase(course.code) && title.equalsIgnoreCase(course.title);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code.toLowerCase(), title.toLowerCase());
    }
}
```

**`model/Teacher.java`** — one faculty member. Two things worth copying carefully:

- `getDepartmentShort()` maps a full department name to an abbreviation (`CSE`, `EEE`, …) so
  the dropdown stays narrow.
- `getFormattedDepartmentLine()` produces the exact line printed under **Submitted to**, e.g.
  `Department of Computer Science & Engineering, RUET`. Note it checks for a name that already
  starts with "Department of" and does not add it twice.

**`model/StudentInfo.java`** — the student. **It has no department field.** That was a
deliberate change: the university header already names the department, so printing it again
under the session just repeated itself. The student carries name, roll, section, session.

```java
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

    public String getName() { return name; }
    public String getRoll() { return roll; }
    public String getSection() { return section; }
    public String getSession() { return session; }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }
}
```

**`model/CoverPageData.java`** — every field on the cover page in one object, built with a
builder so the UI never has to pass 13 arguments in the right order.

```java
public final class CoverPageData {
    private final String universityHeader;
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

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String universityHeader = "RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY";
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
```

Every setter calls `safe(...)` so a `null` from a text field never becomes `"null"` on the
page. This one habit prevents a whole class of bugs.

---

### Step 2 — Shared layout measurements

Create `layout/CoverLayout.java`.

**This file exists for one reason:** the cover page is drawn in three independent places —
the live Swing preview, the exported DOCX, and the exported PDF. If they each hard-code
"the crest is 2.5 inches tall", the preview slowly stops matching the export. Putting the
numbers in one class makes the agreement explicit.

```java
package com.ruet.covergen.layout;

public final class CoverLayout {
    private CoverLayout() {}

    /** Height of the RUET crest, in PostScript points (1/72 inch). */
    public static final float LOGO_HEIGHT_PT = 180f;   // 2.50 inches

    /** The same height in English Metric Units (914400 EMU per inch). */
    public static final long LOGO_HEIGHT_EMU = Math.round(LOGO_HEIGHT_PT * 12700L);

    /** Gap between the crest and the university header line, in points. */
    public static final float LOGO_GAP_PT = 22f;

    /** The same gap in twips (1/20 of a point), which is what DOCX wants. */
    public static final int LOGO_GAP_TWIPS = (int) Math.round(LOGO_GAP_PT * 20);
}
```

Note the unit conversions: **PDF** measures in points, **DOCX** measures in twips, **Swing**
measures in pixels. Every renderer converts from these shared constants.

---

### Step 3 — Resources

Create `resources/` and put in:

| File | What it is |
| --- | --- |
| `ruet_logo.png` | the RUET crest, drawn on the cover page |
| `ruet_logo.ico` | the same crest as a Windows icon |
| `app_icon.png` | the app icon |
| `app_icon.ico` | the app icon for the `.exe` |
| `courses.tsv` | the course catalogue, tab-separated |
| `teachers.tsv` | the teacher list, tab-separated |

`courses.tsv` looks like:

```
CSE 4000 (II)	Computer Graphics	4th Year	Theory
CSE 4002	Computer Graphics Lab	4th Year	Lab
```

`teachers.tsv` looks like:

```
Sadia Zaman Mishu	Assistant Professor	Computer Science & Engineering
```

**Important:** these files are loaded from the **classpath** first (`/courses.tsv` inside the
JAR), and only then from the filesystem. That is why the packaged app works even though the
packaged layout has no `resources/` folder — the resources are *inside the JAR*.

---

### Step 4 — The cover page renderers

Create `generator/`.

**`generator/DocumentGenerator.java`** — a two-method interface so the UI can hold either
renderer:

```java
public interface DocumentGenerator {
    void generate(CoverPageData data, Path outputPath) throws IOException;
}
```

**`generator/DocxCoverPageGenerator.java`** — writes the cover page as a `.docx`.

A `.docx` is a ZIP containing XML. You write it by hand:

1. `word/document.xml` — the page content.
2. `word/_rels/document.xml.rels` — the relationships (which image belongs to which id).
3. `word/media/ruet_logo.png` — the crest.

The XML uses namespace declarations for `w:` (WordprocessingML), `r:` (relationships) and
`wp:`/`a:`/`pic:` (DrawingML for the image). The crest is inserted as an inline image with
`wp:inline`, `wp:extent`, and a `a:blip` that points at the relationship id.

Two things that are easy to get wrong and worth copying exactly:

- **`measureBodyHeightTwips(String documentXml)`** is a public static method that re-reads the
  generated XML and measures how tall the body is. The UI uses it to check the page still fits
  on one A4 page before offering to export. It parses `w:spacing w:after`, `w:line`, and the
  run heights out of the XML.
- The **last paragraph must carry `w:sectPr`** with the A4 page size and margins. Without it
  Word uses its own defaults and the page looks wrong.

**`generator/PdfCoverPageGenerator.java`** — writes the cover page as a `.pdf`.

A PDF is written by hand too, and this is the most involved file in the project:

1. Objects: `1 0 obj` = catalog, `2 0 obj` = page tree, `3 0 obj` = page, `4 0 obj` = content
   stream, `5 0 obj` = the Helvetica font.
2. The content stream is uncompressed and holds the drawing commands.
3. The logo is embedded as an `/XObject` image with `/FlateDecode` (zlib) compression, `/Width`,
   `/Height`, `/ColorSpace /DeviceRGB`, `/BitsPerComponent 8`, and a `/Length` that is the
   **compressed** byte count — getting this wrong is the classic cause of "the PDF will not
   open".
4. The cross-reference table lists each object's byte offset, and `startxref` points at the
   table.

```java
PdfObject.ofInt(3)              // an integer object
PdfObject.ofReal(595.28)        // a real object
```

**`generator/PdfCoverPageGenerator` and `DocxCoverPageGenerator` must agree with the preview.**
That is what `CoverLayout` is for.

---

### Step 5 — The merge and preview engine

Create `merge/`. This is the largest folder, and it is where all the from-scratch format work
lives.

**The PDF side** (read PDFs that Word or a scanner produced, then join them):

| File | Job |
| --- | --- |
| `PdfSyntaxParser.java` | tokenises a PDF file into objects and streams |
| `PdfObject.java` | a parsed PDF object: dictionary, array, number, string, name, stream |
| `PdfDocument.java` | the whole document: pages, object lookup, text lines |
| `PdfFontDecoder.java` | reads embedded fonts and their `/ToUnicode` CMaps |
| `PdfTextExtractor.java` | pulls the visible text out of a content stream |
| `PdfMerger.java` | writes a new PDF that contains the cover page then the report |
| `PdfGraphicsRenderer.java` | draws vector graphics, so previews show the real shapes |
| `PdfPreviewRenderer.java` | renders a PDF page to a `BufferedImage` for the preview |

**The DOCX side:**

| File | Job |
| --- | --- |
| `DocxMerger.java` | joins the cover DOCX with a report DOCX |
| `DocxPageCounter.java` | counts pages by reading `docProps/app.xml` |
| `DocxPageRenderer.java` | renders a DOCX to images for the preview |
| `DocxPreviewRenderer.java` | parses paragraphs, runs, tables and images out of the XML |

**`merge/ReportAttachment.java`** — the model for an attached file: its path, kind (PDF,
DOCX or image), page count, and the name it will get in the merged output.

**The DOCX merge problem worth knowing about.** When the cover page and the report both
contain an image called `ruet_logo.png`, the merged document would have two parts with the
same name. The merger has to **rename one of them** (e.g. `ruet_logo_1.png`) and rewrite the
relationship id that points at it — otherwise the cover page silently loses its crest. This
exact bug is what `test/DocxPreviewTest.java` exists to catch.

**The PDF text problem worth knowing about.** A report saved by Word uses a **two-byte CID
font**. You must read it as two-byte codes and map each code through the font's `/ToUnicode`
CMap. If you read it as single bytes you get garbage instead of text. `PdfTextTest` builds
such a PDF by hand and checks the extracted lines.

---

### Step 6 — Repositories (loading and saving)

Create `repository/`.

**`repository/Repository.java`** — a tiny generic contract:

```java
public interface Repository<T> {
    List<T> findAll();
    void add(T item);
}
```

**`repository/CourseRepository.java`** and **`TeacherRepository.java`** — each loads from two
places: the bundled file first (classpath, then filesystem), then the user's own file in the
data folder. User-added courses and teachers are written to `data/custom_courses.tsv` and
`data/custom_teachers.tsv`.

```java
public CourseRepository(Path resourceDir, Path dataDir) {
    this.fallbackResourcePath = resourceDir.resolve("courses.tsv");
    this.customDataPath = dataDir.resolve("custom_courses.tsv");
    loadAll();
}
```

**`repository/ProfileStore.java`** — saves the student's name, roll, section and session so
they only type them once. It writes `data/student_profile.properties`, a plain text file of
`key=value` lines, using `java.util.Properties`.

---

### Step 7 — The path logic (this is the part that breaks on macOS)

Create `src/com/ruet/covergen/AppPaths.java`. Read this carefully, because getting it wrong
is exactly why the app did not work on a Mac.

**The problem:** the program is started three different ways, and the current working
directory is not the same in any of them.

| How it is started | Working directory |
| --- | --- |
| Double-click the `.exe` on Windows | the folder holding the `.exe` |
| Open the `.app` in **macOS Finder** | **`/`** — the root of the disk |
| `java -jar CSE_Cover_Craft.jar` | wherever the user typed the command |

The old code used `Paths.get("").toAbsolutePath()` for everything. On a Mac that means the
saved profile is written to `/data/...`, which the user cannot reach and often cannot write
to. Two more problems follow: the app folder may be **read-only** (so user data must not go
there), and the resources sit in a different place on each platform.

**The fix:** find the app folder from the JAR's own location, and put user data in a
per-user folder that is always writable.

```java
package com.ruet.covergen;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class AppPaths {
    private static final String APP_NAME = "CSE Cover Craft";

    /** The folder that holds the program: the .exe, the .app, or the jar. */
    public static Path appDir() {
        Path fromJar = fromCodeSource();
        if (fromJar != null) {
            return fromJar;
        }
        // No jar to inspect (running from classes): fall back to the working directory.
        return Paths.get("").toAbsolutePath();
    }

    /** The folder the user may write to. */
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

    /** The folder holding the bundled resources, when they are loose files. */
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

    /** The folder that holds the jar or the class files, or null. */
    private static Path fromCodeSource() {
        try {
            URL location = AppPaths.class.getProtectionDomain().getCodeSource().getLocation();
            if (location == null) {
                return null;
            }
            Path path = Paths.get(location.toURI());
            if (Files.isDirectory(path)) {
                return path.toAbsolutePath();
            }
            return path.getParent().toAbsolutePath();
        } catch (URISyntaxException | IllegalArgumentException | SecurityException e) {
            return null;
        }
    }
}
```

The key trick is `getProtectionDomain().getCodeSource().getLocation()`. It returns the URL of
the JAR (or class folder) the code was loaded from — always correct, no matter what the
working directory is.

**Where user data ends up:**

| Platform | Folder |
| --- | --- |
| macOS | `~/Library/Application Support/CSE Cover Craft` |
| Windows | `%LOCALAPPDATA%\CSE Cover Craft` |
| Linux | `~/.config/CSE Cover Craft` |

---

### Step 8 — The Swing user interface

Create `ui/`.

| File | Job |
| --- | --- |
| `CoverPageFrame.java` | the main window: the form on the left, the preview on the right |
| `CoverPreviewPanel.java` | draws the cover page live, using `CoverLayout` for the measurements |
| `AttachedFilesPanel.java` | the table of report files attached to the cover page |
| `AddCourseDialog.java` | the small dialog for adding a course |
| `AddTeacherDialog.java` | the small dialog for adding a teacher |

**`CoverPreviewPanel`** draws the crest and the text with plain `Graphics2D` calls. It loads
the logo from the classpath first, then from the filesystem:

```java
private void loadLogo(Path resourceDir) {
    try (InputStream stream = CoverPreviewPanel.class.getResourceAsStream("/ruet_logo.png")) {
        if (stream != null) {
            logoImage = ImageIO.read(stream);
            return;
        }
    } catch (IOException ignored) {
        // Fall through
    }
    Path fallback = resourceDir.resolve("ruet_logo.png");
    if (Files.exists(fallback)) {
        try {
            logoImage = ImageIO.read(fallback.toFile());
        } catch (IOException ignored) {
            logoImage = null;
        }
    }
}
```

**`CoverPageFrame`** holds all the text fields, wires the buttons, and calls the generators
and mergers. Two details worth copying:

- The form starts with **`Student Name:`**, not `Department:` — the student's department is
  not printed anywhere.
- The teacher's department **is** printed, in the "Submitted to" block, via
  `teacher.getFormattedDepartmentLine()`.
- The window title is exactly `CSE Cover Craft — Word (.docx) & PDF (.pdf)`. The em dash is
  a real `—`, not a hyphen.

---

### Step 9 — The entry point

Create `src/com/ruet/covergen/Main.java`. This is where the app folder and the data folder
are wired up — and it is the **only** place that decides them.

```java
package com.ruet.covergen;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        configureLookAndFeel();
        // The program files and the user's own files live in different places:
        // the app folder can be read-only, so the data folder is per user.
        Path baseDir = AppPaths.appDir();
        Path dataDir = AppPaths.dataDir();

        CourseRepository courseRepository = new CourseRepository(AppPaths.resourceDir(), dataDir);
        TeacherRepository teacherRepository = new TeacherRepository(AppPaths.resourceDir(), dataDir);
        ProfileStore profileStore = new ProfileStore(dataDir);
        DocumentGenerator docxGenerator = new DocxCoverPageGenerator(AppPaths.resourceDir());
        DocumentGenerator pdfGenerator = new PdfCoverPageGenerator(AppPaths.resourceDir());

        SwingUtilities.invokeLater(() -> {
            CoverPageFrame frame = new CoverPageFrame(
                    AppPaths.resourceDir(),
                    courseRepository,
                    teacherRepository,
                    profileStore,
                    docxGenerator,
                    pdfGenerator
            );
            frame.setVisible(true);
        });
    }

    private static void configureLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to default Swing L&F
        }
    }
}
```

Note there is **no** `Paths.get("")` anywhere in `Main` any more. That one line was the whole
macOS bug.

---

## 4. Step-by-step: the scripts

Create these in the project root.

### `run.bat` — compile and launch

```bat
@echo off
cd /d "%~dp0"
if not exist out_app mkdir out_app
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -d out_app @sources.txt
if errorlevel 1 (
    echo Compilation failed.
    pause
    exit /b 1
)
del sources.txt
xcopy /y /q resources\* out_app\ >nul
start "" javaw -cp out_app com.ruet.covergen.Main
```

Three things to note:

- `dir /s /b src\*.java > sources.txt` then `javac @sources.txt` compiles every file without
  hitting the command-length limit. Listing the files one by one breaks once the project is
  big enough.
- `-encoding UTF-8` is **required**. The source contains `—` (em dash) and `–`. Without it
  the compile fails or the characters come out as garbage.
- `javaw` instead of `java` so no console window flashes up behind the GUI.

### `test.bat` — run every suite

```bat
@echo off
setlocal
cd /d "%~dp0"

if not exist build_test mkdir build_test

echo Compiling sources...
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -d build_test @sources.txt
if errorlevel 1 (
    echo Compilation of sources failed.
    exit /b 1
)
del sources.txt

echo Compiling tests...
dir /s /b test\*.java > test_sources.txt
javac -encoding UTF-8 -cp build_test -d build_test @test_sources.txt
if errorlevel 1 (
    echo Compilation of tests failed.
    exit /b 1
)
del test_sources.txt

echo.
echo --- Running CoverGenTest ---
java -cp build_test com.ruet.covergen.CoverGenTest
if errorlevel 1 (
    echo CoverGenTest FAILED.
    exit /b 1
)

rem ... the same block for MergeTest, PdfTextTest, PdfPreviewTest,
rem DocxPreviewTest and AppPathsTest ...

echo.
echo All test suites passed.
if exist build_test rmdir /s /q build_test
exit /b 0
```

Note the tests compile into the **same** folder as the sources, with `-cp build_test`, so they
can see the application classes. There is no test framework — each suite is a `main` method
that throws `AssertionError` when something is wrong, and `if errorlevel 1` catches it.

### `build_jar.bat` — package the JAR

```bat
@echo off
setlocal
cd /d "%~dp0"

if not exist out_app mkdir out_app

echo Compiling sources...
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -d out_app @sources.txt
if errorlevel 1 (
    echo Compilation failed.
    del sources.txt
    exit /b 1
)
del sources.txt

xcopy /y /q resources\* out_app\ >nul

echo Packaging CSE_Cover_Craft.jar...
if exist CSE_Cover_Craft.jar del CSE_Cover_Craft.jar
jar cfe CSE_Cover_Craft.jar com.ruet.covergen.Main -C out_app com -C out_app app_icon.ico -C out_app app_icon.png -C out_app courses.tsv -C out_app ruet_logo.ico -C out_app ruet_logo.png -C out_app teachers.tsv
if errorlevel 1 (
    echo Packaging failed.
    exit /b 1
)

echo.
echo Built CSE_Cover_Craft.jar
endlocal
```

`jar cfe` means **c**reate with a **f**ull **e**ntry point. The `-C folder name` parts pick
exactly which files go in and where they land — the resources must sit at the **root** of the
JAR, because that is where `getResourceAsStream("/courses.tsv")` looks for them.

### `create_shortcut.bat` — desktop shortcut for the JAR

```bat
@echo off
setlocal
cd /d "%~dp0"

rem Ask Windows where the Desktop really is: it is often redirected to OneDrive or to
rem another drive, so %USERPROFILE%\Desktop is not always the right folder.
if "%~1"=="" (
    for /f "usebackq delims=" %%I in (`powershell -NoProfile -Command "[Environment]::GetFolderPath('Desktop')"`) do set "TARGET=%%I"
) else (
    set "TARGET=%~1"
)

set "JAR=%~dp0CSE_Cover_Craft.jar"
set "ICON=%~dp0resources\app_icon.ico"

if not exist "%JAR%" (
    echo CSE_Cover_Craft.jar was not found.
    echo Run build_jar.bat first to create it.
    exit /b 1
)

if not exist "%TARGET%" mkdir "%TARGET%"

set "JAVAW="
for %%I in (javaw.exe) do set "JAVAW=%%~$PATH:I"

if "%JAVAW%"=="" (
    echo javaw.exe was not found on the PATH.
    exit /b 1
)

rem The paths are handed to PowerShell through environment variables, because a folder
rem name may contain a quote or an ampersand and would break a quoted command line.
set "SHORTCUT_PATH=%TARGET%\CSE Cover Craft.lnk"
set "SHORTCUT_TARGET=%JAVAW%"
set "SHORTCUT_ARGS=-jar "%JAR%""
set "SHORTCUT_WORKDIR=%~dp0"
set "SHORTCUT_ICON=%ICON%,0"
set "SHORTCUT_DESC=CSE Cover Craft (Word and PDF)"

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$sh = New-Object -ComObject WScript.Shell;" ^
  "$l = $sh.CreateShortcut($env:SHORTCUT_PATH);" ^
  "$l.TargetPath = $env:SHORTCUT_TARGET;" ^
  "$l.Arguments = $env:SHORTCUT_ARGS;" ^
  "$l.WorkingDirectory = $env:SHORTCUT_WORKDIR;" ^
  "$l.IconLocation = $env:SHORTCUT_ICON;" ^
  "$l.Description = $env:SHORTCUT_DESC;" ^
  "$l.Save()"

if errorlevel 1 (
    echo Could not create the desktop shortcut.
    exit /b 1
)

echo.
echo Created: %SHORTCUT_PATH%
endlocal
```

Two traps worth knowing:

- **Never hard-code the Desktop path.** It is often redirected to OneDrive or another drive.
  Ask Windows where it really is.
- **Pass the paths through environment variables**, not inside the PowerShell command line. A
  folder name containing `&` or a quote breaks a quoted command line. `&` in a path is common
  on this machine (`D:\15.05.25 Don't Delete\Desktop`).

---

## 5. The tests

Create `test/com/ruet/covergen/`. Each file is a `main` method, not a JUnit class. There is no
test dependency to install.

| Suite | What it proves |
| --- | --- |
| `CoverGenTest.java` | the DOCX and PDF cover pages are produced, the course and teacher lists load, and the page fits on one A4 page |
| `MergeTest.java` | a PDF and a DOCX report merge correctly with the cover page in front |
| `PdfTextTest.java` | two-byte CID fonts decode to real text, not garbage |
| `PdfPreviewTest.java` | a PDF page renders to an image with text in the right half |
| `DocxPreviewTest.java` | the merged DOCX keeps every relationship, including the renamed crest |
| `AppPathsTest.java` | the data folder is writable and inside the user profile, the profile round-trips, and the resources are found |
| `TestData.java` | shared sample cover page data, so the suites do not each invent their own |

**`TestData.java`** is the shared fixture. Every other suite calls it instead of building its
own `CoverPageData`:

```java
static CoverPageData sampleCover() {
    return CoverPageData.builder()
            .universityHeader("RAJSHAHI UNIVERSITY OF ENGINEERING & TECHNOLOGY")
            .documentType("LAB REPORT")
            .courseNo("CSE 4000")
            .courseTitle("Computer Graphics")
            .itemLabel("Experiment no")
            .itemNumber("01")
            .topicLabel("Experiment name")
            .topicValue("Line Drawing Algorithm")
            .studentInfo(new StudentInfo("Md. Mahabubur Rahman Raihan", "190311", "C", "2024-25"))
            .teacher(new Teacher("Sadia Zaman Mishu", "Assistant Professor", "Computer Science & Engineering"))
            .dateOfExperiment("02/12/2026")
            .dateOfSubmission("09/12/2026")
            .build();
}
```

The `assertTrue` helper at the bottom of each file is the whole "framework":

```java
private static void assertTrue(boolean condition, String msg) {
    if (!condition) {
        throw new AssertionError(msg);
    }
}
```

**Write the tests as you write each feature, not at the end.** `MergeTest` is far easier to
write once `PdfMerger` exists than before.

---

## 6. Packaging the releases

This is the part that turns a JAR into something a friend can double-click.

### 6.1 How the standalone build works

```
javac   →  out_app\  (classes + resources)
jar     →  CSE_Cover_Craft.jar
jlink   →  build_runtime\   (a Java runtime with only the needed modules)
jpackage→  dist\CSE Cover Craft\  (an .exe that starts the app with the bundled runtime)
```

`jlink` is what makes the download small. A full JDK is about 120 MB; trimming it to only the
modules the app uses brings it to roughly 45 MB.

The modules needed are:

```
java.base, java.desktop, java.logging, java.management, java.naming,
java.net.http, jdk.crypto.ec, jdk.zipfs
```

`java.desktop` is the big one — it holds AWT, Swing and the image handling.

### 6.2 `build_exe.bat` — the Windows release

Seven steps, in this order:

1. **Compile** the sources into `out_app\`, copy the resources in, and copy
   `CSE_Cover_Craft.jar` in. (The JAR must exist first — run `build_jar.bat`.)
2. **Trim the runtime** with `jlink`.
3. **Build the app** with `jpackage --type app-image`.
4. **Build the setup program** (see 6.3).
5. **Put them together** in `release\CSE Cover Craft\`.
6. **Check** that the three important files are there.
7. **Zip** it into `release\CSE-Cover-Craft-v1.0.0.zip`.

The `jpackage` line that matters:

```bat
"%JPACKAGE%" --type app-image --name "CSE Cover Craft" --app-version "1.0" ^
  --vendor "RUET CSE" --description "CSE Cover Craft - RUET lab report cover page generator" ^
  --icon "%~dp0resources\app_icon.ico" --runtime-image "%RUNTIME%" ^
  --input "%~dp0out_app" --main-jar "CSE_Cover_Craft.jar" --dest "%~dp0dist"
```

`--main-jar` must name a JAR **inside** `--input`, or `jpackage` skips the app with
"the configured main jar does not exist".

For the ZIP, use the .NET API rather than `Compress-Archive`:

```bat
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "Add-Type -AssemblyName System.IO.Compression.FileSystem; [System.IO.Compression.ZipFile]::CreateFromDirectory('%RELEASE%\CSE Cover Craft', '%ZIP%')"
```

`Compress-Archive` prints a progress bar that drowns the build log and cannot store files
over 2 GB.

### 6.3 The installer program

`packaging/setup/com/ruet/ruet/covergen/setup/` — wait, the exact path is:

```
packaging/setup/com/ruet/covergen/setup/
├── SetupWindow.java   the installer window
└── Platform.java      the parts that differ between Windows and macOS
```

**`Platform.java`** is an interface with two implementations, `WindowsPlatform` and
`MacPlatform`. This split exists because the two platforms do shortcuts completely
differently:

| | Windows | macOS |
| --- | --- | --- |
| install folder | `%LOCALAPPDATA%\Programs\CSE Cover Craft` | `~/Applications/CSE Cover Craft` |
| desktop | the registry's `User Shell Folders\Desktop` | `~/Desktop` |
| app list | `%APPDATA%\Microsoft\Windows\Start Menu\Programs` | `~/Applications` |
| shortcut | a `.lnk` made by `WScript.Shell` | the `.app` plus a `.command` launcher |
| program | `CSE Cover Craft.exe` | `CSE Cover Craft.app` |

The Windows shortcut is made with PowerShell:

```java
String script = "$sh = New-Object -ComObject WScript.Shell;"
        + "$l = $sh.CreateShortcut($env:SHORTCUT_PATH);"
        + "$l.TargetPath = $env:SHORTCUT_TARGET;"
        + "$l.WorkingDirectory = $env:SHORTCUT_WORKDIR;"
        + "$l.IconLocation = $env:SHORTCUT_ICON;"
        + "$l.Description = 'CSE Cover Craft (Word and PDF)';"
        + "$l.Save();";
```

Again: the paths go through **environment variables**, not into the command line.

The macOS launcher writes a small shell script next to the copied `.app`, because a `.app`
bundle copied to the Desktop cannot find its own runtime:

```java
String body = "#!/bin/sh\n"
        + "# Starts " + APP_NAME + ".\n"
        + "exec \"" + app.toString() + "\" \"$@\"\n";
Files.writeString(script, body);
script.toFile().setExecutable(true);
```

**`SetupWindow.java`** is the installer window: a folder chooser, two checkboxes (desktop
shortcut and app-list entry, **both on by default**), a progress bar, and a copy step. The
copy step **skips the setup program itself**, so the installed folder holds only the program
the user will actually use:

```java
String name = file.getFileName().toString();
boolean isSetupFile = name.startsWith("Install CSE Cover Craft")
        || name.startsWith("CSE_Cover_Craft_Setup");
if (!isSetupFile) {
    files.add(file);
}
```

Packaging the setup program is the same `jpackage` call with a different name and a different
main jar:

```bat
"%JARTOOL%" --create --file "%SETUP_BUILD%\app\CSE_Cover_Craft_Setup.jar" ^
  --main-class com.ruet.covergen.setup.SetupWindow -C "%SETUP_BUILD%\app" com
```

### 6.4 `build_macos.sh` — the macOS release

The same seven steps in a shell script, with three differences:

1. **The `.png` becomes an `.icns`.** macOS needs an Apple icon file:

   ```bash
   for size in 16 32 64 128 256 512; do
     sips -z $size $size resources/app_icon.png --out "$ICONSET/icon_${size}x${size}.png"
     double=$((size * 2))
     sips -z $double $double resources/app_icon.png --out "$ICONSET/icon_${size}x${size}@2x.png"
   done
   iconutil -c icns "$ICONSET" -o "$PWD/build_icon/app_icon.icns"
   ```

2. **The bundle layout is different.** On macOS `jpackage` writes the `.app` **straight into
   `dist/`**, with no folder around it, and the runtime lives inside the bundle:

   ```
   dist/CSE Cover Craft.app/
   └── Contents/
       ├── MacOS/CSE Cover Craft      the executable
       ├── Info.plist
       ├── Resources/CSE Cover Craft.icns
       ├── app/                       the jar and the resources
       └── runtime/Contents/Home/bin/java   the bundled runtime
   ```

3. **The ZIP must keep permissions and symlinks.** Use `ditto`, not `zip`:

   ```bash
   ditto -c -k --sequesterRsrc --keepParent "$RELEASE/CSE Cover Craft" "$ZIP"
   ```

> **`build_macos.sh` has to run on a Mac.** `jpackage` cannot produce a `.app` on Windows or
> Linux. That is why there is a GitHub Actions workflow.

### 6.5 The macOS GitHub Actions workflow

`.github/workflows/macos-release.yml`:

```yaml
name: Build the macOS release

on:
  push:
    branches: [main]
    paths:
      - "src/**"
      - "packaging/**"
      - "resources/**"
      - "build_macos.sh"
      - ".github/workflows/macos-release.yml"
  workflow_dispatch:

jobs:
  build:
    name: Build the macOS app
    runs-on: macos-latest

    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: zulu
          java-version: "17"

      - name: Run the tests
        run: |
          mkdir -p build_test
          find src -name '*.java' > sources.txt
          javac -encoding UTF-8 -d build_test @sources.txt
          rm sources.txt
          find test -name '*.java' > test_sources.txt
          javac -encoding UTF-8 -cp build_test -d build_test @test_sources.txt
          rm test_sources.txt
          java -cp build_test com.ruet.covergen.CoverGenTest
          java -cp build_test com.ruet.covergen.MergeTest
          java -cp build_test com.ruet.covergen.PdfTextTest
          java -cp build_test com.ruet.covergen.PdfPreviewTest
          java -cp build_test com.ruet.covergen.DocxPreviewTest
          java -cp build_test com.ruet.covergen.AppPathsTest

      - name: Build the application
        run: |
          chmod +x build_macos.sh
          ./build_macos.sh

      - uses: actions/upload-artifact@v4
        with:
          name: CSE-Cover-Craft-macos
          path: |
            release/CSE-Cover-Craft-v1.0.0-macos.zip
            release/CSE Cover Craft/
```

Running the tests **inside the workflow** is the point: it proves the code compiles and
behaves on a real Mac before the `.app` is packaged.

---

## 7. Building it all, in order

```bat
:: 1. Does it compile and run?
run.bat

:: 2. Does it still behave?
test.bat

:: 3. Make the JAR
build_jar.bat

:: 4. Put a shortcut on the desktop (optional, for the JAR version)
create_shortcut.bat

:: 5. Build the Windows release
build_exe.bat

:: 6. Commit
git add .
git commit -m "What you changed"
git push
```

On a Mac, or through GitHub Actions:

```bash
chmod +x build_macos.sh
./build_macos.sh
```

---

## 8. Publishing a release

```bash
git tag v1.0.0
git push origin v1.0.0
gh release create v1.0.0 release/CSE-Cover-Craft-v1.0.0.zip --title "CSE Cover Craft v1.0.0" --notes "..."
```

If you do not have `gh` installed, the release can be created through the GitHub web page:
**Releases → Draft a new release → choose the tag → attach the ZIP → Publish release.**

> **Check the uploaded file really is a ZIP.** A multipart upload can store the response
> envelope instead of the archive, and the file will be the right size but will not extract.
> Verify with:
>
> ```powershell
> Add-Type -AssemblyName System.IO.Compression.FileSystem
> $z = [System.IO.Compression.ZipFile]::OpenRead("CSE-Cover-Craft-v1.0.0.zip")
> $z.Entries.Count
> ```
>
> A good ZIP reports hundreds of entries. A broken one reports `0`.

---

## 9. The mistakes that cost the most time

Read these before you start — they are the ones that actually bite.

**1. `Paths.get("")` for the app folder.** Breaks on macOS, where Finder starts the app with
the working directory set to `/`. Use `AppPaths.appDir()`, which reads the JAR's own location.
*This is the single most important rule in the project.*

**2. Forgetting `-encoding UTF-8`.** The source contains `—` and `–`. Without it the compile
fails or the characters come out wrong.

**3. Assuming the working directory is where the program is.** It is not, on any platform, once
the app is launched from a shortcut, a Finder window, or a file manager.

**4. Listing source files one by one on the command line.** It works until the project is big
enough to exceed the Windows command-length limit. Use the `sources.txt` trick.

**5. Hard-coding the Desktop path.** It is usually redirected to OneDrive or another drive.

**6. Putting a path with `&` inside a quoted PowerShell command.** `D:\15.05.25 Don't Delete\Desktop`
breaks it. Pass paths through environment variables.

**7. Forgetting `.lnk`.** Windows `WScript.Shell` refuses to create a shortcut without that
extension, and the error message is not obvious.

**8. Checking the app folder for the resources.** The packaged layout has no `resources/`
folder. The resources are **inside the JAR** and are found through the classpath. The
filesystem path is only a fallback for running from loose files.

**9. Two images with the same name when merging DOCX files.** Rename one part and rewrite the
relationship id, or the cover page silently loses its crest.

**10. Reading a two-byte CID font as single bytes.** Word writes fonts this way. You must map
each code through the `/ToUnicode` CMap or you get garbage.

**11. `--main-jar` naming a JAR that is not inside `--input`.** `jpackage` skips the app
without a clear message.

**12. Assuming a Windows bundle layout works on macOS.** On macOS the `.app` sits directly in
`dist/`, and the runtime is at `Contents/runtime/Contents/Home/bin/java`.

**13. Verifying the release by file size alone.** A corrupt upload can be byte-exact and still
be unopenable. Extract it and count the entries.

---

## 10. Quick reference

| I want to… | Do this |
| --- | --- |
| run the app from source | `run.bat` |
| check nothing is broken | `test.bat` |
| make a runnable JAR | `build_jar.bat` |
| put a shortcut on the desktop | `create_shortcut.bat` |
| build the Windows release | `build_exe.bat` |
| build the macOS release | `./build_macos.sh` (on a Mac) |
| find where user data is saved | `%LOCALAPPDATA%\CSE Cover Craft` on Windows, `~/Library/Application Support/CSE Cover Craft` on macOS |
| change the crest size | `layout/CoverLayout.java` — one place, all three renderers follow |
| change the window title | `ui/CoverPageFrame.java` |
| change the app name | `Main.java`, `build_exe.bat`, `build_macos.sh`, and `Platform.java` |
| add a field to the cover page | `model/CoverPageData.java` → then all three renderers |
