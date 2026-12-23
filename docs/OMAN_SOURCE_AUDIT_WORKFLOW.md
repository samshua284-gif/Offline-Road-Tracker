# Oman geographic data source audit

The repository includes a reproducible STAC resolver at `scripts/audit_oman_sources.py`. It reads `data/sources/oman-geographic-sources.json`, discovers the Oman country catalog from the HOT root catalog, resolves the registered collection IDs, chooses the latest published STAC item, and records the available GeoParquet/PMTiles asset URLs and upstream metadata. It also checks the GeoNames country archive response headers.

Run locally:

```bash
python scripts/audit_oman_sources.py --output artifacts/oman-source-audit.json
python -m unittest discover -s tests -v
```

Or run the separate GitHub Actions workflow **Audit Oman geographic data sources** manually. It uploads a 30-day JSON audit artifact. This workflow does not change the APK, download large source archives, or publish a map package.

## Safety and scope

- STAC asset URLs are resolved at run time; expiring or replaced URLs are not hardcoded.
- STAC JSON and asset URLs must use HTTPS and the registered HOT host.
- The resolver fails closed if the Oman country catalog, a registered collection, an item, or expected assets cannot be found.
- The audit records source item IDs, timestamps, asset URLs, file sizes/checksums when supplied, license and attribution from the registry.
- It does not assume the PMTiles vector source-layer names or GeoParquet field schema. Those must be inspected against the actual upstream release before a package can be generated.
- It does not translate English names into Arabic or assert that mapped waterways are officially named wadis.
- The current app's geographic search database is point-based. Line and polygon geometry must remain in the map data until a geometry-aware search/index format is implemented.

This is the first executable source-discovery stage, not a finished Oman map-data release. A later data-build stage must inspect the resolved PMTiles metadata and GeoParquet schema, create the two app-supported package formats, validate checksums and feature counts, and retain complete provenance.
