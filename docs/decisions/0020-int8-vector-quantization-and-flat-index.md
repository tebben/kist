# ADR 0020 — Symmetric Int8 Vector Quantisation & Flat In-Memory Search Index

- **Date:** 2026-12-18
- **Status:** Accepted

## Context

After ADR 0016 adopted 768-dim EmbeddingGemma 2 (with both `TEXT` and `IMAGE` vectors), Kist stored every vector as a
little-endian float32 SQLite BLOB (`3 072 B` each) and cached all vectors of a `(model_id, kind)` slice in RAM as an
`Array<FloatArray>`. That is light at `1 000` memories (`~3,1 MB`), but at `20 000` memories it consumes `~62 MB` of
RAM per vector kind (`~124 MB` with `IMAGE` vectors), `20 000+` per-vector heap objects, and `~61 MB+` inside `kist.db`
and `.kistbackup` archives. In addition, `scoreVectors` allocated a `RankedHit` for almost every memory above `0,05`
and sorted the entire list just to keep the top 30.

We evaluated two ways to shrink search vectors without adding any native or closed-source dependencies:

1. **768-dim symmetric per-vector absmax int8 quantisation (flat RAM + compact SQLite BLOBs).**
2. **256-dim Matryoshka (MRL) truncation** (float32 `3,0×` smaller, or 256-dim + int8 `~12×` smaller).

## Decision

1. **Symmetric per-vector absmax int8 quantisation (`VectorQuantizer`, `:core:model`).**
   Each vector `v` is scaled by `127 / max(|v_i|)` into signed bytes `q_i ∈ [-127, 127]` with per-vector
   `scale = maxAbs / 127f`. Zero maps to exact `0` (preserving sparse hash vectors and keeping the dot-product inner
   loop offset-free). Because cosine similarity is scale-invariant, scoring only needs the signed bytes and the
   precomputed inverse L2 norm `1 / ||q||_2` against a unit-normalized float32 query vector.
2. **Flat contiguous RAM cache + zero-allocation top-K (`FlatInt8VectorSet`, `:core:model`).**
   `KistRepository.VectorSet` stores each `(model_id, kind, dimensions)` slice in one packed `ByteArray(count * dims)`
   plus parallel `ids: LongArray` and `invNorms: FloatArray`, sized directly from the SQLite cursor count to avoid
   buffer doubling. `scoreTopK` uses a 4-way unrolled dot-product loop and a primitive min-heap of size `<= limit`,
   eliminating per-vector object headers and intermediate `RankedHit` allocations during scans.
3. **Compact int8 SQLite BLOB format with transparent legacy reads (`VectorCodec`, `:core:data`).**
   New writes use a 7-byte header (`'K'`, `'Q'`, `0x01`, little-endian float32 `scale`) followed by `dimensions` signed
   bytes (`775 B` for 768 dims vs `3 072 B` float32, `~4,0×` smaller). Because `7 + d = 4 * d` has no integer solution,
   compact int8 and legacy float32 BLOBs are length-disjoint for every dimension `d >= 1`. `VectorCodec.fromBytes` and
   `VectorCodec.readQuantizedInto` read both formats seamlessly without allocating an intermediate `FloatArray`.
4. **In-place schema v11 migration (`KistDatabaseHelper.compactFloat32Vectors`).**
   Upgrading from v10 compacts legacy float32 rows (`length(vector_blob) = dimensions * 4`) in-place in batches of 256
   rows by `rowid` (`< 1 MB` peak heap), leaving `raw_memories`, user edits, user types, and media untouched and
   requiring no re-embedding. `PIPELINE_VERSION` stays `5`.

### Measured Results (Pure JVM, `QuantizedVectorIndexTest`)

- **Memory footprint (`20 000 × 768`):** `15,60 MB` (`780 B` per vector: `768 B` data + `8 B` id + `4 B` invNorm) vs
  `61,60 MB` float32 primitive payload (`~62,0 MB` with `20 000` `FloatArray` headers) — **`3,95×`–`4,0×` smaller**.
- **Disk / backup footprint (`768` dims):** `775 B` vs `3 072 B` per vector — **`3,96×` smaller**.
- **Cosine accuracy (`2 000 × 768` unit-norm vectors):** max absolute error **`0,00090`** (`< 0,002`), RMSE
  **`0,00027`**; **10/10** exact top-10 match and identical `PhotoHitFilter` selection.
- **Scan latency (`20 000 × 768`, top-30):** **`~4,1 ms`** average on JDK 21.

### Rejected Alternatives

- **256-dim MRL truncation now:** Dropping 512 dimensions shifts EmbeddingGemma 2's cosine distribution and margins.
  ADR 0016 calibrated `PhotoHitFilter` (`MIN_SCORE = 0,66`, `MARGIN = 0,06`), `SemanticEchoGuard` (`0,88`), and
  `EmbeddingSpaceClassifier` (`0,65`) on 768-dim vectors on Pixel hardware; changing dimensions before building the
  real-model on-device retrieval eval (backlog item 2) risks silent photo/routing regressions. Because `memory_vectors`
  is rebuildable and int8 is orthogonal to width, 256-dim MRL can still be layered on later (yielding `~12×` reduction)
  once measured on-device.
- **Int8 in RAM only (float32 on disk):** Saves RAM equally, but leaves `kist.db` and `.kistbackup` `4×` larger and
  forces `4×` more SQLite page reads and float-to-int8 quantisation work on every cold cache load.

## Consequences

- `20 000` 768-dim vectors now fit in `~15,6 MB` of flat RAM and `~15,5 MB` on disk, with `~4 ms` scan latency and
  negligible cosine error (`< 0,001`).
- All ADR 0016 thresholds remain valid without recalibration or vault re-embedding.
- Older v4–v10 `.kistbackup` restores upgrade cleanly through `KistDatabaseHelper.onUpgrade` to v11.
- Zero new dependencies; `VectorQuantizer` and `FlatInt8VectorSet` live in pure-JVM `:core:model` and remain reusable
  by future tooling such as a desktop backup viewer.
