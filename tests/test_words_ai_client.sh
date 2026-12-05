#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-words-ai-test.XXXXXX")
case "$BUILD" in /*/inknest-words-ai-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"' EXIT HUP INT TERM
# Production compiles against the Java 8 API, not just Java 8 bytecode.
# The localhost test harness separately needs JDK HttpServer (not part of release 8 APIs).
python3 - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" <<'PY'
import os
import signal
import subprocess
import sys
root, build, javac, java = sys.argv[1:]

def interrupted(signum, frame):
    raise SystemExit(128 + signum)

signal.signal(signal.SIGTERM, interrupted)
signal.signal(signal.SIGHUP, interrupted)
signal.signal(signal.SIGINT, interrupted)

def run(command, timeout):
    process = subprocess.Popen(command, start_new_session=True)
    try:
        status = process.wait(timeout=timeout)
        if status:
            raise SystemExit(status)
    finally:
        if process.poll() is None:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait()
        # The group was created by this test and must leave no children behind.
        try:
            os.killpg(process.pid, 0)
        except ProcessLookupError:
            pass
        else:
            os.killpg(process.pid, signal.SIGKILL)
            raise SystemExit('Test subprocess left child processes behind')

sources = ['AiSettings', 'JsonCodec', 'AiPrompt', 'AiClient','ChatReplay']
run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', build] +
    [os.path.join(root, 'sdk/src/com/slisea/words', name + '.java') for name in sources], 10)
run([javac, '-source', '8', '-target', '8', '-Xlint:-options', '-encoding', 'UTF-8',
     '-cp', build, '-d', build, os.path.join(root, 'tests/java/com/slisea/words/AiClientTest.java')], 10)
run([java, '-Djava.awt.headless=true', '-Xmx64m', '-cp', build, 'com.slisea.words.AiClientTest'], 30)
PY
