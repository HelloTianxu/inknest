#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
JAVAC=${JAVAC:-/opt/homebrew/opt/openjdk@17/bin/javac}
JAVA=${JAVA:-/opt/homebrew/opt/openjdk@17/bin/java}
PYTHON=${PYTHON:-python3}
BUILD=$(mktemp -d "${TMPDIR:-/tmp}/inknest-words-test.XXXXXX")
case "$BUILD" in /*/inknest-words-test.*) ;; *) exit 1;; esac
# BUILD is the verified absolute directory created above, never a computed target.
trap 'rm -rf -- "$BUILD"; test ! -e "$BUILD"' EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
"$PYTHON" - "$ROOT" "$BUILD" <<'PY'
from pathlib import Path
import hashlib
import json
import subprocess
import sys
root, temp = map(Path, sys.argv[1:])
source = temp / 'fixture.jsonl'
rows = [
    {'word': 'Alpha', 'content': '### Meaning\n甲\u2028乙\u2029丙\n<script>not executed</script>'},
    {'word': 'ALPHA', 'content': 'second'},
    {'word': 'alpha', 'content': 'second'},
    {'word': 'alphabet', 'content': 'letters'},
    {'word': 'D/A', 'content': 'slash word'},
    {'word': 'empty', 'content': ''},
    {'word': 'omega', 'content': 'last'},
    {'word': 'Straße', 'content': 'street'},
    {'word': 'STRASSE', 'content': 'road'},
    {'word': 'xalpha', 'content': 'substring'},
    {'word': 'éclair', 'content': '点心'},
]
source.write_text('\n'.join(json.dumps(row, ensure_ascii=False) for row in rows), encoding='utf-8')
out = temp / 'converted'
command = [sys.executable, str(root / 'scripts/build_word_dictionary.py'), '--source', str(source), '--out', str(out)]
subprocess.run(command, check=True, timeout=15)
manifest = json.loads((out / 'manifest.json').read_text())
assert manifest['source_count'] == 11 and manifest['entry_count'] == 8
assert manifest['merged_duplicate_rows'] == 3
assert manifest['max_entry_bytes'] < 65536
for part in ('index', 'content'):
    data = (out / manifest[part]['file']).read_bytes()
    assert manifest[part]['sha256'] == hashlib.sha256(data).hexdigest()
assert (out / 'LICENSE').read_bytes() == (root / 'third_party/DictionaryByGPT4/LICENSE').read_bytes()
assert 'Ceelog / 威威' in (out / 'NOTICE.md').read_text()
# Deterministic output, including provenance; no timestamps or network.
original = {path.name: path.read_bytes() for path in out.iterdir()}
subprocess.run(command, check=True, stdout=subprocess.PIPE, timeout=15)
assert original == {path.name: path.read_bytes() for path in out.iterdir()}
for name, text in [
    ('bad-json', '{'),
    ('bad-shape', '{}'),
    ('non-string', json.dumps({'word': 'x', 'content': []})),
    ('bad-key', json.dumps({'word': 'x\ty', 'content': 'x'})),
    ('too-big', json.dumps({'word': 'x', 'content': '字' * 22000})),
    ('empty-source', ''),
]:
    path = temp / (name + '.jsonl')
    path.write_text(text, encoding='utf-8')
    result = subprocess.run([command[0], command[1], '--source', str(path), '--out', str(temp / name)],
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=10)
    assert result.returncode != 0, name
    assert not (temp / name).exists(), 'failed conversion wrote output: ' + name
print('Converter fixture validation passed (duplicates, Unicode separators, hashes, limits, deterministic output)')
PY
"$JAVAC" --release 8 -encoding UTF-8 -d "$BUILD/classes" "$ROOT/sdk/src/com/slisea/words/WordDictionary.java" "$ROOT/tests/java/com/slisea/words/WordDictionaryTest.java"
"$JAVA" -Djava.awt.headless=true -Xmx24m -cp "$BUILD/classes" com.slisea.words.WordDictionaryTest "$BUILD" "$BUILD/converted"
if [ "${1:-}" = "--real" ]; then
    "$JAVA" -Djava.awt.headless=true -Xmx24m -cp "$BUILD/classes" com.slisea.words.WordDictionaryTest --real "$ROOT/sdk/word-data"
fi
