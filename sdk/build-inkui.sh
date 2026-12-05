#!/bin/sh
# Build standalone com.slisea.inkui component library jar (Java 8 compatible).
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$SDK/.." && pwd)
JAVAC=${JAVAC:-$(command -v /opt/homebrew/opt/openjdk@17/bin/javac || command -v javac)}
JAR=${JAR:-$(command -v /opt/homebrew/opt/openjdk@17/bin/jar || command -v jar)}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-inkui-build.XXXXXX")
case "$BUILD" in /*/inknest-inkui-build.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM

mkdir -p "$BUILD/classes"
find "$SDK/src/com/slisea/inkui" "$ROOT/third_party/commonmark-java/src" -name '*.java' > "$BUILD/sources.txt"

if [ -f "$SDK/lib/agui.jar" ] && [ -f "$ROOT/.cache/kindle-runtime/rt.jar" ]; then
    "$JAVAC" -source 8 -target 8 \
      -bootclasspath "$ROOT/.cache/kindle-runtime/rt.jar:$SDK/lib/agui.jar" \
      -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"
elif [ -f "$SDK/lib/agui.jar" ]; then
    "$JAVAC" -source 8 -target 8 -Xbootclasspath/p:"$SDK/lib/agui.jar" \
      -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"
else
    "$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"
fi

mkdir -p "$BUILD/classes/org/commonmark/internal/util"
cp "$ROOT/third_party/commonmark-java/src/org/commonmark/internal/util/entities.properties" \
   "$BUILD/classes/org/commonmark/internal/util/"

printf 'Manifest-Version: 1.0\nImplementation-Title: InkUI\nImplementation-Version: 1.0\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/inkui.jar" "$BUILD/manifest.txt" -C "$BUILD/classes" com -C "$BUILD/classes" org
printf 'Built %s\n' "$SDK/inkui.jar"
