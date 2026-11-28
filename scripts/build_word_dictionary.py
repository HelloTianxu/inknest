#!/usr/bin/env python3
"""Offline JSONL -> bounded UTF-8 random-access dictionary (project code: MIT).

Source Markdown is untrusted text, never HTML/script input. Every source content
is retained verbatim, including identical duplicates and U+2028/U+2029.
"""
import argparse
import hashlib
import json
from pathlib import Path
MAX_ENTRY_BYTES = 64 * 1024
MAX_INDEX_BYTES = 2 * 1024 * 1024
SOURCE_URL = "https://github.com/Ceelog/DictionaryByGPT4"
BLOB = "3050f99955f02384c40108b08f563728205db498"
SEPARATOR = "\n\n---\n\n"


def digest(data):
    return hashlib.sha256(data).hexdigest()


def field(value, context):
    if not isinstance(value, str) or not value or value != value.strip():
        raise ValueError(context + ": expected nonempty, trimmed string")
    if any(ord(c) < 32 or 127 <= ord(c) <= 159 or c in "\u2028\u2029" for c in value):
        raise ValueError(context + ": index control character")
    if len(value.encode("utf-8")) > 512:
        raise ValueError(context + ": index field exceeds 512 bytes")
    return value


def build(source, out):
    raw = source.read_bytes()
    grouped = {}
    count = 0
    # NOT splitlines(): Unicode line/paragraph separators occur inside JSON strings.
    for line_number, line in enumerate(raw.decode("utf-8").split("\n"), 1):
        if not line.strip():
            continue
        row = json.loads(line)
        if not isinstance(row, dict) or set(row) != {"word", "content"}:
            raise ValueError("line %d: expected exactly word/content" % line_number)
        word = field(row["word"], "line %d word" % line_number)
        content = row["content"]
        if not isinstance(content, str):
            raise ValueError("line %d: non-string content" % line_number)
        key = field(word.casefold(), "line %d key" % line_number)
        grouped.setdefault(key, []).append((word, content, line_number))
        count += 1
    if not grouped:
        raise ValueError("source contains no entries")
    index = []
    payloads = []
    offset = 0
    maximum = 0
    duplicates = []
    # Java String ordering is UTF-16 code-unit ordering, including supplementary keys.
    for key in sorted(grouped, key=lambda text: text.encode("utf-16-be")):
        entries = grouped[key]
        payload = SEPARATOR.join(item[1] for item in entries).encode("utf-8")
        if len(payload) > MAX_ENTRY_BYTES:
            raise ValueError("merged key %r: %d bytes exceeds 64 KiB; no content truncated" % (key, len(payload)))
        index.append("%s\t%s\t%d\t%d\n" % (key, entries[0][0], offset, len(payload)))
        payloads.append(payload)
        offset += len(payload)
        maximum = max(maximum, len(payload))
        if len(entries) > 1:
            duplicates.append({"key": key, "source_lines": [item[2] for item in entries],
                               "source_words": [item[0] for item in entries]})
    index_bytes = "".join(index).encode("utf-8")
    if len(index_bytes) >= MAX_INDEX_BYTES:
        raise ValueError("index must be smaller than 2 MiB")
    data = b"".join(payloads)
    blob = hashlib.sha1(b"blob " + str(len(raw)).encode("ascii") + b"\0" + raw).hexdigest()
    manifest = {
        "format": "word-dictionary-v1", "encoding": "UTF-8", "license": "CC-BY-SA-4.0",
        "attribution": "Ceelog / 威威 — DictionaryByGPT4 (威威的GPT单词本)",
        "source_url": SOURCE_URL, "license_url": "https://creativecommons.org/licenses/by-sa/4.0/",
        "source": {"file": source.name, "bytes": len(raw), "sha256": digest(raw),
                   "git_blob_sha1": blob, "matches_pinned_upstream_blob": blob == BLOB},
        "source_count": count, "entry_count": len(grouped), "merged_duplicate_rows": count - len(grouped),
        "max_entry_bytes": maximum, "entry_limit_bytes": MAX_ENTRY_BYTES,
        "index": {"file": "index.tsv", "bytes": len(index_bytes), "sha256": digest(index_bytes),
                  "columns": ["key", "display", "offset", "length"], "header": False},
        "content": {"file": "content.dat", "bytes": len(data), "sha256": digest(data)},
        "changes": ["Offline JSONL decoding; split only on ASCII LF, not Unicode separators.",
                    "Unicode casefold keys sorted by UTF-16 code units; first source spelling is display.",
                    "All source Markdown content retained verbatim; repeated keys concatenate ALL contents in source order with LF LF --- LF LF (even identical records).",
                    "No Markdown sections removed, no HTML/script execution; offsets/lengths are UTF-8 byte counts.",
                    "Converted dictionary remains CC-BY-SA-4.0; independent Java/Python project code is MIT."],
        "duplicates": duplicates,
    }
    # Validate everything (including licensing inputs) before modifying output.
    notices = Path(__file__).resolve().parent.parent / "third_party" / "DictionaryByGPT4"
    license_bytes = (notices / "LICENSE").read_bytes()
    notice_bytes = (notices / "NOTICE.md").read_bytes()
    if not license_bytes or not notice_bytes:
        raise ValueError("missing attribution/license text")
    out.mkdir(parents=True, exist_ok=True)
    for name in ("index.tsv", "content.dat", "manifest.json", "LICENSE", "NOTICE.md"):
        target = out / name
        if target.is_symlink() or (target.exists() and not target.is_file()):
            raise ValueError("refusing non-regular output: " + str(target))
        if target.resolve() == source.resolve():
            raise ValueError("output would overwrite source")
    (out / "index.tsv").write_bytes(index_bytes)
    (out / "content.dat").write_bytes(data)
    (out / "LICENSE").write_bytes(license_bytes)
    (out / "NOTICE.md").write_bytes(notice_bytes)
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("source=%d entries=%d merged=%d index_bytes=%d content_bytes=%d max_entry_bytes=%d blob=%s" %
          (count, len(grouped), count - len(grouped), len(index_bytes), len(data), maximum, blob))
    return manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=Path(".cache/word-source/gptwords.json"))
    parser.add_argument("--out", type=Path, default=Path("sdk/word-data"))
    args = parser.parse_args()
    try:
        build(args.source, args.out)
    except (OSError, ValueError, UnicodeError) as error:
        parser.exit(1, "dictionary conversion failed: %s\n" % error)


if __name__ == "__main__":
    main()
