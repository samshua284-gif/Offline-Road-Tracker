# Offline PMTiles Map Package Format

A ZIP package contains `manifest.json` and one to four PMTiles archives at `assets/<file>.pmtiles`. No directory entries, duplicate paths, or unlisted files are accepted.

## Manifest example: Road

```json
{
  "packageSchemaVersion": 1,
  "packageId": "oman-road",
  "version": "2026.12.1",
  "region": "OM",
  "layerType": "road",
  "sources": [
    {
      "id": "publisher-release-id",
      "name": "Dataset publisher",
      "url": "https://example.org/dataset",
      "release": "release identifier",
      "license": "exact licence",
      "attribution": "required attribution"
    }
  ],
  "assets": [
    {
      "file": "oman-road.pmtiles",
      "role": "vector",
      "sourceId": "publisher-release-id",
      "sourceLayer": "transportation",
      "sha256": "64 lowercase hexadecimal characters"
    }
  ]
}
```

Values are illustrative placeholders, not an available dataset. The vector `sourceLayer` must exactly match a layer inside the archive.

## Layer roles and rendering

- `road`: one vector MVT archive. The manifest must provide its exact `sourceLayer`; the local style draws this layer as roads.
- `satellite`: one raster imagery archive.
- `hybrid`: one raster archive and one vector MVT archive; imagery is drawn below the vector line layer.
- `terrain`: one raster-dem archive. The manifest must provide `encoding` as `mapbox` or `terrarium`; the local style renders a hillshade layer.

Each asset declares a source ID and SHA-256. The importer checks PMTiles v3 header ranges, tile count, tile type, manifest provenance and the required role combination. Terrain `raster-dem` archives must use PNG tile payloads so elevation RGB values are not degraded by lossy image compression. Limits: 1 GiB per archive, 2 GiB per package, 1 MiB manifest, 50 source records.

## Offline rendering

When a verified package is activated, the app builds a local-only MapLibre style using `pmtiles://file://` URLs. It does not load a remote base style for that selected package. Switching back to the online map restores the OpenFreeMap style. PMTiles files are local archives; MapLibre's offline-pack download/cache API is not used for them.

The initial local render styles are intentionally minimal: vector road lines, raster imagery, raster-plus-vector hybrid, and DEM hillshade. A complete cartographic basemap still needs well-designed source-layer styling, labels, glyphs/sprites where needed, and regionally reviewed datasets.

## Installation and licensing

The app extracts to a private staging directory, validates manifest/source/license/attribution fields and archive digests and headers, then promotes the staged package. A previous installed package is preserved until the staged package is activated successfully.

Manifest fields record provenance but do not prove that a publisher's licence grants offline redistribution. Verify the exact licence and redistribution rights before publishing or bundling a dataset.


## Optional offline labels and glyphs

A vector asset may include an optional `labels` object. Labels are rendered only when the package also includes a verified local `glyphs` collection. Existing schema-v1 packages without these fields remain valid and keep their previous rendering behavior.

Example additions to a package manifest:

```json
{
  "glyphs": {
    "template": "glyphs/{fontstack}/{range}.pbf",
    "fontStack": "Noto Sans Regular",
    "files": [
      {
        "file": "glyphs/Noto Sans Regular/0-255.pbf",
        "sha256": "64 lowercase hexadecimal characters"
      }
    ]
  },
  "assets": [
    {
      "file": "oman-road.pmtiles",
      "role": "vector",
      "sourceId": "publisher-release-id",
      "sourceLayer": "transportation",
      "sha256": "64 lowercase hexadecimal characters",
      "labels": {
        "sourceLayer": "place",
        "field": "name",
        "fontStack": "Noto Sans Regular",
        "minZoom": 5,
        "maxZoom": 16,
        "textSize": 12
      }
    }
  ]
}
```

The ZIP must include every glyph file declared in the manifest at its exact path. Each PBF file is SHA-256 checked, and ranges must cover aligned blocks of 256 Unicode code points. The local style points MapLibre at the app-private extracted glyph directory using a `file://` URL. Label layers use collision avoidance and a halo for legibility.

The package producer must include all glyph ranges required by the actual names and configured font stack. This import/render support does not supply geographic names or glyph data by itself; publishers must create and license those files, verify the vector source-layer and name-field schema, and include the exact source attribution. A missing glyph range can cause some characters to be absent. The current label object intentionally supports one verified font stack and one text field per vector asset; multilingual name selection and richer cartographic priorities remain later work.


## Multiple label classes and collision priority

A vector asset may use `labelLayers` instead of the legacy single `labels` object. The legacy object remains supported for existing packages. A package must use one form per asset, not both.

```json
"labelLayers": [
  {
    "id": "settlements",
    "sourceLayer": "place",
    "field": "name",
    "fontStack": "Noto Sans Regular",
    "minZoom": 5,
    "maxZoom": 16,
    "textSize": 12,
    "priority": 10
  },
  {
    "id": "watercourses",
    "sourceLayer": "waterway",
    "field": "name",
    "fontStack": "Noto Sans Regular",
    "minZoom": 9,
    "maxZoom": 17,
    "textSize": 11,
    "priority": 20,
    "textPadding": 3,
    "textColor": "#315F86",
    "haloColor": "#FFFFFF",
    "haloWidth": 1.2
  },
  {
    "id": "natural-features",
    "sourceLayer": "natural",
    "field": "name",
    "fontStack": "Noto Sans Regular",
    "minZoom": 8,
    "maxZoom": 17,
    "textSize": 12,
    "priority": 30
  }
]
```

Each entry identifies a real source layer and name property supplied by the publisher; the examples are illustrative and must not be assumed to exist in a particular PMTiles archive. Up to 16 label classes are accepted per vector asset. IDs must be unique in the package. Lower numeric priority values are configured first in the style's symbol sort order; MapLibre collision handling suppresses overlapping labels according to placement availability. Zoom limits, text size, padding, and colors are validated. This is configurable layer ordering, not a substitute for reviewing the source data for duplicate or conflicting geographic names.


## Label placement for point and linear features

Each `labelLayers` entry may optionally define:

- `placement`: `point` (default), `line`, or `line-center`. Use `line` for named rivers, wadis, roads, and other linear geometries; use `point` for settlements and point features.
- `rotationAlignment`: `map` or `viewport`. The default is `viewport` for point labels and `map` for line labels.
- `maxAngle`: maximum permitted angle between adjacent glyphs, 0–180 degrees (default 45).
- `symbolSpacing`: spacing for repeated line symbols, 1–2000 (default 250).
- `fallbackField`: optional secondary property used only when the primary name property is absent, for example `name` with `name:ar` as fallback. It does not translate or invent a name.

Example for a named watercourse:

```json
{
  "id": "watercourses",
  "sourceLayer": "waterway",
  "field": "name",
  "fallbackField": "name:ar",
  "fontStack": "Noto Sans Regular",
  "minZoom": 9,
  "maxZoom": 17,
  "textSize": 11,
  "priority": 20,
  "placement": "line",
  "rotationAlignment": "map",
  "maxAngle": 35,
  "symbolSpacing": 300
}
```

The source geometry must actually be linear for `line` placement. These options control MapLibre symbol placement; they do not establish that a source layer contains wadis or rivers, and the package publisher remains responsible for verifying the layer geometry and name attributes.


## Building the first importable Oman road package

Run the Python builder at scripts/build_oman_road_package.py or dispatch the Build Oman offline road map package workflow. The builder resolves the current hotosm_omn_roads item from the HOT Oman STAC catalog at runtime; it does not hardcode an expiring asset URL.

The builder downloads only the published roads PMTiles asset, enforces the allow-listed HOT S3 host and a 64 MiB limit, checks the advertised size, validates PMTiles v3 section ranges and MVT tile type, and inspects the embedded metadata. It requires the exact roads vector source layer, an ID and highway classification, and at least one source-backed name field. It then creates an importer-compatible ZIP with the original PMTiles bytes, SHA-256, current HOT item ID/date, ODbL-1.0, and OpenStreetMap attribution.

This first package draws the verified road vector layer but deliberately does not include text labels: the importer requires actual licensed local glyph PBF files before enabling labels. The package is not a complete cartographic basemap, has a maximum zoom of 12 in the currently audited release, and reflects crowdsourced OSM coverage. It must be imported by the app's PMTiles package importer; it is not bundled into the APK.


## Arabic road labels and offline font glyphs

The road package includes source-backed labels using the verified HOT vector source layer roads. The primary field is name_ar and the fallback is name_en; no translation is generated. Labels follow the road line geometry and use collision avoidance at zoom levels 8–12.

Glyph PBFs are downloaded from a pinned Protomaps basemaps-assets commit, not from a floating latest URL. The package contains the exact Unicode ranges required for Latin, Arabic, Arabic Supplement/Extended, and Arabic Presentation Forms. Every glyph file is included in the manifest with SHA-256, the Noto Sans font stack, its pinned source commit, and the SIL Open Font License 1.1 provenance. The glyphs are stored locally inside the imported package, so label rendering does not need an online font server.

The style uses the normal Glyph-PBF path and deliberately does not set the MapLibre Native font-faces property. MapLibre Native issue 4513 documents an RTL ordering defect in the font-faces/HarfBuzz path; the issue author reports the default Glyph-PBF path preserves RTL order. This avoids the known problematic path, but a real Android-device visual check is still required before claiming Arabic labels render correctly on all devices and MapLibre versions.

This does not turn crowdsourced OSM names into official Omani names. Arabic labels appear only where the upstream name_ar property is present; name_en is used only as an explicit source field fallback.
