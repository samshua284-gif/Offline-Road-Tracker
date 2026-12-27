# Offline Road Tracker

An Android GPS trip recorder and offline-map application, built with Kotlin, Jetpack Compose, MapLibre Native, and GitHub Actions.

## Implemented application features

- Arabic-first Android interface with day/night map appearance and configurable travel, distance, speed, and voice settings.
- GPS trip recording through a foreground service, including elapsed time, distance, current speed, route points, and a locally stored trip history.
- Saved places with local persistence.
- Offline place-search database with Arabic and alternate-name fields; search runs against the local database and does not require a network request. A separate GeoNames Oman package pipeline indexes named mountains, hills, peaks, ranges, ridges, passes, valleys/gorges (shaab), relief, wadis, streams, canals, springs, falls and lakes as source-authentic point features. HOT/OSM indexes populated places, waterways and named roads/streets. Names are kept verbatim (Arabic first where the source carries it, never translated or transliterated), and the same name+family near the same place is kept once across sources.
- Import and local installation of validated PMTiles v3 map packages. The importer checks package metadata, asset roles, file hashes, source attribution, vector/raster tile types, and local glyph files before activating a package. Package replacement uses a staging/backup flow to preserve an existing installation if activation fails.
- A MapLibre offline-region downloader for the approved OpenFreeMap bright and dark road styles. The current region-download safety limits are 3,000 resources or 50 MB per download.
- A background asset downloader with HTTPS-only transfers, redirect checks, optional SHA-256 verification, progress reporting, retries, and atomic destination replacement.

## Map data and package pipelines

### Road

The Oman road-package workflow resolves current HOT Oman releases for roads, waterways, populated places, buildings, airports, sea ports, railways, cultural places, health and education facilities, financial services, and points of interest; verifies their PMTiles v3 structure and source metadata; downloads pinned Arabic-capable glyph files; and creates an importable package with release provenance, SHA-256 digests, license information, and attribution.

The package draws every layer's native geometry (polygon fill, line, point) and source-backed Arabic/English labels where the published source data includes the required name fields. Labels remain visible when zooming beyond the tile maximum instead of disappearing: each style source declares the tile zoom range read from its PMTiles header, so MapLibre overzooms the deepest tiles (road 12, satellite/terrain 11) rather than requesting missing tiles, and label layers stay visible to zoom 24. Place labels win label collisions. The bundled place index is seeded once per seed version and re-import replaces rows by their recorded source, so updating over an existing index cannot fail with a UNIQUE constraint. Place, mountain, valley/shaab, relief and wadi names from the local index are drawn above all four offline layers using local glyphs only; road/street and waterway line labels come from the vector packages. OSM/HOT coverage is crowdsourced and may be incomplete; it is not an official government map.

### Terrain

The terrain package clips Copernicus DEM GLO-30 to Oman, encodes it as Terrarium raster-DEM PMTiles at 35 m processing resolution to zoom 12, and renders elevation colour relief under hillshade offline at every zoom (true 256px DEM tiles, tiles from zoom 0), so mountain features stay visible when zooming out. Copernicus DEM is a digital surface model (DSM), not bare-earth terrain.

### Satellite and Hybrid

Satellite is a cloud-screened Sentinel-2 true-colour mosaic clipped to Oman at 30 m processing resolution to zoom 12 (native visible-band sampling is 10 m; no finer detail is claimed). Hybrid composes that raster beneath the full road vector package (roads, places, buildings, landmarks and their labels). Satellite and hybrid are deliberately distinct: satellite is pure true-colour imagery carrying labels only (no drawn road/building geometry), while hybrid mutes the imagery under the full vector geometry (roads, waterways, places, buildings, landmarks and labels). Terrain carries the full geometry above the relief. An overlay layer the package already carries is never drawn twice; all four layers work offline.

### World base around Oman

Every offline layer draws over a bundled Natural Earth 1:110m Admin-0 countries base (public domain, `app/src/main/assets/world-base.geojson`, about 228 KB) so neighbouring countries and the sea remain visible around Oman instead of Oman alone in black. Because the satellite/hybrid/terrain raster tiles are opaque JPEG outside Oman, a sea-coloured mask with an Oman-shaped hole covers that rectangle outside Oman with neighbouring land over it; the mask fades out by zoom 12 so the simplified border never cuts real coastal imagery. Country and sea labels are Arabic-first. No extra download is needed and it works fully offline. Layer styles are cached and preloaded so switching layers does not rebuild the style on every tap.

## Four distinct map types

The application and package format retain four separate map identities:

| Layer | Required package content |
|---|---|
| Road | Vector |
| Satellite | Raster imagery |
| Hybrid | Raster imagery plus vector overlays |
| Terrain | Raster DEM |

Hybrid is a composition of the corresponding imagery and vector releases. It must not duplicate labels or combine unverified releases.

## Data, licensing, and offline-use policy

- Use only data sources whose applicable terms permit the intended download, local storage, and redistribution.
- Preserve source release, license, attribution, and per-asset SHA-256 provenance.
- Do not bulk-download public OpenStreetMap tile servers.
- Do not present missing imagery or elevation as fabricated data, or claim higher native resolution than the source.
- Keep alternate names searchable without drawing every alias as a duplicate map label.
- Do not infer line or polygon geometry from a point-only place-name record.

## Build the Android app

Open the repository in Android Studio or run:

```bash
gradle assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds the APK on pushes to `main` and uploads it as a workflow artifact.

## Relevant data workflows

- `.github/workflows/build-oman-road-package.yml` — builds and uploads the verified Oman road PMTiles package.
- `.github/workflows/download-copernicus-dem.yml` — runs the Copernicus DEM source-tile workflow.
- `.github/workflows/audit-oman-sources.yml` — audits the Oman geographic data sources.

## Remaining work

- Complete country-wide offline package production and automatic download/verification/local installation for all four layers.
- Complete a licensed Satellite imagery mosaic pipeline and the corresponding Hybrid composition.
- Complete DEM country coverage, terrain derivatives, and installation as an offline Terrain package.
- Expand verified offline geographic-name coverage to authoritative local names; GeoNames point records are not converted into fabricated lines or areas.
- Validate the full download, install, map rendering, search, and trip-recording workflow on physical Android devices.

A successful CI build verifies compilation and the configured automated checks; it does not by itself establish physical-device or full offline-map coverage.
