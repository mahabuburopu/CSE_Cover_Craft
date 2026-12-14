@echo off
rem Creates a desktop shortcut for CSE Cover Craft.
rem The shortcut starts the packaged jar with javaw, so no console window appears.
rem Pass a target folder as the first argument to put the shortcut somewhere else.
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

rem Find javaw next to the java on the PATH, so the shortcut never opens a console window.
set "JAVAW="
for %%I in (javaw.exe) do set "JAVAW=%%~$PATH:I"

if "%JAVAW%"=="" (
    echo javaw.exe was not found on the PATH.
    echo Install a JDK or add its bin folder to the PATH.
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
