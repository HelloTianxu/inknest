# DictionaryByGPT4 data notice

## Attribution and source

**Ceelog / 威威**, *DictionaryByGPT4 — 威威的GPT单词本*.

- Original project: https://github.com/Ceelog/DictionaryByGPT4
- Original data: https://github.com/Ceelog/DictionaryByGPT4/blob/main/gptwords.json
- Author's online edition: https://ceelog.github.io/DictionaryByGPT4/index.html
- License: **Creative Commons Attribution-ShareAlike 4.0 International (CC-BY-SA-4.0)**,
  https://creativecommons.org/licenses/by-sa/4.0/
- The adjacent `LICENSE` contains the complete upstream license, including its
  disclaimer of warranties. No accuracy warranty or endorsement is implied.

## Local conversion and modifications

The input is reused from the local cache, never fetched by the converter. The
pinned original is 17,077,970 bytes, Git blob SHA-1
`3050f99955f02384c40108b08f563728205db498` (8,714 JSONL records).

The conversion decodes JSONL using ASCII LF boundaries (not Unicode line
separators), casefolds lookup keys, sorts keys by UTF-16 code units, and stores a
UTF-8 index and UTF-8 byte-addressed content file. The first original spelling is
the display label. Duplicate casefold keys are merged **without dropping any
content**, including identical copies: all Markdown strings are concatenated in
source order with `\n\n---\n\n`. The generated manifest records all duplicate
source lines/spellings and exact input/output hashes. The 8,714 source records
produce 7,954 lookup keys (760 merged duplicate rows).

Original explanations, examples, roots/affixes, history/culture, inflections,
memory aids, and stories are retained verbatim, including Unicode separators,
Markdown, and any HTML-looking text. They are untrusted text: applications must
not execute embedded scripts or render unsanitized HTML. No source content is
silently truncated; merged records over 64 KiB are rejected.

Converted dictionary data and any copyrightable adaptation of it remain
**CC-BY-SA-4.0**. Distributors must retain this attribution, source links, change
notice, and full license alongside the generated data. The converter copies
this notice and the license to its output directory.

## Separation from program code

This data license applies to upstream and converted dictionary content, not to
the independently written MIT project Java reader, Python converter, or tests.
Tests use original synthetic fixtures rather than copied upstream prose.
