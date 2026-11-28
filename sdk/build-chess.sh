#!/bin/sh
# Reuse the local JDK and Kindle framework; no network or SDK downloads.
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAR=${JAR:-/opt/homebrew/opt/openjdk@17/bin/jar}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chess-build.XXXXXX")
case "$BUILD" in /*/inknest-chess-build.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
# Kindle AGUI omits desktop Swing APIs. Prefer its real bootstrap signatures.
if [ -f "$SDK/lib/agui.jar" ]; then
    "$JAVAC" -source 8 -target 8 -Xbootclasspath/p:"$SDK/lib/agui.jar" -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/chess/*.java
else
    "$JAVAC" --release 8 -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/chess/*.java
    printf 'Warning: agui.jar absent; desktop compilation cannot verify Kindle Swing subset.\n'
fi
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.chess.ChessBooklet\nImplementation-Version: 1.0\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/chess.jar" "$BUILD/manifest.txt" -C "$BUILD" com
printf 'Built %s\n' "$SDK/chess.jar"
