# Oman geographic data sources and import rules

This registry identifies reproducible, redistributable source datasets for the first Oman offline-map data release. It is a source specification, **not a claim that Oman data has already been downloaded, bundled, or installed in the app**.

## Confirmed open sources

### HOT / OpenStreetMap waterways

The HOT country export publishes an Oman `waterways` collection in its STAC catalog. The layer selects OSM water-related tags (`waterway`, `water`, and selected `natural` values) and provides GeoParquet for full attributes/geometry and PMTiles for map display. Its source schema documents OSM feature IDs, `name`, English/local-language name fields where mapped, and EPSG:4326 geometry. The data is ODbL 1.0; attribution to OpenStreetMap contributors is required.

This is the best initial source for mapped watercourse geometry. It does **not** mean every stream is a named wadi, and it does not guarantee complete rural coverage. Keep the source tags and geometry so the app does not silently turn generic streams into named wadis.

### HOT / OpenStreetMap populated places

The Oman `populated_places` collection is suitable for settlements. It includes mapped city/town/village/hamlet and residential features. Residential polygons must not be treated as named villages unless the source actually supplies a name and settlement classification.

### GeoNames Oman country extract

GeoNames provides a country-specific Oman text extract, with feature classes/codes for mountain and hydrographic features. The dataset is CC-BY and may be used commercially with attribution. It is provided as-is, so it is a complementary gazetteer, not an official authority.

GeoNames features are point records. They can add searchable named mountain/stream candidates, but they do not provide the real line geometry of a wadi or the area boundary of a mountain. Do not fabricate those geometries from points. Alternate-name files are separate and must be versioned and attributed separately.

## Import and display rules

1. Resolve current HOT assets from the STAC catalog on each data build. Do not rely on guessed or stale direct-download URLs.
2. Keep source feature IDs, source item/version, geometry type, original names, language metadata, and license provenance.
3. Generate PMTiles for visible line/area features and a searchable name package from the same source snapshot.
4. For watercourses, preserve the source classification. A mapped stream is not automatically a locally named wadi.
5. Display Arabic only when supplied as Arabic text by a source with provenance. Never transliterate an English name and present it as verified Arabic.
6. Deduplicate by source feature identity and spatial geometry, not by name similarity alone.
7. Do not promote GeoNames or OSM names to an official Omani spelling. Official/local names need a verified Omani source or explicit source-backed local name tag.
8. Do not claim complete national coverage; publish per-layer feature counts, name coverage, geometry counts, source timestamp, and validation report.

## Important coverage gap

The HOT waterways layer covers water features, not mountain names as a dedicated class. GeoNames can supply point candidates for mountains/hills/peaks/ranges, but does not supply mountain extent polygons. A redistributable official Omani gazetteer or geospatial layer is still needed to establish authoritative local names and line/polygon extents for wadis and mountains.

## Registry

The machine-readable source registry is `data/sources/oman-geographic-sources.json`. Any package generator must read that registry and embed the actual resolved item IDs, release dates, hashes, source URLs, licenses, and attribution into its package manifest.

## References

- HOT layer definitions, formats, columns, and ODbL attribution: https://hotosm.github.io/hot-data-exports/reference/contents/
- HOT STAC dataset discovery: https://hotosm.github.io/hot-data-exports/use/find-datasets/
- GeoNames country downloads and CC-BY terms: https://www.geonames.org/export/
- GeoNames overview and source limitations: https://www.geonames.org/about.html
- OpenStreetMap ODbL: https://www.openstreetmap.org/copyright
