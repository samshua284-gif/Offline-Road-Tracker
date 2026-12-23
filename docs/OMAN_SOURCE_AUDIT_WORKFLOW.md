# Oman four-map source audit

The Oman source audit resolves the source inputs for all four planned offline map types. The registry stores a single Oman bounding box used by the imagery and elevation audits:

- **Road:** HOT/OSM Oman waterways and populated-place STAC collections (GeoParquet plus PMTiles).
- **Satellite:** Sentinel-2 Collection 1 Level-2A scenes from Earth Search STAC. It selects a low-cloud recent scene per MGRS tile and records true-colour assets. The selected scenes are inputs to a later cloud-masked national mosaic, not a finished mosaic.
- **Hybrid:** the same satellite raster source combined with the road vector sources; it is a composition, not a separate imagery source.
- **Terrain:** Copernicus DEM GLO-30 Public and GLO-90 tile inventories. The audit records which 1-degree grid cells are listed in each public bucket.

Run locally:

```bash
python -m unittest discover -s tests -v
python scripts/audit_oman_sources.py --output artifacts/oman-source-audit.json
```

Or run the separate GitHub Actions workflow **Audit Oman geographic data sources** manually. It uploads a JSON source audit. This workflow does not alter the APK or download the full imagery/DEM archive.

## Resolution and data-quality limits

- Sentinel-2 visible RGB bands are 10 m ground-sampling distance. This is satellite imagery, not street/building-level imagery. A national mosaic needs cloud masking and pixel selection across multiple scenes.
- Copernicus DEM GLO-30 Public is not complete for every tile worldwide. GLO-90 is a lower-resolution alternative; do not silently label 90 m data as 30 m.
- Copernicus DEM is a Digital Surface Model (DSM), including vegetation and buildings, not a bare-earth terrain model (DTM).
- DEM tile-list entries are intersected with a rectangular Oman area of interest for this audit. Unlisted grid cells may be sea or outside the country; a verified land boundary is required before reporting coverage gaps.
- HOT vector source-layer names and GeoParquet geometry/attribute schemas must be inspected from the exact resolved release before map package generation.
- OSM and GeoNames names are not automatically official Omani spellings. Arabic display requires an explicit source-provided Arabic value and provenance.
- The official Oman mapping authority describes map review/approval responsibilities and a catalogue that includes image, elevation, point-cloud, and map products. Obtain the necessary access, licensing, and publication approvals before distributing official Oman map products.

## Data products still to build

This audit does not yet create PMTiles or raster tiles. The next production stage must:
1. Download the exact resolved release assets and verify upstream checksums where supplied.
2. Inspect source-layer and property names, coordinate reference systems, geometry types, and raster metadata.
3. Build the road vector archive and source-backed geographic-name index.
4. Create a cloud-masked Sentinel-2 RGB mosaic and convert it to a raster package.
5. Build DEM-derived elevation, hillshade, and optional contours, recording per-tile resolution and missing coverage.
6. Compose Hybrid from the same satellite and road release IDs.
7. Generate app-format ZIP packages with manifests, checksums, attribution, licences, and source versions; validate each package before distribution.

The same source interfaces and processing stages can later be parameterized by country AOI and country-specific official sources for worldwide map coverage.


## HOT Oman asset inspection

The audit downloads the published HOT Oman GeoParquet and PMTiles assets (with a strict 64 MiB per-asset limit) from the allow-listed HOT S3 host. It verifies the advertised file sizes, calculates SHA-256 digests, and inspects the actual PMTiles v3 metadata and GeoParquet schema.

The report records real vector tile layer IDs and property fields from PMTiles metadata, plus GeoParquet column names, geometry column, geometry types, row count, CRS and bounding metadata when supplied. These values are source-derived; package manifests and label-layer settings must use the exact inspected layer IDs and fields, never the illustrative examples above.

This inspection does not yet create the final map package, simplify or clip geometries, create a national satellite mosaic, or generate DEM derivatives. The downloaded data are held only in the workflow runner and the report artifact contains metadata and checksums, not the full source datasets.


## Full HOT Oman catalog discovery

In addition to the two selected and deeply inspected source releases, each audit enumerates all child collections in the Oman HOT STAC catalog. For every collection it records the collection ID/title/license, newest item ID and timestamp, and published asset names, URLs, formats, roles, sizes and checksums where supplied.

This inventory is used to identify whether additional layers such as roads, points of interest, buildings or natural features are actually published for Oman. The presence of a collection is not proof that its coverage, geometry, attributes or redistribution conditions are suitable; candidate layers must be inspected before adding them to map packages.
