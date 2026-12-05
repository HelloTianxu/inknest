#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
PYTHON=${PYTHON:-python3}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-markdown-test.XXXXXX")
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-markdown-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
"$PYTHON" - "$ROOT" "$BUILD" "$JAVAC" "$JAVA" "$@" <<'PY'
import os, signal, subprocess, sys, time
from pathlib import Path
root, build, javac, java = sys.argv[1:5]
deadline=time.monotonic()+52
sources=[str(p) for p in Path(root,'third_party/commonmark-java/src').rglob('*.java')]
sources += [str(Path(root,p)) for p in ['sdk/src/com/slisea/chat/RichMarkdownView.java','tests/java/com/slisea/chat/RichMarkdownViewTest.java']]
for cmd in [[javac,'--release','8','-encoding','UTF-8','-d',build]+sources,[java,'-Djava.awt.headless=true','-Xmx32m','-cp',build,'com.slisea.chat.RichMarkdownViewTest']+sys.argv[5:]]:
 child=subprocess.Popen(cmd,start_new_session=True)
 try:
  result=child.wait(timeout=max(.1,deadline-time.monotonic()))
  if result:raise SystemExit(result)
 finally:
  if child.poll() is None:os.killpg(child.pid,signal.SIGKILL);child.wait()
  try:os.killpg(child.pid,0)
  except ProcessLookupError:pass
  else:os.killpg(child.pid,signal.SIGKILL);raise RuntimeError('test group survived')
PY
