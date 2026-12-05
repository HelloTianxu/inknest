#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}

BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inkui-test.XXXXXX")
case "$BUILD" in /*/inkui-test.*) ;; *) exit 1 ;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM

find "$ROOT/sdk/src/com/slisea/inkui" "$ROOT/third_party/commonmark-java/src" "$ROOT/tests/java/com/slisea/inkui" \
  -name '*.java' > "$BUILD/sources.txt"

"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"
cp "$ROOT/third_party/commonmark-java/src/org/commonmark/internal/util/entities.properties" \
   "$BUILD/classes/org/commonmark/internal/util/" 2>/dev/null || {
  mkdir -p "$BUILD/classes/org/commonmark/internal/util"
  cp "$ROOT/third_party/commonmark-java/src/org/commonmark/internal/util/entities.properties" \
     "$BUILD/classes/org/commonmark/internal/util/"
}

if [ -f "$ROOT/sdk/lib/agui.jar" ] && [ -f "$ROOT/.cache/kindle-runtime/rt.jar" ]; then
  mkdir -p "$BUILD/agui-check"
  "$JAVAC" -source 8 -target 8 \
    -bootclasspath "$ROOT/.cache/kindle-runtime/rt.jar:$ROOT/sdk/lib/agui.jar" \
    -encoding UTF-8 -d "$BUILD/agui-check" @"$BUILD/sources.txt"
fi

"$JAVA" -Xmx32m -Djava.awt.headless=true -cp "$BUILD/classes" com.slisea.inkui.InkUiTest
