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

echo.
echo --- Running MergeTest ---
java -cp build_test com.ruet.covergen.MergeTest
if errorlevel 1 (
    echo MergeTest FAILED.
    exit /b 1
)

echo.
echo --- Running PdfTextTest ---
java -cp build_test com.ruet.covergen.PdfTextTest
if errorlevel 1 (
    echo PdfTextTest FAILED.
    exit /b 1
)

echo.
echo --- Running PdfPreviewTest ---
java -cp build_test com.ruet.covergen.PdfPreviewTest
if errorlevel 1 (
    echo PdfPreviewTest FAILED.
    exit /b 1
)

echo.
echo --- Running DocxPreviewTest ---
java -cp build_test com.ruet.covergen.DocxPreviewTest
if errorlevel 1 (
    echo DocxPreviewTest FAILED.
    exit /b 1
)

echo.
echo --- Running AppPathsTest ---
java -cp build_test com.ruet.covergen.AppPathsTest
if errorlevel 1 (
    echo AppPathsTest FAILED.
    exit /b 1
)

echo.
echo All test suites passed.
if exist build_test rmdir /s /q build_test
exit /b 0
