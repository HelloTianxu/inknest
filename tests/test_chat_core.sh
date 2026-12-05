#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chat-core.XXXXXX")
# Resolve and verify our unique absolute temporary directory before registering teardown.
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-chat-core.*) ;; *) exit 1;; esac
cleanup() { rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"; }
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
python3 - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" <<'PY'
import os
import signal
import subprocess
import sys
import time
root, build, javac, java = sys.argv[1:]
deadline = time.monotonic() + 50

def interrupted(signum, frame):
    raise SystemExit(128 + signum)
for sig in (signal.SIGTERM, signal.SIGHUP, signal.SIGINT):
    signal.signal(sig, interrupted)

def run(command):
    process = subprocess.Popen(command, start_new_session=True)
    try:
        status = process.wait(timeout=max(.1, min(15, deadline-time.monotonic())))
        if status:
            raise SystemExit(status)
    finally:
        if process.poll() is None:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait(timeout=2)
        try:
            os.killpg(process.pid, 0)
        except ProcessLookupError:
            pass
        else:
            os.killpg(process.pid, signal.SIGKILL)
            # A group surviving its leader is a test defect, not a successful cleanup.
            raise SystemExit('Test subprocess left descendants; killed process group')

words = ['AiSettings', 'JsonCodec', 'AiPrompt', 'AiClient','ChatReplay']
run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', build] +
    [os.path.join(root, 'sdk/src/com/slisea/words', name+'.java') for name in words] +
    [os.path.join(root, 'sdk/src/com/slisea/chat/ChatStore.java')])
run([javac, '-source', '8', '-target', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-cp', build, '-d', build] +
    [os.path.join(root, 'tests/java/com/slisea', path) for path in ['chat/ChatStoreTest.java', 'words/AiChatTest.java']])
run([java, '-Xmx64m', '-cp', build, 'com.slisea.chat.ChatStoreTest', build])
run([java, '-Xmx64m', '-cp', build, 'com.slisea.words.AiChatTest', build])
print('PASS bounded chat suite, child groups reaped; temporary cleanup checked by exit trap')
PY
