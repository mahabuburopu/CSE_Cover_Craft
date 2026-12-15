# CSE Cover Craft
The students of RUET CSE can easyly make their own cover page as their wish with merging their required files.

> **Want to build this yourself?** [HOW_IT_WAS_BUILT.md](HOW_IT_WAS_BUILT.md) walks through the
> whole project from an empty folder: which file to create first, what each one depends on, how
> to run and test it, and how to package the Windows and macOS releases.

## Features

- **Cover page generator** — a single-page A4 RUET Lab Report / Assignment cover page, exported as
  Word (`.docx`) or PDF. The crest size and the vertical rhythm are shared by the DOCX renderer, the
  PDF renderer and the live Swing preview through `layout/CoverLayout.java`, so the preview always
  matches the exported document. The university name at the top of the page already says which
  department the report belongs to, so the department is not repeated on the page; only the
  teacher's own department is shown, in the *Submitted to* block.
- **File attachment** — pick one or more existing files (`.docx` or `.pdf`) to merge the cover page into.
  The attached files are not previewed: they are merged as they are, so the crest, the headers, the
  tables and the page breaks stay exactly where the original documents put them.
  - Every attached file is listed in the *Attached Files* table with its serial number, its file
    name and the address it was taken from, so the user can see exactly what is going to be merged.
    The rows keep the order the files were attached in, because that is the order they are merged in.
    A single row can be removed, or all of them at once.
  - A Word report is merged as a Word document, with the generated cover page in front of it on its
    own page.
  - A PDF report is merged as a PDF, keeping the embedded pictures (the crest), the coloured
    banners, the stroked boxes and the rules, and keeping the colour and the position of its
    text. Two-byte CID fonts and the `/ToUnicode` maps are decoded, so a report saved by Word keeps
    its real text instead of garbage.
- **Merged export** — *Save Merged Report...* puts the generated cover page in front of the attached
  files and writes the result under the first file's own file name. The original files are never
  overwritten: when the target would collide with one of them, a `_with_cover` suffix is used.

## Download and install

The release ZIP needs nothing but Windows - **no Git, no JDK and no Java installation** are
required. The Java runtime is bundled inside the ZIP.

### Windows

**Direct link:** <https://github.com/mahabuburopu/CSE_Cover_Craft/releases/latest>

1. Open the **Releases** page of the repository on GitHub.
2. Download **`CSE-Cover-Craft-v1.0.0.zip`** (the release asset).
3. Extract the ZIP. Windows puts the contents into a new folder - pick any name you like, but
   keep it, because the program and its bundled runtime live side by side inside it.

   After extracting, the folder looks like this:

   ```
   CSE-Cover-Craft-v1.0.0\
     ├─ CSE Cover Craft.exe            <- the app, just double-click it
     ├─ Install CSE Cover Craft.exe    <- the optional setup
     ├─ app\                           <- the application files
     └─ runtime\                       <- the bundled Java runtime
   ```

Then pick either journey:

### Option 1 - portable (no installation)

Double-click **`CSE Cover Craft.exe`** inside the extracted folder. The program starts straight
away. Keep the folder wherever you like, and move it whenever you want - the whole folder is the
program, so never move the `.exe` out of it on its own.

### Option 2 - install it

Double-click **`Install CSE Cover Craft.exe`** inside the same folder. The setup window lets you:

- pick the folder to install into (`Browse...` opens a folder chooser),
- create a **desktop shortcut** (on by default),
- add it to the **Start Menu** (on by default).

Press **Install** and wait for the progress bar to finish. The installed folder then holds only the
application itself - the setup program is not copied - and the shortcuts point at the installed
`CSE Cover Craft.exe`.

### macOS

The macOS build is made by `build_macos.sh`, which has to run on a Mac: `jpackage` cannot
produce a `.app` bundle on Windows or Linux. The GitHub workflow in
`.github/workflows/macos-release.yml` runs it on a macOS runner on every push to `main`.

1. Download **`CSE-Cover-Craft-v1.0.0-macos.zip`** from the Releases page.
2. Extract it. You get a `CSE Cover Craft` folder holding `CSE Cover Craft.app` and
   `Install CSE Cover Craft.app`.
3. Move `CSE Cover Craft.app` to your **Applications** folder and open it. macOS will ask
   whether it may open an app that came from the internet: choose **Open** once, then it is
   allowed from now on.

Or run `Install CSE Cover Craft.app` instead, which copies the program to
`~/Applications/CSE Cover Craft`, puts a launcher on the desktop and adds it to the
Applications folder.

The Java runtime is bundled in the app, so Java is not needed on the Mac either.

## Build and run

```
run.bat              # compile into out_app\ and launch the GUI
test.bat             # compile and run all six test suites
build_jar.bat        # package the app as CSE_Cover_Craft.jar
create_shortcut.bat  # put a "CSE Cover Craft" shortcut on the desktop
build_exe.bat        # build the whole Windows release into release\
build_macos.sh       # build the whole macOS release into release\ (run on a Mac)
```

The application is pure Java with **no external dependencies** — the PDF parser, the PDF merger, the
DOCX merger and the document renderers are implemented from scratch on top of the JDK.

`build_exe.bat` needs a JDK 17+ on the machine (only to build; the produced release does not). It
trims a runtime with `jlink`, packages it with `jpackage`, adds the setup program, merges the two
into one folder and writes `release\CSE-Cover-Craft-v1.0.0.zip`, which is the file uploaded to the
GitHub Release.

## Layout

| Path | Purpose |
| --- | --- |
| `src/com/ruet/covergen/generator/` | Cover page renderers for DOCX and PDF |
| `src/com/ruet/covergen/layout/` | Shared cover page metrics |
| `src/com/ruet/covergen/merge/` | PDF parsing/merging, DOCX merging, report attachment |
| `src/com/ruet/covergen/ui/` | Swing window, cover preview and the attached files table |
| `packaging/setup/` | The `CSE Cover Craft Setup` installer window (Swing) |
| `test/com/ruet/covergen/` | `CoverGenTest` (cover page), `MergeTest` (attachment and merge), `PdfTextTest` (CID font decoding), `PdfPreviewTest` (PDF preview) and `DocxPreviewTest` (Word preview) |
