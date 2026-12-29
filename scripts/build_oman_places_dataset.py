#!/usr/bin/env python3
"""Build an offline searchable Oman places dataset (waterways + populated places) from HOT GeoParquet."""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import hashlib
import io
import json
import re
import zipfile
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

try:
    from .audit_oman_sources import ROOT, discover_hot_catalog_layers
    from .inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_geoparquet
except ImportError:
    from audit_oman_sources import ROOT, discover_hot_catalog_layers
    from inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_geoparquet

SOURCE_ID = "hot-osm-oman-waterways"
COLLECTION_ID = "hotosm_omn_waterways"
DATASET_ID = "oman-places-osm"
# (sourceId, collectionId, classification field, category prefix, required columns)
DATASET_SOURCES = (
    (SOURCE_ID, COLLECTION_ID, "waterway", "waterway", {"id", "geom", "waterway"}),
    ("hot-osm-oman-populated-places", "hotosm_omn_populated_places", "place", "place",
     {"id", "geom", "place"}),
    ("hot-osm-oman-roads", "hotosm_omn_roads", "highway", "road",
     {"id", "geom", "highway"}),
)
ATTRIBUTION = "© OpenStreetMap contributors"
MAX_DATASET_BYTES = 64 * 1024 * 1024  # roads GeoParquet is ~56 MiB


def _clean(value: Any) -> str:
    return " ".join(str(value or "").replace("\t", " ").replace("\r", " ").replace("\n", " ").split())


def _has_arabic(value: str) -> bool:
    return any("\u0600" <= char <= "\u06ff" for char in value)


def clean_builtin_name(value: str, category: str = "") -> str:
    """قنات/قناة (Qanat) is generic, never a wadi name.

    Bare generic labels are dropped; قنات بهلاء becomes وادي بهلاء;
    a documented river/wadi lacking the generic gains وادي beside
    its proper name. No proper name is invented.
    """
    name = _clean(value)
    # Hilal's correction: source road typo طيرق is طريق.
    if category.startswith(("road", "highway")) or name.startswith(
            ("طيرق ", "الطيرق ")):
        name = re.sub(r"(?<!\S)الطيرق(?=\s|-|–|—|$)", "الطريق", name)
        name = re.sub(r"(?<!\S)طيرق(?=\s|-|–|—|$)", "طريق", name)
    generic = ("قنات", "قناة", "qanat")
    if name.casefold() in generic:
        return ""
    had_qanat = False
    for word in generic:
        lower = name.casefold()
        if lower.startswith(word + " "):
            name = name[len(word):].strip(); had_qanat = True
        elif lower.endswith(" " + word):
            name = name[:-len(word)].strip(); had_qanat = True
        elif f" {word} " in lower:
            index = lower.index(f" {word} ")
            name = _clean(name[:index] + " " + name[index + len(word) + 2:])
            had_qanat = True
        if had_qanat:
            break
    if not name or name.casefold() in generic:
        return ""
    lower = name.casefold()
    for prefix in ("wadi ", "wady ", "wādī ", "wadi-"):
        if lower.startswith(prefix):
            proper = name[len(prefix):].strip()
            return f"وادي {proper}" if proper else ""
    if (had_qanat and category.startswith("waterway")) or category in {
            "waterway:wadi", "waterway:river"}:
        starters = (
            "وادي ", "الوادي ", "شعب ", "شعبة ", "عين ", "فلج ",
            "سد ", "خور ", "بطحاء ", "سيح ", "طوي ", "حبل ",
            "جبل ", "رملة ", "بندر ", "رأس ", "جزيرة ",
            "ain ", "falaj ", "jabal ", "bandar ", "khawr ",
            "sayh ", "tawi ", "sadd ", "dam ",
        )
        if not lower.startswith(starters):
            return f"وادي {name}"
    return name


def _search_point(wkb: bytes):
    from shapely import wkb as shapely_wkb
    geometry = shapely_wkb.loads(wkb)
    if geometry.is_empty or not geometry.is_valid:
        raise ValueError("Waterway feature has empty or invalid source geometry")
    kind = geometry.geom_type
    if kind == "Point":
        point = geometry
    elif kind in {"LineString", "MultiLineString"}:
        point = geometry.interpolate(0.5, normalized=True)
    elif kind in {"Polygon", "MultiPolygon"}:
        point = geometry.representative_point()
    else:
        raise ValueError(f"Unsupported waterway geometry type: {kind}")
    if point.is_empty:
        raise ValueError("Could not derive a search coordinate from source geometry")
    lon, lat = float(point.x), float(point.y)
    if not (-90 <= lat <= 90 and -180 <= lon <= 180):
        raise ValueError("Source geometry produced invalid WGS84 coordinates")
    # This point is only a search-result coordinate; the original geometry is
    # untouched in PMTiles and is never replaced by this representative point.
    return lat, lon, kind


def records_to_rows(records: list[dict[str, Any]], boundary=None, source_id: str = SOURCE_ID,
                    classification_field: str = "waterway", category_prefix: str = "waterway") -> list[list[str]]:
    """Convert source rows to the existing 12-column local-place TSV schema."""
    from shapely import wkb as shapely_wkb

    rows: list[list[str]] = []
    seen_features: set[tuple[str, str]] = set()
    seen_ids: dict[int, tuple[str, str]] = {}
    seen_names: set[tuple[str, str, int, int]] = set()
    for record in records:
        feature_id = _clean(record.get("id"))
        if not feature_id:
            raise ValueError("HOT feature is missing its source feature ID")
        geometry_wkb = record.get("geom")
        if not isinstance(geometry_wkb, (bytes, bytearray)) or not geometry_wkb:
            raise ValueError(f"HOT feature {feature_id} has no WKB geometry")
        geometry_digest = hashlib.sha256(bytes(geometry_wkb)).hexdigest()
        identity = (feature_id, geometry_digest)
        if identity in seen_features:
            continue
        seen_features.add(identity)

        category_value = _clean(record.get(classification_field))
        category = category_prefix + ":" + category_value if category_value else category_prefix
        name = clean_builtin_name(record.get("name"), category)
        name_en = clean_builtin_name(record.get("name_en"), category)
        name_ar_raw = clean_builtin_name(record.get("name_ar"), category)
        name_ar = name_ar_raw if _has_arabic(name_ar_raw) else (name if _has_arabic(name) else "")
        name_latin = clean_builtin_name(record.get("name_latin"), category)
        primary = name_en or name or name_latin or name_ar
        if not primary:
            # Unnamed water features remain visible in the map geometry but do
            # not create unusable text-search records.
            continue

        search_geometry = bytes(geometry_wkb)
        if boundary is not None:
            from shapely import wkb as shapely_wkb
            try:
                from .country_boundary import clip_geometry_to_country
            except ImportError:
                from country_boundary import clip_geometry_to_country
            clipped = clip_geometry_to_country(shapely_wkb.loads(search_geometry), boundary)
            if clipped is None:
                continue
            search_geometry = shapely_wkb.dumps(clipped)
        lat, lon, _geometry_type = _search_point(search_geometry)
        # Non-duplicated: one record per real name + family per ~5 km cell.
        # Road/waterway segments repeating the same name nearby collapse to
        # one search/label record; the same name far away stays distinct.
        display_key = (name_ar or primary).casefold()
        name_key = (category_prefix, display_key, round(lat * 20), round(lon * 20))
        if name_key in seen_names:
            continue
        seen_names.add(name_key)
        identity_text = f"{source_id}\0{feature_id}\0{geometry_digest}".encode("utf-8")
        place_id = int.from_bytes(hashlib.sha256(identity_text).digest()[:8], "big") & 0x7fffffffffffffff
        if place_id == 0:
            place_id = 1
        previous = seen_ids.get(place_id)
        if previous is not None and previous != identity:
            raise ValueError("Stable local place ID hash collision")
        seen_ids[place_id] = identity

        aliases = []
        candidates = [
            (name, "und"),
            (name_en, "en"),
            (name_latin, "en"),
        ]
        alias_seen = {primary.casefold(), name_ar.casefold() if name_ar else ""}
        for alias, language in candidates:
            alias = _clean(alias)
            if not alias or alias.casefold() in alias_seen:
                continue
            alias_seen.add(alias.casefold())
            aliases.append({
                "name": alias, "language": language, "type": "other",
                "source": source_id, "sourceId": feature_id,
            })
        name_language = "en" if primary == name_en or primary == name_latin else ""
        row = [
            str(place_id), primary, format(lat, ".8f"), format(lon, ".8f"),
            category, "OM", name_ar, source_id, feature_id, name_language,
            "", json.dumps(aliases, ensure_ascii=False, separators=(",", ":")),
        ]
        rows.append(row)

    rows.sort(key=lambda row: (row[1].casefold(), row[0]))
    return rows


def make_tsv(rows: list[list[str]]) -> bytes:
    output = io.StringIO(newline="")
    writer = csv.writer(output, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_MINIMAL)
    writer.writerow([
        "id", "name", "latitude", "longitude", "category", "country_code",
        "name_ar", "name_source", "source_id", "name_language",
        "alternate_names", "alternate_name_records",
    ])
    for row in rows:
        if len(row) != 12:
            raise ValueError("Each generated place record must have exactly 12 columns")
        writer.writerow(row)
    return output.getvalue().encode("utf-8")


def make_manifest(tsv: bytes, feature_count: int, release: str, release_date: str,
                  sources: list[dict[str, Any]] | None = None) -> dict[str, Any]:
    return {
        "packageSchemaVersion": 1,
        "datasetId": DATASET_ID,
        "datasetVersion": release_date,
        "region": "OM",
        "dataFile": "places.tsv",
        "featureCount": feature_count,
        "sha256": hashlib.sha256(tsv).hexdigest(),
        "sources": sources if sources is not None else [{
            "id": SOURCE_ID,
            "name": "Humanitarian OpenStreetMap Team — Waterways of Oman",
            "url": "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/_layers/osm/waterways.parquet",
            "release": release,
            "license": "ODbL-1.0",
            "attribution": ATTRIBUTION,
        }],
        "notes": (
            "Search coordinates are representative points derived from each source geometry. "
            "They do not replace or alter the original geometry used by the offline map. "
            "Only source-named features are indexed; unnamed features remain in map tiles. "
            "Roads/streets, waterways (wadis) and populated places are indexed from "
            "HOT/OSM; repeated same-name segments within ~5 km are kept once. "
            "Names are kept verbatim from the source, Arabic first where present."
        ),
    }


def _validate_places_tsv(tsv: bytes, expected_count: int) -> None:
    """Validate the actual packaged search rows, not only their checksum."""
    expected_header = [
        "id", "name", "latitude", "longitude", "category", "country_code",
        "name_ar", "name_source", "source_id", "name_language",
        "alternate_names", "alternate_name_records",
    ]
    try:
        text = tsv.decode("utf-8")
        reader = csv.reader(io.StringIO(text, newline=""), delimiter="\t")
        header = next(reader, None)
        if header != expected_header:
            raise ValueError("Unexpected places TSV header")
        seen_ids: set[str] = set()
        count = 0
        for row in reader:
            if len(row) != len(expected_header):
                raise ValueError("Places TSV row has an invalid column count")
            place_id, name, latitude, longitude = row[:4]
            if not place_id or place_id in seen_ids:
                raise ValueError("Places TSV contains a missing or duplicate place ID")
            seen_ids.add(place_id)
            if not name.strip() or row[5] != "OM":
                raise ValueError("Places TSV contains an empty name or invalid country code")
            lat, lon = float(latitude), float(longitude)
            import math
            if not math.isfinite(lat) or not math.isfinite(lon) or not (-90 <= lat <= 90 and -180 <= lon <= 180):
                raise ValueError("Places TSV contains invalid coordinates")
            aliases = json.loads(row[11])
            if not isinstance(aliases, list):
                raise ValueError("Places TSV alternate-name records must be a JSON array")
            for alias in aliases:
                if not isinstance(alias, dict) or not isinstance(alias.get("name"), str) or not alias["name"].strip():
                    raise ValueError("Places TSV contains an invalid alternate-name record")
            count += 1
    except (UnicodeDecodeError, csv.Error, StopIteration, json.JSONDecodeError, TypeError) as exc:
        raise ValueError("Generated Oman places TSV is malformed") from exc
    except (ValueError, OverflowError) as exc:
        if str(exc).startswith(("Unexpected", "Places TSV", "Generated Oman")):
            raise
        raise ValueError("Places TSV contains invalid numeric coordinates") from exc
    if count != expected_count:
        raise ValueError("Places TSV row count does not match manifest featureCount")


def write_package(output: Path, manifest: dict[str, Any], tsv: bytes) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix(output.suffix + ".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"))
            archive.writestr("places.tsv", tsv)
        with zipfile.ZipFile(temporary, "r") as archive:
            names = [entry.filename for entry in archive.infolist()]
            if len(names) != len(set(names)) or set(names) != {"manifest.json", "places.tsv"}:
                raise ValueError("Generated Oman places package has an invalid ZIP inventory")
            if archive.testzip() is not None:
                raise ValueError("Generated Oman places package failed ZIP CRC validation")
            stored_manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
            stored_tsv = archive.read("places.tsv")
            if stored_manifest != manifest:
                raise ValueError("Generated Oman places manifest does not match the requested manifest")
            if stored_manifest.get("packageSchemaVersion") != 1 or stored_manifest.get("dataFile") != "places.tsv":
                raise ValueError("Generated Oman places manifest has an unsupported schema or data file")
            expected_hash = stored_manifest.get("sha256")
            if not isinstance(expected_hash, str) or hashlib.sha256(stored_tsv).hexdigest() != expected_hash:
                raise ValueError("Generated Oman places TSV hash does not match its manifest")
            feature_count = stored_manifest.get("featureCount")
            if isinstance(feature_count, bool) or not isinstance(feature_count, int) or feature_count < 0:
                raise ValueError("Generated Oman places feature count is invalid")
            _validate_places_tsv(stored_tsv, feature_count)
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)


def build_dataset(
    output: Path, boundary_geojson: Path | None = None,
    boundary_manifest: Path | None = None,
) -> dict[str, Any]:
    registry_path = ROOT / "data/sources/oman-geographic-sources.json"
    registry = json.loads(registry_path.read_text(encoding="utf-8"))
    discovered = discover_hot_catalog_layers(registry)
    if (boundary_geojson is None) != (boundary_manifest is None):
        raise ValueError("Both --country-boundary and --boundary-manifest are required together")
    boundary = None
    if boundary_geojson is not None and boundary_manifest is not None:
        try:
            from .country_boundary import load_country_boundary
        except ImportError:
            from country_boundary import load_country_boundary
        boundary = load_country_boundary(
            boundary_geojson.read_bytes(),
            json.loads(boundary_manifest.read_text(encoding="utf-8")),
            expected_country_code="OM",
        )
    try:
        import pyarrow.parquet as pq
    except ImportError as exc:
        raise RuntimeError("pyarrow is required to build the offline Oman places index") from exc
    all_rows: list[list[str]] = []
    sources: list[dict[str, Any]] = []
    releases: list[str] = []
    release_dates: list[str] = []
    total_records = 0
    per_source: dict[str, int] = {}
    for source_id, collection_id, classification_field, category_prefix, required in DATASET_SOURCES:
        matches = [item for item in discovered if item.get("collectionId") == collection_id]
        if len(matches) != 1:
            raise RuntimeError(f"Expected exactly one HOT collection {collection_id}; found {len(matches)}")
        collection = matches[0]
        if collection.get("license") != "ODbL-1.0" or collection.get("availabilityStatus") != "published_assets_found":
            raise ValueError(f"Current HOT {collection_id} release is unavailable or has an unverified licence")
        asset = collection.get("assets", {}).get("geoparquet")
        if not isinstance(asset, dict) or not asset.get("href"):
            raise ValueError(f"Current HOT {collection_id} release has no published GeoParquet asset")
        url = str(asset["href"])
        parsed = urlparse(url)
        if parsed.scheme != "https" or parsed.hostname not in HOT_HOSTS:
            raise ValueError("Refusing untrusted HOT GeoParquet URL")
        expected_size = asset.get("fileSize")
        if expected_size is not None and int(expected_size) > MAX_DATASET_BYTES:
            raise ValueError(f"HOT {collection_id} GeoParquet exceeds the 64 MiB safety limit")
        raw = download_asset(url, HOT_HOSTS, MAX_DATASET_BYTES)
        if expected_size is not None and len(raw) != int(expected_size):
            raise ValueError(f"Downloaded HOT {collection_id} size does not match release metadata")
        inspection = inspect_geoparquet(raw)
        if inspection.get("format") != "GeoParquet" or inspection.get("primaryColumn") != "geom":
            raise ValueError(f"HOT {collection_id} asset is not the expected GeoParquet dataset")
        columns = {item["name"] for item in inspection.get("columns", [])}
        if not required.issubset(columns) or not ({"name", "name_en", "name_ar"} & columns):
            raise ValueError(f"HOT {collection_id} GeoParquet is missing required identity, geometry, or name fields")
        geometry = inspection.get("geometryColumns", {}).get("geom", {})
        if geometry.get("encoding") != "WKB":
            raise ValueError(f"HOT {collection_id} geometry encoding must be WKB")
        if not {"Point", "LineString", "Polygon", "MultiPolygon"}.intersection(set(geometry.get("geometryTypes", []))):
            raise ValueError(f"HOT {collection_id} GeoParquet contains no supported native geometries")
        table = pq.read_table(io.BytesIO(raw), columns=sorted(required | (columns & {"name", "name_en", "name_ar", "name_latin"})))
        records = table.to_pylist()
        total_records += len(records)
        rows = records_to_rows(records, boundary=boundary, source_id=source_id,
                               classification_field=classification_field, category_prefix=category_prefix)
        if not rows:
            raise ValueError(f"HOT {collection_id} release contains no named searchable features")
        per_source[source_id] = len(rows)
        all_rows.extend(rows)
        release = f"{collection['itemId']} ({collection['itemDatetime']})"
        releases.append(release)
        release_dates.append(dt.datetime.fromisoformat(
            str(collection["itemDatetime"]).replace("Z", "+00:00")).date().isoformat())
        sources.append({
            "id": source_id,
            "name": f"Humanitarian OpenStreetMap Team — {category_prefix.capitalize()} of Oman",
            "url": url, "release": release,
            "license": "ODbL-1.0", "attribution": ATTRIBUTION,
        })
    all_rows.sort(key=lambda row: (row[1].casefold(), row[0]))
    release_date = min(release_dates)
    tsv = make_tsv(all_rows)
    manifest = make_manifest(tsv, len(all_rows), " | ".join(releases), release_date, sources=sources)
    write_package(output, manifest, tsv)
    return {
        "output": str(output), "datasetId": DATASET_ID, "version": release_date,
        "sourceFeatureRows": total_records, "searchableNamedFeatures": len(all_rows),
        "perSource": per_source,
        "sha256": manifest["sha256"], "sourceLicense": "ODbL-1.0",
    }

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "dist/oman-places-index.zip")
    parser.add_argument("--country-boundary", type=Path, help="Verified Oman GeoJSON boundary polygon")
    parser.add_argument("--boundary-manifest", type=Path, help="Single-source provenance manifest for the boundary")
    args = parser.parse_args()
    print(json.dumps(build_dataset(args.output, args.country_boundary, args.boundary_manifest), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
