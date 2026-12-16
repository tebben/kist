---
name: record-adr
description: >-
  Record an architectural, dependency, or UX decision as a numbered ADR in docs/decisions/ and link it from AGENTS.md.
---

# Record an Architecture Decision (ADR)

Use this runbook whenever introducing a new dependency, altering storage architecture, or changing core design invariants.

## Steps

1. Inspect existing files in `docs/decisions/` to pick the next sequential `NNNN-<slug>.md` number.
2. Create `docs/decisions/NNNN-<slug>.md` with:
   - ISO 8601 Date (`YYYY-MM-DD`) and Status (`Proposed` | `Accepted` | `Superseded`)
   - **Context** (problem, constraints such as Pixel 8 Pro RAM, F-Droid/FOSS compatibility)
   - **Decision** (chosen option and why alternatives were rejected)
   - **Consequences** (trade-offs and follow-ups)
3. Add a link to the new ADR inside `AGENTS.md` under **Architecture Decisions (ADRs)**.
4. If adding a Gradle dependency, ensure it is pinned in `gradle/libs.versions.toml` and uses an F-Droid-compatible license.
