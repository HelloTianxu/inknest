#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-words-ai-test.XXXXXX")
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-words-ai-test.*) ;; *) exit 1;; esac
cleanup() {
    trap - EXIT HUP INT TERM
    rm -rf -- "${BUILD:?}"
    test ! -e "$BUILD"
}
trap cleanup EXIT
trap 'exit 130' HUP INT TERM
# Python's local stdlib bounds the whole compilation/test process tree to 50s.
# Every child has a separate group; timeout/interrupt kills and reaps that group.
python3 - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" <<'PY'
import os
import signal
import subprocess
import sys
import time

root, build, javac, java = sys.argv[1:]
deadline = time.monotonic() + 50
child = None

def interrupted(signum, frame):
    raise SystemExit(128 + signum)

for sig in (signal.SIGHUP, signal.SIGINT, signal.SIGTERM):
    signal.signal(sig, interrupted)

def run(command):
    global child
    child = subprocess.Popen(command, start_new_session=True)
    try:
        result = child.wait(timeout=max(0.1, deadline - time.monotonic()))
        if result:
            raise SystemExit(result)
    finally:
        if child.poll() is None:
            os.killpg(child.pid, signal.SIGKILL)
            child.wait()
        # Neither javac nor this test spawns children. Verify the group is gone.
        try:
            os.killpg(child.pid, 0)
        except ProcessLookupError:
            pass
        else:
            os.killpg(child.pid, signal.SIGKILL)
            raise RuntimeError('unexpected surviving test process group')
        child = None

run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', build,
     root + '/sdk/src/com/slisea/words/AiSettings.java',
     root + '/sdk/src/com/slisea/words/EnhancementStore.java',
     root + '/tests/java/com/slisea/words/AiStorageTest.java'])
os.mkdir(build + '/state')
run([java, '-Djava.awt.headless=true', '-Xmx64m', '-cp', build,
     'com.slisea.words.AiStorageTest', build + '/state'])
PY
