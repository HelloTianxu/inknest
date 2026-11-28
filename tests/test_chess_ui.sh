#!/bin/sh
# Production Swing board tests and optional PNG evidence; no proprietary SDK.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chess-ui.XXXXXX")
case "$BUILD" in /*/inknest-chess-ui.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD" "$ROOT/sdk/src/com/slisea/chess/ChessGame.java" "$ROOT/sdk/src/com/slisea/chess/ChessAI.java" "$ROOT/sdk/src/com/slisea/chess/ChessSave.java" "$ROOT/sdk/src/com/slisea/chess/ChessPanel.java" "$ROOT/tests/java/com/slisea/chess/ChessPanelTest.java"
"$JAVA" -Djava.awt.headless=true -Xmx64m -cp "$BUILD" com.slisea.chess.ChessPanelTest "$@"
