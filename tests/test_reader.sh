#!/bin/sh
# Standalone tests: existing JDK only, no proprietary SDK/network needed.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-reader-test.XXXXXX")
case "$BUILD" in /*/inknest-reader-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
"$JAVAC" --release 8 -d "$BUILD" "$ROOT/sdk/src/com/slisea/reader/BookStore.java" "$ROOT/sdk/src/com/slisea/reader/BookReceiver.java" "$ROOT/sdk/src/com/slisea/reader/NativeBookUri.java" "$ROOT/tests/java/com/slisea/reader/BookReceiverTest.java" "$ROOT/tests/java/com/slisea/reader/NativeBookUriTest.java" "$ROOT/tests/java/com/slisea/reader/BookManagementTest.java" "$ROOT/tests/java/com/slisea/reader/BookStreamingTest.java"
"$JAVA" -cp "$BUILD" com.slisea.reader.BookReceiverTest
"$JAVA" -cp "$BUILD" com.slisea.reader.NativeBookUriTest
"$JAVA" -cp "$BUILD" com.slisea.reader.BookManagementTest
"$JAVA" -Xmx64m -cp "$BUILD" com.slisea.reader.BookStreamingTest
