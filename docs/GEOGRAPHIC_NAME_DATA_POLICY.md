# Geographic Name Data Policy

## Purpose

Offline Road Tracker uses one provenance-aware geographic-name catalogue shared by the Road, Satellite, Hybrid, and Terrain map presentations. The catalogue is a separately versioned offline data asset; it must not depend on a live geocoding service.

## Source hierarchy

Use sources according to their strengths and retain the source record for every imported feature:

1. **National and regional mapping authorities** — preferred for locally authoritative spellings, official Arabic names, wadis, streams, mountain names, settlements, and administrative names. Check each authority's reuse and redistribution terms before packaging its data.
2. **OpenStreetMap (OSM)** — detailed roads, paths, settlements, amenities, and mapped natural features. Preserve required attribution and comply with the ODbL, including applicable share-alike obligations for derived databases.
3. **GeoNames** — broad global gazetteer coverage and alternate names. Preserve attribution required by CC BY and retain its source/version details. Treat records as candidate coverage, not unquestionable ground truth.
4. **NGA Geographic Names Server (GNS)** — an important reference for standardized foreign place names and alternate/historical forms. Verify the applicable distribution terms and attribution guidance for each downloaded release.
5. **Natural Earth** — public-domain small-scale global context such as countries, major populated places, and large physical features. It is not a substitute for detailed local naming.

Do not merge conflicting names by silently choosing one. Keep competing source records and apply an explicit, documented precedence rule for display. Prefer the relevant national authority where its coverage and reuse terms are confirmed.

## Required feature provenance

Every named feature distributed in an offline package must retain, where supplied by its source:

- stable internal feature ID and source feature ID;
- canonical name in its source language;
- verified Arabic name only when explicitly present in a source or validated authority record;
- alternate names with their language codes and name type (official, local, historic, transliteration, or other source-provided type);
- feature class and subtype (for example: mountain, wadi, stream, valley, settlement, road);
- geometry type and coordinates/geometry (point, line, or polygon), using a documented coordinate reference system;
- source name, source dataset/release, source URL, retrieval date, and applicable licence/attribution text;
- any source-provided status or quality metadata needed to resolve conflicts.

Never synthesize an Arabic spelling by transliterating an English name and presenting it as verified. Preserve original script and language metadata.

## Display and search rules

- A feature with no verified name has no map label. Never display a generated label such as “Unnamed area” as if it were a geographic name.
- Each real-world feature has at most one primary visible label at a given map scale. Do not render every source record or every language variant as a separate label for the same feature.
- Alternate names, historical forms, and multilingual variants remain searchable in the offline index, but are not all drawn simultaneously on the map. Select one display name using a documented locale and source-precedence policy.
- Deduplicate source records using stable source identifiers where available, feature class, spatial proximity, and geometry/topology. Name similarity alone is never sufficient to merge records; distinct nearby features with identical names must remain distinct.
- Preserve source records and provenance when records are linked as aliases or candidate duplicates. Do not discard conflicting source names during reconciliation.
- When sources disagree, choose one display label according to documented authority, source quality, language, and local naming rules; retain the alternatives for search and audit.
- Apply collision avoidance and zoom-dependent decluttering so labels do not overlap or accumulate. Decluttering affects rendering only and must not delete features or names from the search index.
- For line and polygon features, place or repeat labels only as appropriate to the geometry and available map space, avoiding repeated stacks of the same name.
- Use the same independently switchable name layer over Road, Satellite, Hybrid, and Terrain.
- Search must index canonical and alternate names, including Arabic and source-language forms, and work from installed local data while offline.
- Render point, line, and area features appropriately; do not reduce rivers, wadis, or mountain ranges to arbitrary point labels when source geometry exists.

## Offline package and update rules

Geographic names are delivered as versioned regional datasets separate from the APK. Each package must include a manifest with schema version, region, coverage, source releases, licences/attributions, feature counts, creation date, and checksums. Validate the manifest, checksum, schema, and records before activation. Install into a new versioned location and switch the active dataset only after validation succeeds; retain the previous working package until the replacement is confirmed. Never bundle a dataset whose redistribution terms have not been checked.

## Initial rollout

Prioritize Oman, including authoritative local names for wadis, valleys, streams, mountains, settlements, and roads. Expand country by country using the same provenance and licensing checks. Global coverage must not be claimed until corresponding datasets have actually been prepared, validated, and made available for offline installation.
