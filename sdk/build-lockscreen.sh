#!/bin/sh
# Build locally using the existing Kindle framework jars; no network or device changes.
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
BUILD="$SDK/build-lockscreen"
mkdir -p "$BUILD"
/opt/homebrew/opt/openjdk@17/bin/javac --release 8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/lockscreen/*.java
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.lockscreen.LockscreenBooklet\nImplementation-Version: 1.0\n\n' > "$SDK/manifest-lockscreen.txt"
/opt/homebrew/opt/openjdk@17/bin/jar cfm "$SDK/lockscreen.jar" "$SDK/manifest-lockscreen.txt" -C "$BUILD" . -C "$SDK/resources" lockscreen
printf 'Built %s\n' "$SDK/lockscreen.jar"
