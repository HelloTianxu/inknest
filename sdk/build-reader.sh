#!/bin/sh
# Offline build; temporary compiler output is removed on every exit.
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAR=${JAR:-/opt/homebrew/opt/openjdk@17/bin/jar}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-reader.XXXXXX")
# mktemp's returned existing absolute path is the only cleanup target.
case "$BUILD" in /*/inknest-reader.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"' EXIT HUP INT TERM
"$JAVAC" --release 8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/reader/*.java
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.reader.ReaderBooklet\nImplementation-Version: 1.0\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/reader.jar" "$BUILD/manifest.txt" -C "$BUILD" com -C "$SDK/resources" reader
printf 'Built %s\n' "$SDK/reader.jar"
