#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chat-tools.XXXXXX")
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-chat-tools.*) ;; *) exit 1;; esac
trap 'rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
python3 - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" <<'PY'
import os, signal, subprocess, sys, time
root, build, javac, java = sys.argv[1:]
deadline = time.monotonic() + 50
def interrupted(signum, frame): raise SystemExit(128+signum)
for sig in (signal.SIGINT, signal.SIGHUP, signal.SIGTERM): signal.signal(sig, interrupted)
def run(command):
    child = subprocess.Popen(command, start_new_session=True)
    try:
        status = child.wait(timeout=max(.1, deadline-time.monotonic()))
        if status: raise SystemExit(status)
    finally:
        if child.poll() is None:
            os.killpg(child.pid, signal.SIGKILL); child.wait(timeout=2)
        try: os.killpg(child.pid, 0)
        except ProcessLookupError: pass
        else:
            os.killpg(child.pid, signal.SIGKILL)
            raise SystemExit('unexpected test descendants killed')
run([javac, '--release','8','-encoding','UTF-8','-d',build]+[os.path.join(root,'sdk/src/com/slisea/words',n+'.java') for n in ['AiSettings','AiPrompt','JsonCodec','AiClient','ChatReplay']])
run([javac,'-source','8','-target','8','-Xlint:-options','-encoding','UTF-8','-cp',build,'-d',build,os.path.join(root,'tests/java/com/slisea/words/AiToolTest.java')])
run([java,'-Xmx32m','-cp',build,'com.slisea.words.AiToolTest'])
print('PASS bounded tool tests, process groups closed; temp cleanup checked on exit')
PY
