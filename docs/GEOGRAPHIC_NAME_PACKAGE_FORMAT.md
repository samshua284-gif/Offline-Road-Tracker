# Verified Geographic Name Dataset Package

## Container format

A regional dataset is a ZIP file containing exactly two root-level files: `manifest.json` and `places.tsv`. Extra entries, directories, duplicate names, and path-based entries are rejected. The app continues to accept legacy plain UTF-8 TSV imports.

## Manifest

```json
{
  "packageSchemaVersion": 1,
  "datasetId": "oman-geographic-names",
  "datasetVersion": "2026.12",
  "region": "OM",
  "dataFile": "places.tsv",
  "featureCount": 1250,
  "sha256": "64-character-lowercase-sha256-of-places.tsv",
  "sources": [
    {
      "id": "oman-authority-release-id",
      "name": "Publishing authority or dataset provider",
      "url": "https://example.gov.om/dataset",
      "release": "source release identifier",
      "license": "exact applicable licence",
      "attribution": "required attribution text"
    }
  ]
}
```

The example values are illustrative, not a real authority or available dataset.

## TSV requirements for distributable packages

Use the documented 12-column TSV format:

1. feature ID
2. canonical source name
3. latitude
4. longitude
5. feature category
6. ISO country code
7. verified Arabic canonical name (optional)
8. canonical name source ID (must match a manifest source ID)
9. source feature ID (required)
10. canonical name language
11. legacy aliases (optional; searchable only, with unknown metadata)
12. structured alternate names JSON

Official/local alternate names and Arabic alternate names must include a source ID listed in the manifest and a non-empty source feature ID. Do not infer language or name type.

## Validation and replacement safety

The importer validates the package schema, identity/version/region, exact file names, ZIP entries, bounded uncompressed sizes, source metadata, HTTPS source URLs, licence and attribution fields, SHA-256, declared feature count, and per-feature source provenance. Existing TSV row, coordinate, language, and alias validation also runs.

Only after validation does import begin in the SQLite transaction. Any parsing or insertion failure rolls back the transaction, preserving the previously installed place index.

Limits: manifest 1 MiB; TSV 50 MiB; at most 100 source records. This package format does not itself download source data, prove that a licence permits redistribution, or add line/polygon geometry to the current point-based place index. Those require real reviewed source releases and a later geometry pipeline.
