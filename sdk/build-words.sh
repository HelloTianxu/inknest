#!/bin/sh
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAR=${JAR:-/opt/homebrew/opt/openjdk@17/bin/jar}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-words-build.XXXXXX")
case "$BUILD" in /*/inknest-words-build.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
# Compile against Java 8 core signatures first. AGUI checking below must never
# overwrite these classes with JDK17 covariant ByteBuffer descriptors.
"$JAVAC" --release 8 -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$SDK"/src/com/slisea/words/*.java
if [ -f "$SDK/lib/agui.jar" ]; then
 mkdir "$BUILD/agui-check"
 "$JAVAC" -source 8 -target 8 -Xbootclasspath/p:"$SDK/lib/agui.jar" -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD/agui-check" "$SDK"/src/com/slisea/words/*.java
fi
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.words.WordsBooklet\nImplementation-Version: 1.0\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/words.jar" "$BUILD/manifest.txt" -C "$BUILD" com
printf 'Built %s (dictionary is separate; see scripts/build_word_dictionary.py)\n' "$SDK/words.jar"
