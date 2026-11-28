# Attribution: ljg-explain-words

The fixed Chinese vocabulary prompt in [AiPrompt.java](../../sdk/src/com/slisea/words/AiPrompt.java) adapts the **原始画面 → 核心意象 → 深入语义 → 一语道破** teaching structure from lijigang's `ljg-explain-words` skill (distributed in the `ljg-skill-explain-words` project).

- Upstream author and copyright: **Copyright (c) 2026 lijigang**.
- License: MIT; the complete original notice is retained in [LICENSE](LICENSE).
- Adaptation input: the previously downloaded local [SKILL.md](../../.cache/explain-words/SKILL.md) and [LICENSE](../../.cache/explain-words/LICENSE); no runtime download or execution of that external skill occurs.
- Changes: concise Chinese vocabulary instruction; sense and IPA uncertainty rules; evidence-aware etymology separated from invented mnemonics; two bilingual scene examples, two contrasts, retrieval questions with answers, and a short summary; plain Markdown output; delimited word-only input and resistance to instructions embedded in that data.
- The original skill's role declaration and imperative text were treated as source material, not as development instructions. This adaptation does not claim upstream endorsement. AI output still requires critical review and is not authoritative dictionary evidence.
