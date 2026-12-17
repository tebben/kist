# Git Commit & Branch Conventions

All commits and feature branches in Kist follow Conventional Commits and matching branch prefixes.

---

## 1. Commit Messages

Format:

```text
<type>(<optional-scope>): <imperative lowercase summary>
```

- Keep the subject line concise (`<= 72` characters) and omit a trailing period.
- Use lowercase imperative mood in the summary (e.g., `add`, `fix`, `extract`, `update`).
- Optional scopes are lowercase and concise (e.g., `ocr`, `embedding`, `rag`, `data`, `ui`, `engine`, `adr`), never mandatory.

### Allowed Commit Types

| Type | Purpose | Example |
| :--- | :--- | :--- |
| `feat` | New user-facing capability or runtime feature | `feat(ocr): implement PaddleOCR v5 Mobile ONNX pipeline` |
| `fix` | Bug fix | `fix(engine): prevent duplicate OCR during concurrent enrichment` |
| `docs` | Documentation, ADRs, specs, or rules only | `docs(adr): record PaddleOCR Mobile ONNX decision` |
| `refactor` | Internal restructuring with no behavior change | `refactor(ui): extract ModelTaskSection from LocalEngineSheet` |
| `test` | Adding or updating unit/eval tests | `test(rag): add receipt OCR recall case` |
| `chore` | Maintenance, tooling, or housekeeping | `chore: ignore local Gradle caches` |
| `build` | Gradle, SDK, or dependency changes | `build: bump onnxruntime-android to 1.24.3` |
| `ci` | Continuous integration or workflow automation | `ci: cache Gradle dependencies on pull requests` |
| `perf` | Performance or memory optimization | `perf(ocr): reuse BFS arrays in DBNet post-processor` |
| `revert` | Reverting a previous commit | `revert: revert feat(ui): experimental header` |

---

## 2. Branch Names

Format:

```text
<prefix>/<kebab-case-slug>
```

- Use lowercase ASCII letters, digits, and hyphens only (`[a-z0-9-]`).
- Allowed prefixes: `feat/`, `fix/`, `docs/`, `refactor/`, `test/`, `chore/`.
- Examples: `feat/paddleocr-mobile`, `fix/receipt-date-parsing`, `docs/git-conventions`.

---

## 3. Pull Request Titles & Squash Merges

- `main` accepts squash merges only (`PR_TITLE` commit subject with blank body), validated on every pull request by `.github/workflows/pr-title.yml`.
- PR titles must follow the Conventional Commit format above (`<= 72` characters, no trailing period, allowing `feat`, `fix`, `docs`, `refactor`, `test`, `chore`, `build`, `ci`, `perf`, `revert`).
- Because `release-please` reads squashed commit titles on `main` to bump `version.txt` and generate `CHANGELOG.md`, keep PR titles accurate and properly typed.
