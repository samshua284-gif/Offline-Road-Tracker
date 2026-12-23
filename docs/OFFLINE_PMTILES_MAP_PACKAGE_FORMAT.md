# Offline PMTiles Map Package Format

A ZIP package contains `manifest.json` and one to four PMTiles archives at `assets/<file>.pmtiles`. No directory entries, duplicate paths, or unlisted files are accepted.

## Manifest example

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
      "sha256": "64 lowercase hexadecimal characters"
    }
  ]
}
```

Values are illustrative placeholders, not an available dataset.

## Layer roles

- `road`: vector MVT archive.
- `satellite`: raster imagery archive.
- `hybrid`: both vector and raster archives.
- `terrain`: raster-dem archive.

Every asset declares a source ID and SHA-256. The importer checks PMTiles v3 header ranges, tile count, and tile type. Limits: 1 GiB per archive, 2 GiB per package, 1 MiB manifest, 50 source records.

## Installation

The app extracts to a private staging directory, validates manifest/source/license/attribution fields and archive digests and headers, then promotes the staged package. A previous installed package is preserved until activation succeeds.

This is an archive installation and verification format. It does not itself provide data downloads, prove legal redistribution rights, or connect archives to map rendering. Rendering/style integration and reviewed regional data catalogs remain separate work.
