# ADR 0017 — Map View: MapLibre Native, Opt-in OpenFreeMap Tiles

- **Date:** 2026-12-17
- **Status:** Accepted

## Context

The owner wants to browse memories by place (grouped when close together, regrouping on zoom, filtered by Space,
tap to open), see a memory's spot from the inspector, and set known places (ADR 0013) on a map with a pin and a
visible radius instead of "where I stand". Most map SDKs need Google Play services or an API key, and every tile
request tells the tile host which area is on screen, which sits badly with Kist's local-first stance.

## Decision

1. **Renderer: MapLibre Native Android** (`org.maplibre.gl:android-sdk`, BSD-2, no Play services), hosted in Compose
   through `AndroidView` (`ui/map/KistMap`). Its GeoJSON clustering (supercluster, a spatial index in the native
   core) groups pins and regroups them on every zoom. The Compose wrapper `maplibre-compose` was skipped for now:
   it needs `compileSdk` 37 and a Gradle plugin.
2. **Base map, two modes.**
   - *Built-in (default):* Natural Earth 1:50m land and country borders (public domain, about 1,5 MB of GeoJSON in
     `assets/map/`). No network at all.
   - *Online tiles, opt-in:* OpenFreeMap vector tiles (OpenStreetMap data, OpenMapTiles schema, no key, no
     account). Turned on in Local Engine > Places > MAP TILES. The tile host sees the viewed area, never memories,
     pins or text: pins are drawn on the phone from a local GeoJSON source.
3. **Offline areas.** With online tiles on, the Vault map's SAVE AREA key downloads the visible area into
   MapLibre's offline database, from zoom 0 to the deepest zoom that keeps the download under 3 000 tiles
   (OpenFreeMap's per-download limit, `MapGeo.offlineMaxZoom`). With online tiles off, saved areas still show:
   the style keeps the tiles source and `MapLibre.setConnected(false)` blocks every request.
4. **K.01 style** (`KistMapStyle`), built from the app palette: flat graphite (dark) or matte stone (light), no POIs
   or icons, hairline roads, quiet caps labels. Markers are drawn as bitmaps in the keycap language: count keys for
   groups (yellow when their tray is open), square dots for single memories, hairline tags for known places.
5. **Where it lives.** A MAP key next to the search mode key in Vault switches LIST / MAP, so the three-key keybed
   stays. The map uses the same Space, type and known-place filters and the same search: with a query only hits
   are clustered, other memories are dim dots, and the map frames all hits. The inspector shows a small still map
   that opens the Vault map on that memory. Known places are edited full screen: drag the map under a fixed pin,
   pick the radius, see how many memories fall inside.

## Consequences

- APK grows by about 13 MB of native code per ABI (arm64 release) plus the Natural Earth assets.
- No new permission: `INTERNET` exists, and the location permission is only used by the picker's HERE key.
- Attribution is shown on every map: "© OpenFreeMap © OpenMapTiles © OpenStreetMap" with tiles, "Natural Earth"
  without.
- `kist_map/online_tiles` travels in backups; saved offline areas do not (they are a cache and can be saved again).
- Robolectric cannot load the native renderer, so JVM screenshots show a placeholder grid with the pins; the real
  map has to be checked on the phone.
