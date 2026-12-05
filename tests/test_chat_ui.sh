#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
PYTHON=${PYTHON:-python3}
# Optional: sh tests/test_chat_ui.sh /absolute/preview-output
# Previews are requested deliverables, never placed in the disposable test state.
if [ "$#" -gt 1 ]; then printf 'usage: %s [preview-output-directory]\n' "$0" >&2; exit 2; fi
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chat-ui.XXXXXX")
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-chat-ui.*) ;; *) exit 1;; esac
cleanup() {
 trap - EXIT HUP INT TERM
 rm -rf -- "${BUILD:?}"
 test ! -e "$BUILD"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
"$PYTHON" - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" "$@" <<'PY'
import os
import signal
import subprocess
import sys
import time
root, build, javac, java = sys.argv[1:5]
preview = sys.argv[5:]
deadline = time.monotonic() + 52

def interrupted(signum, frame):
    raise SystemExit(128 + signum)
for sig in (signal.SIGINT, signal.SIGHUP, signal.SIGTERM):
    signal.signal(sig, interrupted)

def run(command):
    child = subprocess.Popen(command, start_new_session=True)
    try:
        result = child.wait(timeout=max(.1, deadline - time.monotonic()))
        if result:
            raise SystemExit(result)
    finally:
        if child.poll() is None:
            os.killpg(child.pid, signal.SIGKILL)
            child.wait()
        try:
            os.killpg(child.pid, 0)
        except ProcessLookupError:
            pass
        else:
            os.killpg(child.pid, signal.SIGKILL)
            raise RuntimeError('unexpected surviving test process group')

words = ['AiSettings', 'JsonCodec', 'AiPrompt', 'AiClient','ChatReplay', 'ChatPreferences']
chat = ['ChatStore', 'ChatPanel', 'RichMarkdownView', 'BrowserPlugin']
sources = [os.path.join(root, 'sdk/src/com/slisea/words', n + '.java') for n in words]
sources += [os.path.join(root, 'sdk/src/com/slisea/chat', n + '.java') for n in chat]
from pathlib import Path
import shutil
for dep in ['commonmark-java','jsoup']:
    vendor=Path(root)/'third_party'/dep/'src'
    sources += [str(p) for p in vendor.rglob('*.java')]
    for resource in vendor.rglob('*.properties'):
        dest=Path(build)/resource.relative_to(vendor);dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(resource,dest)
run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', build] + sources)
# HttpServer belongs only to the desktop localhost test harness, not production.
run([javac, '-source', '8', '-target', '8', '-Xlint:-options', '-encoding', 'UTF-8',
     '-cp', build, '-d', build, os.path.join(root, 'tests/java/com/slisea/chat/ChatPanelTest.java')])
state = os.path.join(build, 'state')
os.mkdir(state)
run([java, '-Djava.awt.headless=true', '-Xmx96m', '-cp', build,
     'com.slisea.chat.ChatPanelTest', state] + preview)
PY
