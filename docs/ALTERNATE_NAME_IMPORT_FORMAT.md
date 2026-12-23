# Structured Alternate Place Names

## Purpose

The offline place index supports multiple names for one geographic feature. Alternate names are search aliases, not additional map labels. The map continues to render one selected canonical display name per feature and scale.

## TSV compatibility

The importer keeps accepting the existing 6-, 10-, and 11-column TSV layouts. The eleventh column remains a legacy pipe-separated list of alternate names.

A new optional twelfth column contains a UTF-8 JSON array. Each item represents one alternate name:

```json
[
  {
    "name": "Wadi Example",
    "language": "en",
    "type": "local",
    "source": "National Mapping Authority",
    "sourceId": "feature-123"
  },
  {
    "name": "وادي المثال",
    "language": "ar",
    "type": "official",
    "source": "National Mapping Authority",
    "sourceId": "feature-123"
  }
]
```

## Field rules

- `name` is required, non-empty, and preserves the source spelling and script.
- `language` is a BCP-47-style language tag when known; an empty value means the source did not provide one. Never infer a language from the script alone.
- `type` is one of `official`, `local`, `historic`, `transliteration`, or `other`.
- `source` and `sourceId` identify the origin of that particular name when available.
- Keep the existing per-feature source metadata as well; alternate-name metadata supplements rather than replaces it.
- Bound the number and length of names per feature, reject malformed JSON, and import the entire dataset transactionally.
- Index each alternate spelling for offline search, but do not promote it to a visible map label merely because it was searched.

## Backward compatibility

Legacy pipe-separated names must remain searchable after migration. Because those old values have no recorded language or name type, retain them as unknown-language `other` aliases; do not fabricate metadata. New datasets should use the twelfth-column structured format.