# ADR 0011 — Ask as an Instrument Transcript

- **Date:** 2026-12-16
- **Status:** Superseded by [ADR 0027](0027-index-interface.md) for the interface (2026-12-21); was Accepted (refines ADR 0003, decision 3)

## Context

ADR 0003 replaced soft chat bubbles with Spotlight Answer Cards so Ask would feel like a memory instrument rather than a generic chatbot. In use, a stack of answer cards read as a list of search results: it was hard to tell where one question ended and the next began, there were no timestamps, and the live step timeline (search, model load, answer) floated loosely under a headline. The owner asked for a chat-box interface that still looks like Teenage Engineering hardware.

## Decision

Ask renders a **transcript** of question/reply pairs, newest at the bottom, with the input pinned above the tab bar:

1. **Query slip (you):** right-aligned, `recessed` fill, `1.dp` hairline, `4.dp` corners (a printed label, not a bubble), with a mono `YOU · HH:mm` label above.
2. **Reply panel (Kist):** full-width hairline card with a mono `KIST · <MODEL>` label and a 6.dp status LED (green = answered, orange blinking = working). Inside: grounded answer with `[MEM·XXX]` stamps, a `SOURCES · n` section of tappable evidence rows (`↗`), and a recessed footer with step timings and a `Q01` counter.
3. **Inline progress:** while a question runs, the reply panel holds the live step timeline instead of a separate placeholder.
4. **Composer:** `›` prompt glyph, field up to 4 lines, square orange send key. Still no microphone.
5. **Few dates:** a question shows its `HH:mm` only when it starts a new burst (first, or 10+ min after the previous one). A memory's capture date appears in an answer or source row only for a time question ("when…", "wanneer…") about a memory with no date of its own, or to tell apart sources with the same title.
6. **Empty state:** one panel explaining local recall plus three tappable example questions that fill the composer.

Still out: rounded speech bubbles with tails, avatars, typing dots, and colored left-border stripes.

## Consequences

- Ask feels conversational while keeping the Field Index look (hairlines, mono labels, orange signal).
- No engine or data changes; `AnsweredAsk` gains `askedAtMs` (from its first step) for the timestamp.
- Conversation history is still held in memory only and is lost when the app process ends.

## Update 2026-12-16 — Multi-turn conversation

Ask now remembers the active conversation, and only that one:

- **Follow-ups:** `AskConversation.isFollowUp` (English and Dutch heuristics: short questions, leading "and/en", back-references like "it/that/daar") marks a question that leans on the previous turn. Retrieval then adds the previous question's words and puts the memories the previous answer cited first. No extra model call.
- **Prompt:** the last 3 turns (answers capped at 360 characters) go into a "Conversation so far" block placed before the hints and the Archive. Facts still come only from the Archive; `NAME_RULE`, `NameSpellingGuard` and answering in the question's language are unchanged.
- **NEW key:** a slim `CONVERSATION · 02 TURNS` bar over the transcript with a `+ NEW` key clears it.
- **Persistence:** the active conversation is one small JSON file in app-private storage (`ask_session.json`), so it survives leaving the app and process death. It resets after 30 minutes without a question. There is no conversation archive or history list.
- **Save:** each answer footer has an orange `+ SAVE` key that captures the question, the answer without `[MEM·XXX]` stamps and a sources line as a normal memory; the key then reads `SAVED · MEM·XXX`.

## Update 2026-12-16 — Sources drawer

- Answers show as plain text: inline `[MEM·XXX]` stamps are removed for display (the stored answer keeps them).
- Under the answer, one closed row names the sources (`SOURCE MEM·002`, `SOURCES MEM·011 012 013 +2 ▾`). Tapping it opens the cited memories as the same K.01 slots Stream and Vault use.
- The footer reads `Q01 · SEARCH 0,4 s · ANSWER 2,6 s` with the SAVE key in the right corner.

## Amendment 2026-12-17: one footer line

The reply panel stacked three bands (answer, `SOURCE` row, `Q01` timings + SAVE) and every turn carried a `YOU · HH:mm` and a `KIST · <MODEL>` label. That was a lot of small caps for little information, so:

- Query slips carry no label. One `HH:mm` rule marks where a burst of questions starts.
- The `KIST` label and its LED show only while a reply is being made (`KIST · WORKING`).
- The reply panel ends in one footer line: cited `MEM` codes on the left (tap to open the slots), model and total time (`GEMMA 4 E2B · 3,3 s`, or `RECALL · 0,5 s` without a model) and the `+ SAVE` key on the right. The detailed line `Q01 · SEARCH 0,4 s · ANSWER 2,6 s` moved into the opened drawer.
- The bar over the transcript reads `03 TURNS`.

