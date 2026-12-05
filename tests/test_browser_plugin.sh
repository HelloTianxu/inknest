#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd -P)
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-browser-test.XXXXXX")
BUILD=$(CDPATH= cd -- "$BUILD" && pwd -P)
case "$BUILD" in /*/inknest-browser-test.*) ;; *) exit 1;; esac
trap 'rm -rf -- "${BUILD:?}"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
python3 - "$ROOT" "$BUILD" <<'PY'
from pathlib import Path
import subprocess,sys,os,signal,time
root,build=map(Path,sys.argv[1:]);deadline=time.monotonic()+50
sources=list((root/'third_party/jsoup/src').rglob('*.java'))+[root/('sdk/src/com/slisea/words/'+n+'.java') for n in ['AiSettings','JsonCodec','ChatPreferences']]+[root/'sdk/src/com/slisea/chat/BrowserPlugin.java',root/'tests/java/com/slisea/chat/BrowserPluginTest.java']
def run(cmd):
 p=subprocess.Popen(cmd,start_new_session=True)
 try:
  r=p.wait(timeout=max(.1,deadline-time.monotonic()))
  if r:raise SystemExit(r)
 finally:
  if p.poll() is None:os.killpg(p.pid,signal.SIGKILL);p.wait()
  try:os.killpg(p.pid,0)
  except ProcessLookupError:pass
  else:os.killpg(p.pid,signal.SIGKILL);raise RuntimeError('orphan process')
run(['/opt/homebrew/opt/openjdk@17/bin/javac','--release','8','-encoding','UTF-8','-d',str(build)]+list(map(str,sources)))
state=build/'state';state.mkdir()
run(['/opt/homebrew/opt/openjdk@17/bin/java','-Xmx32m','-cp',str(build),'com.slisea.chat.BrowserPluginTest',str(state)])
PY
