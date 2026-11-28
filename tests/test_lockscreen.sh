#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
T=$(mktemp -d /tmp/kindle-photo-ut.XXXXXX)
# T is mktemp's verified, literal prefix-scoped directory; remove on every exit.
case "$T" in /tmp/kindle-photo-ut.*) ;; *) exit 1;; esac
trap 'rm -rf "$T"' EXIT HUP INT TERM
/opt/homebrew/opt/openjdk@17/bin/javac --release 8 -d "$T" "$ROOT/sdk/src/com/slisea/lockscreen/PhotoStore.java" "$ROOT/sdk/src/com/slisea/lockscreen/PhotoReceiver.java" "$ROOT/sdk/src/com/slisea/lockscreen/NativeScreensaver.java" "$ROOT/tests/java/com/slisea/lockscreen/PhotoReceiverTest.java"
/opt/homebrew/opt/openjdk@17/bin/java -Djava.awt.headless=true -cp "$T" com.slisea.lockscreen.PhotoReceiverTest
