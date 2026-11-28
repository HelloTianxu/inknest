#!/bin/sh
# Build only: no deployment/reload, reuse local dependencies.
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAR=${JAR:-/opt/homebrew/opt/openjdk@17/bin/jar}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-home-build.XXXXXX")
case "$BUILD" in /*/inknest-home-build.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
if [ -f "$SDK/lib/agui.jar" ]; then
    "$JAVAC" -source 8 -target 8 -Xbootclasspath/p:"$SDK/lib/agui.jar" -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/home/*.java
else
    "$JAVAC" --release 8 -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/home/*.java
fi
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.home.HomeBooklet\nImplementation-Version: 1.1\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/home.jar" "$BUILD/manifest.txt" -C "$BUILD" com
printf 'Built %s\n' "$SDK/home.jar"
