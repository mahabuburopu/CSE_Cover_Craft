#!/bin/bash
# Builds the standalone CSE Cover Craft release for macOS.
#
# The result is a folder named "release" with one folder in it:
#
#   release/CSE Cover Craft/CSE Cover Craft.app           - the app, starts straight away
#   release/CSE Cover Craft/Install CSE Cover Craft.app   - the setup
#
# The Java runtime is bundled inside the app, so the person who receives the files
# does not need Java installed at all. The release is zipped into
# "release/CSE-Cover-Craft-v1.0.0-macos.zip", which is what goes onto the GitHub
# Releases page.
#
# This script has to run on a Mac. jpackage cannot build a macOS .app on Windows or
# Linux, so the release is produced by GitHub Actions on a macOS runner, or by
# running this script on a Mac with a JDK 17 or newer installed.
set -euo pipefail
cd "$(dirname "$0")"

RELEASE="$PWD/release"
RUNTIME="$PWD/build_runtime"
SETUP_BUILD="$PWD/build_setup"
PACKAGING="$PWD/packaging"
VERSION="1.0.0"
ZIP="$RELEASE/CSE-Cover-Craft-v${VERSION}-macos.zip"

# The jpackage and jlink tools are not always on the PATH, so they are looked for
# next to the javac that is on the PATH.
JAVA_HOME_BIN=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVA_HOME_BIN="$JAVA_HOME/bin"
else
  JAVA_HOME_BIN="$(dirname "$(command -v javac)")"
fi

JLINK="$JAVA_HOME_BIN/jlink"
JPACKAGE="$JAVA_HOME_BIN/jpackage"
JARTOOL="$JAVA_HOME_BIN/jar"

if [ ! -x "$JLINK" ] || [ ! -x "$JPACKAGE" ]; then
  echo "jlink and jpackage were not found next to javac."
  echo "Install a JDK 17 or newer, or set JAVA_HOME."
  exit 1
fi

echo "=========================================="
echo "   Building CSE Cover Craft for macOS"
echo "=========================================="
echo

echo "[1/7] Compiling the sources..."
rm -rf out_app
mkdir -p out_app
find src -name '*.java' > sources.txt
javac -encoding UTF-8 -d out_app @sources.txt
rm sources.txt
cp -R resources/. out_app/

echo "     Packaging CSE_Cover_Craft.jar..."
rm -f CSE_Cover_Craft.jar
"$JARTOOL" --create --file CSE_Cover_Craft.jar --main-class com.ruet.covergen.Main \
  -C out_app com \
  -C out_app app_icon.ico \
  -C out_app app_icon.png \
  -C out_app courses.tsv \
  -C out_app ruet_logo.ico \
  -C out_app ruet_logo.png \
  -C out_app teachers.tsv
cp CSE_Cover_Craft.jar out_app/CSE_Cover_Craft.jar

echo "[2/7] Trimming the Java runtime..."
# Only the modules the app actually uses are kept, which takes the runtime from
# about 120 MB down to roughly 45 MB.
rm -rf "$RUNTIME"
"$JLINK" --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.net.http,jdk.crypto.ec,jdk.zipfs --strip-debug --no-header-files --no-man-pages --compress=2 --output "$RUNTIME"

echo "[3/7] Building the application..."
rm -rf "$PWD/dist"
# macOS uses .icns for the icon, so the .png is converted first.
rm -rf "$PWD/build_icon"
mkdir -p "$PWD/build_icon"
ICONSET="$PWD/build_icon/app_icon.iconset"
mkdir -p "$ICONSET"
for size in 16 32 64 128 256 512; do
  sips -z $size $size resources/app_icon.png --out "$ICONSET/icon_${size}x${size}.png" > /dev/null
  double=$((size * 2))
  sips -z $double $double resources/app_icon.png --out "$ICONSET/icon_${size}x${size}@2x.png" > /dev/null
done
iconutil -c icns "$ICONSET" -o "$PWD/build_icon/app_icon.icns"

"$JPACKAGE" --type app-image --name "CSE Cover Craft" --app-version "$VERSION" --vendor "RUET CSE" --description "CSE Cover Craft - RUET lab report cover page generator" --icon "$PWD/build_icon/app_icon.icns" --runtime-image "$RUNTIME" --input "$PWD/out_app" --main-jar "CSE_Cover_Craft.jar" --dest "$PWD/dist"
if [ ! -d "$PWD/dist/CSE Cover Craft.app" ]; then
  echo "Could not build the application."
  echo "The dist folder holds:"
  find "$PWD/dist" -maxdepth 2 2>/dev/null || true
  exit 1
fi

echo "[4/7] Building the setup program..."
rm -rf "$SETUP_BUILD"
mkdir -p "$SETUP_BUILD/classes"
javac -encoding UTF-8 -d "$SETUP_BUILD/classes" "$PACKAGING/setup/com/ruet/covergen/setup/SetupWindow.java" "$PACKAGING/setup/com/ruet/covergen/setup/Platform.java"
mkdir -p "$SETUP_BUILD/app"
cp -R "$SETUP_BUILD/classes/." "$SETUP_BUILD/app/"
"$JARTOOL" --create --file "$SETUP_BUILD/app/CSE_Cover_Craft_Setup.jar" --main-class com.ruet.covergen.setup.SetupWindow -C "$SETUP_BUILD/app" com
rm -rf "$PWD/dist_setup"
"$JPACKAGE" --type app-image --name "Install CSE Cover Craft" --app-version "$VERSION" --vendor "RUET CSE" --description "Setup for CSE Cover Craft" --icon "$PWD/build_icon/app_icon.icns" --runtime-image "$RUNTIME" --input "$SETUP_BUILD/app" --main-jar "CSE_Cover_Craft_Setup.jar" --dest "$PWD/dist_setup"
if [ ! -d "$PWD/dist_setup/Install CSE Cover Craft.app" ]; then
  echo "Could not build the setup program."
  echo "The dist_setup folder holds:"
  find "$PWD/dist_setup" -maxdepth 2 2>/dev/null || true
  exit 1
fi

echo "[5/7] Putting the two together..."
rm -rf "$RELEASE"
mkdir -p "$RELEASE/CSE Cover Craft"
cp -R "$PWD/dist/CSE Cover Craft.app" "$RELEASE/CSE Cover Craft/"
cp -R "$PWD/dist_setup/Install CSE Cover Craft.app" "$RELEASE/CSE Cover Craft/"

echo "[6/7] Checking the result..."
if [ ! -x "$RELEASE/CSE Cover Craft/CSE Cover Craft.app/Contents/MacOS/CSE Cover Craft" ]; then
  echo "The application is missing its main program."
  exit 1
fi
# The bundled runtime sits inside the bundle. On macOS jlink makes it a small
# bundle of its own, so the java program is a bit further down the tree.
if ! find "$RELEASE/CSE Cover Craft/CSE Cover Craft.app/Contents/runtime" -name java -type f 2>/dev/null | grep -q java; then
  echo "The bundled runtime is missing from the release."
  find "$RELEASE/CSE Cover Craft/CSE Cover Craft.app/Contents" -maxdepth 3 2>/dev/null || true
  exit 1
fi

echo "[7/7] Packaging the release zip..."
rm -f "$ZIP"
# ditto keeps the permissions and the symlinks inside the .app bundle, which
# the plain zip command does not.
ditto -c -k --sequesterRsrc --keepParent "$RELEASE/CSE Cover Craft" "$ZIP"

echo
echo "=========================================="
echo "   Done."
echo "=========================================="
echo
echo "   App   : $RELEASE/CSE Cover Craft/CSE Cover Craft.app"
echo "   Setup : $RELEASE/CSE Cover Craft/Install CSE Cover Craft.app"
echo "   Zip   : $ZIP"
echo
echo "   Upload the zip to the GitHub Releases page of this repository."
