# ADR 0003 — Field Index UX & Deterministic Hybrid RAG Harness

- **Date:** 2026-12-16
- **Status:** Accepted (UI refined by [ADR 0011](0011-ask-instrument-transcript.md) and [ADR 0012](0012-k01-instrument-redesign.md))

## Context

Early mockups showed two pitfalls:
1. Soft rounded chat bubbles + a permanent 4th Settings tab felt like a generic chatbot wrapper rather than a personal memory instrument.
2. Autonomous multi-step LLM agent tool loops on 2B–4B mobile models burn battery, add latency, and miscompute simple calendar/age math (e.g., *"When is my mom's birthday and what will be her age?"*).

## Decision

1. **Field Index Visual System:** Matte Stone (light) / Anodized Graphite (dark) + Signal Orange accent, uniform `1.dp` hairline borders (explicitly avoiding colored left-border stripes), tight card density (`8.dp` list gaps, `10.dp` card padding), inline `6.dp` colored space square + uppercase label, and distinct card silhouettes (perforated receipt bottom edge, contact-sheet EXIF photo card, ruled index fact card).
2. **3-Tab Nav + Top Hardware Pill:** Keep bottom navigation focused on **Stream · Vault · Ask**, moving **Local Engine** (Models, storage stats, Re-index vault) to a top-bar clickable status pill (`● LOCAL · GEMMA 4`).
3. **Spotlight Answer Cards on Ask:** Present bold left-aligned question headlines → concise grounded answers with `[MEM·XXX]` stamps → tappable raw Evidence Cards (`↗`), instead of conversational chat bubbles.
4. **Deterministic Hybrid Recall Harness (`HybridRecallPipeline`):**
   - Run **SQLite FTS4** + **vector cosine similarity** in parallel and fuse via **Reciprocal Rank Fusion (RRF)**.
   - Run pure Kotlin **`DateMath`** deterministically on retrieved birthdates/ISO dates and inject `Today: YYYY-MM-DD` + computed age/next-birthday hints into the prompt.
   - Synthesize one concise grounded answer citing `[MEM·XXX]` IDs (falling back cleanly to extractive recall when no generative model is loaded).

## Consequences

- Kist remains immediately fast and useful even before the user downloads multi-gigabyte LLM weights.
- Exact serial numbers (`SX74HY21CE`), restaurant names (`vongole`), and birthday age math work reliably offline.
