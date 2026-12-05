#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-words-ui.XXXXXX")
case "$BUILD" in /*/inknest-words-ui.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT HUP INT TERM
"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD" "$ROOT/sdk/src/com/slisea/words/WordDictionary.java" "$ROOT/sdk/src/com/slisea/words/LearningStore.java" "$ROOT/sdk/src/com/slisea/words/SavedWordsView.java" "$ROOT/sdk/src/com/slisea/words/MarkdownView.java" "$ROOT/sdk/src/com/slisea/words/WordsPanel.java" "$ROOT/sdk/src/com/slisea/words/AiSettings.java" "$ROOT/sdk/src/com/slisea/words/EnhancementStore.java" "$ROOT/sdk/src/com/slisea/words/AiClient.java" "$ROOT/sdk/src/com/slisea/words/ChatReplay.java" "$ROOT/sdk/src/com/slisea/words/AiPrompt.java" "$ROOT/sdk/src/com/slisea/words/JsonCodec.java" "$ROOT/tests/java/com/slisea/words/WordsPanelTest.java"
"$JAVA" -Djava.awt.headless=true -Xmx64m -cp "$BUILD" com.slisea.words.WordsPanelTest "$ROOT/sdk/word-data" "$@"
