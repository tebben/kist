---
name: rag-eval
description: >-
  Run and extend Kist's canonical hybrid retrieval, RRF fusion, DateMath, and citation evaluation suite.
---

# Canonical Recall & Hybrid RAG Evaluation

Use this runbook whenever changing `HybridRanker`, `HybridRecallPipeline`, `GroundedPromptBuilder`, `DateMath`, or FTS tokenization.

## Steps

1. Execute the JVM test suites covering ranking, date math, citations, and the canonical recall dataset:
   ```bash
   JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :core:model:test :core:engine:test --rerun-tasks
   ```
2. Verify all four baseline personal-recall cases remain green in `CanonicalRecallEvalTest`:
   - Napoli dinner (`Da Michele`, `spaghetti alle vongole`, `2026-07-14`)
   - Dishwasher receipt (`Siemens SN65ZX49CE`, `€ 649,00`, `2026-03-14`)
   - Mom's birthday (`1964-05-12` → next birthday `2027-05-12`, turning `63`)
   - Vacation tip (`Lukas`, `Matera`, `Puglia`)
3. When adding a new retrieval heuristic or prompt rule, add a dedicated regression case to `CanonicalRecallEvalTest.kt` before changing ranking weights.
4. The steps above use stand-in models. To measure a change with the **real** models, run the phone eval before and
   after it (needs Kist Dev installed with EmbeddingGemma 2 and a Gemma selected, phone on USB):
   ```bash
   just eval before-<change>     # on main
   just eval after-<change>      # on the branch
   just eval-compare eval-results/<before-run> eval-results/<after-run>
   ```
   Questions and the eval vault live in `core/engine/.../eval/` (`AskEvalSet`, `EvalVault`); add a case there for
   every new heuristic, keep checks to facts, and never reuse a case id. Details: `docs/spec/ask-eval.md`.
