#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-home-test.XXXXXX")
case "$BUILD" in /*/inknest-home-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD" "$ROOT/sdk/src/com/slisea/home/MemoryStats.java" "$ROOT/sdk/src/com/slisea/home/MonitorRow.java" "$ROOT/tests/java/com/slisea/home/HomeMonitorTest.java"
"$JAVA" -Djava.awt.headless=true -Xmx64m -cp "$BUILD" com.slisea.home.HomeMonitorTest
