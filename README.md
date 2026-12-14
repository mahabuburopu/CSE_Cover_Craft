# CSE Cover Craft
The students of RUET CSE can easyly make their own cover page as their wish with merging their required files.

## Features

- **Cover page generator** — a single-page A4 RUET Lab Report / Assignment cover page, exported as
  Word (`.docx`) or PDF. The crest size and the vertical rhythm are shared by the DOCX renderer, the
  PDF renderer and the live Swing preview through `layout/CoverLayout.java`, so the preview always
  matches the exported document.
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

## Build and run

```
run.bat          # compile into out_app\ and launch the GUI
test.bat         # compile and run all five test suites
```

The application is pure Java with **no external dependencies** — the PDF parser, the PDF merger, the
DOCX merger and the document renderers are implemented from scratch on top of the JDK.

## Layout

| Path | Purpose |
| --- | --- |
| `src/com/ruet/covergen/generator/` | Cover page renderers for DOCX and PDF |
| `src/com/ruet/covergen/layout/` | Shared cover page metrics |
| `src/com/ruet/covergen/merge/` | PDF parsing/merging, DOCX merging, report attachment |
| `src/com/ruet/covergen/ui/` | Swing window, cover preview and the attached files table |
| `test/com/ruet/covergen/` | `CoverGenTest` (cover page), `MergeTest` (attachment and merge), `PdfTextTest` (CID font decoding), `PdfPreviewTest` (PDF preview) and `DocxPreviewTest` (Word preview) |
