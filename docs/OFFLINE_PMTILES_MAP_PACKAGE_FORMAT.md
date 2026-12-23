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

Each asset declares a source ID and SHA-256. The importer checks PMTiles v3 header ranges, tile count, tile type, manifest provenance and the required role combination. Limits: 1 GiB per archive, 2 GiB per package, 1 MiB manifest, 50 source records.

## Offline rendering

When a verified package is activated, the app builds a local-only MapLibre style using `pmtiles://file://` URLs. It does not load a remote base style for that selected package. Switching back to the online map restores the OpenFreeMap style. PMTiles files are local archives; MapLibre's offline-pack download/cache API is not used for them.

The initial local render styles are intentionally minimal: vector road lines, raster imagery, raster-plus-vector hybrid, and DEM hillshade. A complete cartographic basemap still needs well-designed source-layer styling, labels, glyphs/sprites where needed, and regionally reviewed datasets.

## Installation and licensing

The app extracts to a private staging directory, validates manifest/source/license/attribution fields and archive digests and headers, then promotes the staged package. A previous installed package is preserved until the staged package is activated successfully.

Manifest fields record provenance but do not prove that a publisher's licence grants offline redistribution. Verify the exact licence and redistribution rights before publishing or bundling a dataset.
