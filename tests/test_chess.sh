#!/bin/sh
# Standalone pure Java 8 rules/AI tests. Existing JDK only; no network or proprietary SDK.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chess-test.XXXXXX")
case "$BUILD" in /*/inknest-chess-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"' EXIT
trap 'exit 130' HUP INT TERM
"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD" \
    "$ROOT/sdk/src/com/slisea/chess/ChessGame.java" \
    "$ROOT/sdk/src/com/slisea/chess/ChessAI.java" \
    "$ROOT/tests/java/com/slisea/chess/ChessRulesTest.java"
"$JAVA" -Xmx64m -cp "$BUILD" com.slisea.chess.ChessRulesTest
