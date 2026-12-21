# ADR 0015 — Memory Text Formatting (Display-Time Markdown)

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

Memory text was shown as one flat `Text`: pasted recipes, shopping lists and notes written with `-` lists or `**bold**` showed their raw symbols, URLs and phone numbers were not tappable, and Ask answers that list items ran together. The owner asked whether Kist should auto-format to markdown, and agreed to: render, never rewrite.

Constraints: raw text is immutable (ADR 0002, 0008), minimal dependencies (AGENTS.md invariant 3), K.01 look (ADR 0012), offline and FOSS only, and search must not be polluted by symbols.

## Decision

1. **Never change stored text.** Formatting is computed when a memory is shown. Plain text that uses no markdown renders exactly as before, line breaks included.
2. **A small built-in parser** (`core/model/MemoryMarkdown`, pure Kotlin, JVM-tested) instead of a library. It covers what notes use: headings, `-` `*` `•` `1.` lists, `- [ ]` task lists, quotes, fences, rules, and inline bold, italic, strike, code and links. Single line breaks stay line breaks, and empty lines keep their number and height (amended 2026-12-21; the parser first folded them into one small paragraph gap). Underscores inside words (`factuur_2026_1234.pdf`) and lone `*` stay text.
3. **Auto links at display time:** URLs, e-mail addresses, phone numbers (international or 10-digit national) and dates (ISO, D-M-YYYY, NL/EN month names, optional `HH:mm`). Links open via the system (`ACTION_VIEW`, `tel:` dialer, `mailto:`), dates open the existing calendar hand-off. No new permissions.
4. **Where:** the Inspector renders the full text (`MemoryText`), Ask answers render lists and emphasis (dates stay text there: no memory to attach), slots stay plain via `MemoryMarkdown.preview` (symbols dropped, list lines kept as `· item`, still three lines).
5. **K.01 rendering:** `#` reads as a bold title, `##` as a mono caps section label with a hairline, list markers in a mono column (`–`, `01`, `[x]`), quotes and code in recessed 1 dp hairline boxes, links underlined in the text colour (no function colour).
6. **Index the words, not the symbols:** `MemoryMarkdown.toPlainText` runs before FTS (`raw_text`, the facts excerpt) and before embedding (note, caption, summary). Model summaries and captions are sanitised the same way. Ask may answer with `- ` lists (`GroundedPromptBuilder.LIST_RULE`); summaries stay one plain sentence because the enrichment output is line-based and slots show three lines.

Rejected alternatives:
- **mikepenz multiplatform-markdown-renderer / compose-richtext (Apache 2.0):** fine licences, but pull in a parser (JetBrains markdown or commonmark), Coil-style image hooks and their own theming for features Kist does not use, and the index-side stripping would still need its own code.
- **commonmark-java (BSD-2):** a correct CommonMark parser, but CommonMark joins soft line breaks into one paragraph, which is wrong for line-by-line notes, and it would still need a Compose renderer.
- **Rewriting notes to markdown with the LLM:** changes user data and costs a model call per memory.

## Consequences

- No new dependency; about 400 lines of parser and renderer with unit tests and screenshot tests.
- Existing memories render better immediately. Their index (FTS and vectors) only drops markdown symbols after **Re-index vault**; plain notes index the same as before. No schema or pipeline-version change.
- The parser is deliberately lenient and partial; tables, images and HTML are shown as text.
