@echo off
rem Builds the CSE Cover Craft jar from the current sources and resources.
rem The jar holds the compiled classes plus the logo and catalog files, so it can be
rem run on its own with: java -jar CSE_Cover_Craft.jar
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
