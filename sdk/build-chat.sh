#!/bin/sh
set -eu
SDK=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAR=${JAR:-/opt/homebrew/opt/openjdk@17/bin/jar}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-chat-build.XXXXXX")
case "$BUILD" in /*/inknest-chat-build.*) ;; *) exit 1;; esac
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
# Framework parent loaders may expose other booklet jars. Relocate reused classes
# from the single maintained source to a chat-private namespace at build time.
# Merely bundling words.AiClient is unsafe when an older words.jar is already loaded.
PYTHON=${PYTHON:-python3}
"$PYTHON" - "$SDK" "$BUILD" <<'PY'
from pathlib import Path
import sys
sdk, build = map(Path, sys.argv[1:])
for source in list((sdk/'src/com/slisea/chat').glob('*.java')) + [sdk/'src/com/slisea/words'/ (n+'.java') for n in ['AiClient','ChatReplay','AiSettings','AiPrompt','JsonCodec','ChatPreferences']]:
    text=source.read_text(encoding='utf-8').replace('com.slisea.words', 'com.slisea.chat.internal')
    package='com/slisea/chat/internal' if source.parent.name=='words' else 'com/slisea/chat'
    target=build/'source'/package/source.name
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(text,encoding='utf-8')
# Compile pinned vendored parser without a network dependency resolver.
for dependency in ['commonmark-java','jsoup']:
    vendor=sdk.parent/'third_party'/dependency
    for source in (vendor/'src').rglob('*'):
        if not source.is_file():continue
        relative=source.relative_to(vendor/'src')
        target=build/('source' if source.suffix=='.java' else '')/relative
        target.parent.mkdir(parents=True,exist_ok=True)
        target.write_bytes(source.read_bytes())
    licenses=build/'licenses'/dependency;licenses.mkdir(parents=True,exist_ok=True)
    for source in vendor.glob('*LICENSE.txt'):(licenses/source.name).write_bytes(source.read_bytes())
with (build/'sources.txt').open('w') as listing:
    for source in (build/'source').rglob('*.java'):listing.write('"'+str(source)+'"\n')
PY
set -- "@$BUILD/sources.txt"
"$JAVAC" --release 8 -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD" "$@"
if [ -f "$SDK/lib/agui.jar" ]; then
 mkdir "$BUILD/agui-check"
 "$JAVAC" -source 8 -target 8 -Xbootclasspath/p:"$SDK/lib/agui.jar" -encoding UTF-8 -cp "$SDK/lib/*" -d "$BUILD/agui-check" "$@"
fi
printf 'Manifest-Version: 1.0\nMain-Class: com.slisea.chat.ChatBooklet\nImplementation-Version: 1.0\n\n' > "$BUILD/manifest.txt"
"$JAR" cfm "$SDK/chat.jar" "$BUILD/manifest.txt" -C "$BUILD" com -C "$BUILD" org -C "$BUILD" licenses
printf 'Built %s (offline, local SDK reused)\n' "$SDK/chat.jar"
