# Global map-layer source and style policy

This catalog defines the four distinct offline map products used by the app. It is a source-selection and acceptance policy, not a claim that all global packages have already been built or that every source has uniform coverage.

## The four identities

| Layer | Native data | Offline package | Visual identity |
|---|---|---|---|
| Road | OSM vector data, with separately licensed Overture and gazetteer supplements | One vector PMTiles archive | Neutral cartographic basemap, hierarchical roads, water, land use, buildings, POIs and non-overlapping labels |
| Satellite | Sentinel-2 L2A natural-colour imagery; Landsat fallback | One raster PMTiles archive | True-colour imagery only; no road labels baked into the pixels |
| Hybrid | The same imagery package plus the same verified Road vectors | Raster + vector PMTiles archives | Satellite underneath; restrained road casing, boundaries, hydrography and readable labels above |
| Terrain | Copernicus DEM GLO-30, GLO-90 fallback, SRTM fallback | One raster-dem PMTiles archive | Real elevation-derived relief, hillshade and optional contours; not merely a recoloured road map |

## Source selection

### Road
- Primary geometry: OpenStreetMap regional/country extracts or a pinned planet snapshot. OSM is ODbL; preserve contributor attribution and comply with share-alike obligations where applicable.
- Complements: Overture Transportation/Base/Buildings/Places. Never assume one license for all themes: transportation and OSM-derived content may be ODbL, while Places may be CDLA-Permissive, Apache or CC0 depending on source. Retain per-feature provenance.
- Names: source-backed OSM names, GeoNames and verified national gazetteers. Keep alternate and multilingual names searchable; draw one collision-managed primary label per feature.
- Boundaries: official national authority first. A global reference is a fallback only, must carry its authority level and must not override a verified national source.

### Satellite
- Primary open global source: Sentinel-2 Level-2A. Natural-colour RGB bands have 10 m native resolution. Build cloud/shadow-masked composites from multiple scenes and preserve scene/date/processing metadata.
- Fallback/history: USGS Landsat Collection 2 Level-2. Multispectral imagery is generally 30 m; do not present it as equivalent to Sentinel-2.
- Do not use public XYZ tile endpoints as an offline imagery source unless their terms explicitly allow bulk download, caching and redistribution. Commercial imagery is excluded unless the exact license grants offline packaging and redistribution rights.

### Hybrid
- Compose the raster imagery and vector layers locally. Reuse the same versioned imagery and road assets as the standalone layers so roads, boundaries and names do not drift between Road and Hybrid.
- Do not burn road labels into satellite pixels. Keep labels and overlays separate so they can be switched and restyled.

### Terrain
- Primary: Copernicus DEM GLO-30 Public where tiles are actually available; fallback GLO-90; SRTM 1 arc-second only where coverage/void checks and provenance pass.
- Copernicus GLO-30/GLO-90 are DSM products: they include vegetation and buildings. Never describe them as bare-earth DTM.
- Preserve vertical datum and source resolution. Derive hillshade/contours from numeric elevation; do not replace missing data with invented relief.

## Package and quality gates
1. Every asset must declare its file, role, sourceId and SHA-256. Its sourceId must resolve to exactly one source record carrying the pinned release/item ID, source URL, exact license and attribution; package builders must also preserve the PMTiles bounds and zoom metadata from the archive header. The importer rejects packages whose asset references are ambiguous or whose checksums do not match.
2. Do not merge datasets with incompatible licenses or erase feature-level lineage.
3. Clip geographic features to verified country polygons, not bounding rectangles.
4. Inspect PMTiles metadata and actual source-layer names before rendering; never assume a layer name based on a schema example.
5. Reject missing licenses, missing attribution, invalid geometry, unverified labels, false resolution claims and incomplete coverage presented as complete.
6. Keep each layer independently installable, removable and updateable. Hybrid references the same road and imagery package releases rather than creating a competing dataset.
7. Keep the current visual profile of each map type; source improvements must not silently change its cartographic identity.

## Official references
- [OpenStreetMap license FAQ](https://osmfoundation.org/wiki/Licence_and_Legal_FAQ) and [tile usage policy](https://operations.osmfoundation.org/policies/tiles/).
- [Overture themes and FAQ](https://overturemaps.org/about/faq/) and [per-theme attribution/licensing](https://docs.overturemaps.org/attribution/).
- [Copernicus Sentinel-2 data](https://dataspace.copernicus.eu/data-collections/copernicus-sentinel-missions/sentinel-2) and [Sentinel data license](https://cds.climate.copernicus.eu/licences/ec-sentinel).
- [USGS Landsat access](https://www.usgs.gov/landsat-missions/landsat-data-access) and [redistribution FAQ](https://www.usgs.gov/faqs/are-there-any-restrictions-use-or-redistribution-landsat-data).
- [Copernicus DEM description and terms](https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM).
