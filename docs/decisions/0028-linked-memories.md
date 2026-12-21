# ADR 0028: Linked Memories

- **Date:** 2026-12-21
- **Status:** Accepted
- **Refines:** [ADR 0002](0002-immutable-raw-vs-derived-storage.md), [ADR 0024](0024-plain-markdown-export.md), [ADR 0027](0027-index-interface.md)

## Context

A receipt and its warranty, a recipe and the photo of the dish: memories that belong together are saved apart. The
backlog idea was to relate them automatically (similar vectors, same shop, same day or place).

"Alike" is not "belongs together". On the 53 memories of the Ask eval vault, with 15 pairs labelled by hand as
belonging together, linking by a shared tag was right 18% of the time, by a shared rare word 23%, by the same day 33%
and by the same spot 17%. The strongest word matches were receipts from one shop, which is a search, not a link. This
is a small set with our own labels, and it does not cover EmbeddingGemma scores, which only exist on the phone.

## Decision

1. **A link exists only when the user made or accepted it.** Kist never links by itself.
2. **Links are symmetric, untyped and do not chain.** They may cross Spaces. For a trip, link everything to one memory.
3. **`memory_links` (schema v16)** stores a pair once, lower id first, as `LINKED` or `DISMISSED`. It is a user overlay
   like the event fix (ADR 0023): enrichment and **Re-index vault** never touch it, deleting a memory removes its
   links, and the encrypted backup carries it with the rest of the database. Unlinking keeps the pair as `DISMISSED`, so
   a later suggestion can never bring it back.
4. **Memory page:** a **Linked** section closes the page with the same rows as the list. **Edit** beside it unlinks.
   **Link a memory** opens a picker: newest first, or the vault search, with ticks that stay while the search changes.
   Opening a linked memory stacks its page; Back returns to the one you came from, where you had scrolled to.
5. **List and search rows show no link mark, and links never add rows to search results.**
6. **`MEM·014` in a note is tappable** (also `MEM 14`, `MEM-14`, `MEM.14`; capitals only). It opens that memory and does
   not create a link.
7. **Markdown export:** `linked` codes in the front matter and a `## Linked` list of relative links under the text.
8. **Ask:** when one of the best two hits has a linked memory that did not get a place, the one that fits the question
   best takes the fifth place, with a line saying which record it belongs with. At most one, never links of links, so
   the prompt does not grow. Questions about a period, the agenda or spending skip this, a chosen Space still applies,
   and the linked memory is a source only when the answer cites it.

Rejected: automatic links (see the numbers above), link types (a form to fill in for what both entries already say),
and transitive links (one wrong link would pull in a whole cluster).

## Consequences

- An older Kist cannot restore a backup made with v16, as with every schema change.
- The linked memory pushes out the fifth hit, which can be one the question wanted when it asks for a list. The `LINKED`
  questions of the Ask eval cover the gain and the other questions the cost; the real models decide on the phone.
- Kist does not suggest links yet. That follows separately, once EmbeddingGemma scores are measured on the phone.
