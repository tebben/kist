# Architecture & Code Quality Rules

## 1. Module Boundaries & Dependency Direction

Strict acyclic dependency flow:

```text
:app  ──▶  :core:data  ──▶  :core:engine  ──▶  :core:model
  │                              ▲
  └──────────────────────────────┘
```

- `:core:model` and `:core:engine` are **pure Kotlin JVM** modules. Never import `android.*`, `androidx.*`, or `java.sql.*` inside them—keep domain math, ranking, prompting, and engine contracts testable in `< 2 s` on the JVM.
- `:core:data` owns SQLite (`SQLiteOpenHelper` + FTS4), `ExifInterface`, file I/O, and `WorkManager`. Never construct UI state or Compose types here.
- `:app` owns Compose screens, theme tokens, `MainActivity`, Share Sheet handling, and `KistContainer` manual dependency wiring. Keep business/ranking/date logic out of Composables.

---

## 2. Minimal Dependency Policy ("Dependency Diet")

Every added library costs APK size, build time, and F-Droid audit surface. Follow these rules strictly:

1. **Prefer Standard Library & Platform APIs first:**
   - Use Kotlin stdlib, `java.time.*`, `android.database.sqlite.SQLiteOpenHelper`, and `org.json.JSONArray` rather than adding serialization, ORM, or wrapper libraries when simple structures suffice.
   - Use custom lightweight vector `Path` / Compose `Canvas` icons instead of adding `androidx.compose.material:material-icons-extended` (~30 MB dex bloat before shrinking).
2. **No Heavy Codegen/DI Frameworks without an ADR:**
   - Use explicit manual constructor injection in `KistContainer`. Do **not** add Hilt, Dagger, Koin, or KSP annotation processors for this 4-module solo app (plus the test-only `:baselineprofile` module).
   - Do **not** add `appcompat`, XML `com.google.android.material`, or `retrofit`/`okhttp` unless an explicit ADR justifies it.
3. **New Dependency Gate:** Any new external dependency requires:
   - Verification that its license is F-Droid compatible (MIT, Apache 2.0, BSD, GPL/LGPL).
   - Pinning in `gradle/libs.versions.toml`.
   - Recording the rationale in a new ADR inside `docs/decisions/`.

---

## 3. Splitting Code & File Organization

- **Feature-Oriented UI Packages:** Group screens under `app/.../ui/<feature>/` (`index/` for the Index interface, plus the shared `vault/`, `ask/`, `engine/`, `components/` pieces it builds on).
- **Cohesive, Focused Files:** Keep files focused on one responsibility (target `< 250–300` lines). When a screen grows, extract stateless UI sub-components or state mappers into dedicated helper files rather than cramming everything into one `Screen.kt`.
- **Single-Purpose Functions:** Keep functions short with shallow nesting and early returns. Never duplicate card rendering or formatting helpers across screens—share via `ui/components/` or `core/model/`.

---

## 4. Kotlin & Jetpack Compose Best Practices

- **Unidirectional Data Flow (UDF):** Screens take immutable `UiState` data classes and lambda event callbacks; avoid passing mutable state containers or `KistRepository` directly into leaf Composables.
- **Explicit Sealed / Data Results:** Model engine availability, retrieval outcomes, and enrichment status explicitly instead of swallowing exceptions or returning ambiguous `null`s.
- **Structured Concurrency:** Use injected `CoroutineDispatcher`s (`Dispatchers.IO` for SQLite/file/model loading, `Dispatchers.Default` for vector math/ranking). Never use `GlobalScope` or `runBlocking` on the main thread.
- **Resource & Lifecycle Safety:** Close SQLite `Cursor`s with `.use { ... }`, reuse `MediaStoreManager` atomic file writes, and guard background work through `WorkManager`.
- **Tests Required for Core Logic:** Every change to `DateMath`, `HybridRanker`, `CitationParser`, `GroundedPromptBuilder`, or SQLite schema/queries must add or update unit tests in `:core:model` or `:core:engine`.
