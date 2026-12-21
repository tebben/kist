# ADR 0013 — Location, Place Names and Known Places

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

The owner wants to ask things like "where did I park" or "that restaurant in Ghent". Kist already kept EXIF GPS of imported photos, but only as formatted text (`raw_memories.exif_location`) that went into search as numbers. Notes had no location. Turning coordinates into names normally means a network geocoder, which conflicts with Kist being local-first. A Home zone with hundreds of notes would also drown every place search.

## Decision

1. **Record location, opt-in.** Notes and in-app camera shots get the phone's location from the platform `LocationManager` (no Play services SDK). The first in-app capture asks once ("Save where you are?"), after it is saved, then Android's own prompt (approximate is fine). Imported and shared images keep only their own EXIF GPS. Stored in `memory_locations`, written once.
2. **Offline town names by default.** A bundled index of GeoNames places with more than 1 000 inhabitants (172 220 places, 2,3 MB, CC BY 4.0, built by `tools/geo/build_offline_places.py`) names the nearest town within 25 km. Nothing leaves the phone.
3. **Street names only by opt-in.** Local Engine > Places can turn on Android's platform `Geocoder`. `PlatformGeocoder.streetLabel` takes two numbers and nothing else; note text, OCR, images and file names never reach it. Memories inside a known place are never sent. When `Geocoder.isPresent()` is false the switch is disabled and town names keep working.
4. **Slow backfill.** "N can be geocoded" starts `GeocodeWorker`: at most one request per 1,5 s, 5 s → 5 min doubling pauses on errors, WorkManager backoff after six failures in a row, network constraint, resumable (every answer is stored as it arrives), cancelable, with progress. New captures are named by the same worker when the opt-in is on.
5. **Known places.** Home, Work or any named zone with a 50 m–2 km radius, set where the user stands or from a suggested cluster ("6 memories near Ledeberg"). Inside one, a memory shows the place name, is not geocoded, and its place text stays out of the FTS row, the embedding and model prompts, so Home never dominates results. The note itself stays searchable, and Vault offers an `@HOME` style filter chip per place.
6. **Search.** Only place names are indexed (`PlaceLabels.searchable`), never bare coordinates. When a place name changes, only that memory is re-embedded and its FTS row rewritten (`refreshPlaceIndexLocked`); OCR, AI summary and Space stay untouched, so no full re-index is needed.
7. **Backups include location.** Coordinates, place names and known places are part of the memory, so a backup carries them like any other enrichment (owner's decision).
8. **GPS of shared photos (2026-12-21, owner's decision).** Android redacts GPS from `content://media` reads, so Kist asks for the original with `ACCESS_MEDIA_LOCATION` + `MediaStore.setRequireOriginal`, and the photo picker is asked to keep location. Google Photos, chat apps and some galleries share through their own provider instead and send a copy without GPS; no flag reaches those bytes. So one opt-in key in Settings > Places ("Allow photo locations") also asks for photo library read (`READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE` up to Android 12; "selected photos only" counts as not allowed). When a shared image arrives without GPS, Kist finds that one photo's original (the MediaStore URI Google Photos wraps in its share URI, else the file name confirmed by byte size or EXIF capture time, one unique match only), opens it unredacted and keeps only its coordinates as an `EXIF` row in `memory_locations`. The vault copy and `raw_memories` stay as shared. Turning the key on also backfills photos saved earlier without a location, by their stored file name. Photos only in the cloud have no original on the phone and stay without a location.

## Consequences

- New runtime permissions `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` (foreground only), and, opt-in for shared photos, `ACCESS_MEDIA_LOCATION` with photo library read, used only to find the original of a photo the user saved. Play's Data safety form must declare location, and that coordinates can leave the device when street names are on.
- Database version 6; version 5 is reserved for the database performance change.
- APK grows by about 2,3 MB; the index takes about 4 MB of heap once loaded.
- GeoNames attribution is shown in Local Engine > Places.
