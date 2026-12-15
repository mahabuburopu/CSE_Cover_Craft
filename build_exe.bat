@echo off
rem Builds the standalone CSE Cover Craft release.
rem
rem The result is a folder named "release" with one folder in it:
rem
rem   release\CSE Cover Craft\CSE Cover Craft.exe         - the app, starts straight away
rem   release\CSE Cover Craft\Install CSE Cover Craft.exe - the setup, asks whether to
rem                                                          put a shortcut on the desktop
rem
rem The Java runtime is bundled inside the app, so the person who receives the files
rem does not need Java installed at all. The release is zipped into
rem "release\CSE-Cover-Craft-v<version>.zip", which is what goes onto the GitHub
rem Releases page.
setlocal
cd /d "%~dp0"

set "RELEASE=%~dp0release"
set "RUNTIME=%~dp0build_runtime"
set "SETUP_BUILD=%~dp0build_setup"
set "PACKAGING=%~dp0packaging"
rem The version is part of the zip name so the uploaded asset can be told apart
rem from older releases, e.g. "CSE-Cover-Craft-v1.0.0.zip".
set "VERSION=1.0.0"
set "ZIP=%RELEASE%\CSE-Cover-Craft-v%VERSION%.zip"

rem The jpackage and jlink tools are not always on the PATH, so they are looked for
rem next to the javac that is on the PATH.
set "JAVAC="
for %%I in (javac.exe) do set "JAVAC=%%~$PATH:I"

if "%JAVAC%"=="" (
    echo javac.exe was not found on the PATH.
    echo Install a JDK 17 or newer, or add its bin folder to the PATH.
    exit /b 1
)

for %%I in ("%JAVAC%") do set "JDK_BIN=%%~dpI"
set "JPACKAGE=%JDK_BIN%jpackage.exe"
set "JLINK=%JDK_BIN%jlink.exe"
set "JARTOOL=%JDK_BIN%jar.exe"

if not exist "%JPACKAGE%" (
    echo jpackage.exe was not found next to javac.exe.
    echo A full JDK is needed, not just a JRE.
    exit /b 1
)

echo ==========================================
echo    Building CSE Cover Craft
echo ==========================================
echo.

echo [1/7] Compiling the sources...
if not exist out_app mkdir out_app
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -d out_app @sources.txt
if errorlevel 1 (
    echo Compilation failed.
    del sources.txt
    exit /b 1
)
del sources.txt
xcopy /y /q resources\* out_app\ >nul
copy /y CSE_Cover_Craft.jar out_app\CSE_Cover_Craft.jar >nul

echo [2/7] Trimming the Java runtime...
rem Only the modules the app actually uses are kept, which takes the runtime from
rem about 120 MB down to roughly 45 MB.
if exist "%RUNTIME%" rmdir /s /q "%RUNTIME%"
"%JLINK%" --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.net.http,jdk.crypto.ec,jdk.zipfs --strip-debug --no-header-files --no-man-pages --compress=2 --output "%RUNTIME%"
if errorlevel 1 (
    echo Could not build the trimmed runtime.
    exit /b 1
)

echo [3/7] Building the application...
if exist "%~dp0dist" rmdir /s /q "%~dp0dist"
"%JPACKAGE%" --type app-image --name "CSE Cover Craft" --app-version "1.0" --vendor "RUET CSE" --description "CSE Cover Craft - RUET lab report cover page generator" --icon "%~dp0resources\app_icon.ico" --runtime-image "%RUNTIME%" --input "%~dp0out_app" --main-jar "CSE_Cover_Craft.jar" --dest "%~dp0dist"
if errorlevel 1 (
    echo Could not build the application.
    exit /b 1
)

echo [4/7] Building the setup program...
if exist "%SETUP_BUILD%" rmdir /s /q "%SETUP_BUILD%"
mkdir "%SETUP_BUILD%\classes"
javac -encoding UTF-8 -d "%SETUP_BUILD%\classes" "%PACKAGING%\setup\com\ruet\covergen\setup\SetupWindow.java" "%PACKAGING%\setup\com\ruet\covergen\setup\Platform.java"
if errorlevel 1 (
    echo Could not compile the setup program.
    exit /b 1
)
mkdir "%SETUP_BUILD%\app"
xcopy /y /q /e "%SETUP_BUILD%\classes" "%SETUP_BUILD%\app\" >nul
"%JARTOOL%" --create --file "%SETUP_BUILD%\app\CSE_Cover_Craft_Setup.jar" --main-class com.ruet.covergen.setup.SetupWindow -C "%SETUP_BUILD%\app" com
if errorlevel 1 (
    echo Could not package the setup program.
    exit /b 1
)
if exist "%~dp0dist_setup" rmdir /s /q "%~dp0dist_setup"
"%JPACKAGE%" --type app-image --name "Install CSE Cover Craft" --app-version "1.0" --vendor "RUET CSE" --description "Setup for CSE Cover Craft" --icon "%~dp0resources\app_icon.ico" --runtime-image "%RUNTIME%" --input "%SETUP_BUILD%\app" --main-jar "CSE_Cover_Craft_Setup.jar" --dest "%~dp0dist_setup"
if errorlevel 1 (
    echo Could not build the setup program.
    exit /b 1
)

echo [5/7] Putting the release together...
if exist "%RELEASE%" rmdir /s /q "%RELEASE%"
mkdir "%RELEASE%"
xcopy /y /q /e "%~dp0dist\CSE Cover Craft" "%RELEASE%\CSE Cover Craft\" >nul

rem The setup program shares the runtime of the application, so the whole release stays
rem small instead of carrying two copies of the Java runtime.
copy /y "%~dp0dist_setup\Install CSE Cover Craft\app\CSE_Cover_Craft_Setup.jar" "%RELEASE%\CSE Cover Craft\app\" >nul
copy /y "%~dp0dist_setup\Install CSE Cover Craft\Install CSE Cover Craft.exe" "%RELEASE%\CSE Cover Craft\" >nul
copy /y "%~dp0dist_setup\Install CSE Cover Craft\app\Install CSE Cover Craft.cfg" "%RELEASE%\CSE Cover Craft\app\" >nul

echo [6/7] Checking the release...
if not exist "%RELEASE%\CSE Cover Craft\CSE Cover Craft.exe" (
    echo The application is missing from the release.
    exit /b 1
)
if not exist "%RELEASE%\CSE Cover Craft\Install CSE Cover Craft.exe" (
    echo The setup program is missing from the release.
    exit /b 1
)
if not exist "%RELEASE%\CSE Cover Craft\runtime\bin\java.exe" (
    echo The bundled runtime is missing from the release.
    exit /b 1
)

echo [7/7] Packaging the release zip...
if exist "%ZIP%" del "%ZIP%"
rem Compress-Archive is not used here: it prints a long progress bar that drowns the
rem build log, and it cannot store files larger than 2 GB.
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "Add-Type -AssemblyName System.IO.Compression.FileSystem; [System.IO.Compression.ZipFile]::CreateFromDirectory('%RELEASE%\CSE Cover Craft', '%ZIP%')"
if errorlevel 1 (
    echo Could not create the zip.
    exit /b 1
)

echo.
echo ==========================================
echo    Done.
echo ==========================================
echo.
echo    App   : %RELEASE%\CSE Cover Craft\CSE Cover Craft.exe
echo    Setup : %RELEASE%\CSE Cover Craft\Install CSE Cover Craft.exe
echo    Zip   : %ZIP%
echo.
echo    Upload the zip to the GitHub Releases page of this repository.
endlocal
