#!/usr/bin/env python3
"""Build an importable Oman road PMTiles package (roads, places, buildings, landmarks) from current HOT releases."""
from __future__ import annotations
import argparse, datetime as dt, hashlib, json, struct, sys, zipfile
from pathlib import Path
from typing import Any, Callable
from urllib.parse import quote, urlparse
try:
    from .audit_oman_sources import ROOT, REGISTRY, discover_hot_catalog_layers
    from .inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_pmtiles
except ImportError:
    from audit_oman_sources import ROOT, REGISTRY, discover_hot_catalog_layers
    from inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_pmtiles

ATTRIBUTION = "© OpenStreetMap contributors"
# Landmarks/labels pack merged with the app download directly (1.11.0).
# Pack revision appended to the source-data date: the 12-layer places/buildings/
# landmarks pack must outrank the old roads+waterways-only pack built from the
# same source date, or the app never sees it as a download update.
PACK_REVISION = 3  # 1.23.0: wide polygon-label collision box, one name per place
EXPECTED_COLLECTIONS = {
    "hotosm_omn_buildings": {"layer": "buildings", "file": "oman-buildings.pmtiles",
        "sourceId": "hot-osm-oman-buildings", "labelId": "building-names",
        "classification": "building", "minZoom": 10, "textSize": 11, "priority": 50, "symbolSpacing": 220},
    "hotosm_omn_populated_places": {"layer": "populated_places", "file": "oman-populated-places.pmtiles",
        "sourceId": "hot-osm-oman-populated-places", "labelId": "place-names",
        "classification": "place", "minZoom": 5, "textSize": 13, "priority": 5, "symbolSpacing": 180},
    "hotosm_omn_waterways": {"layer": "waterways", "file": "oman-waterways.pmtiles",
        "sourceId": "hot-osm-oman-waterways", "labelId": "waterway-names",
        "classification": "waterway", "minZoom": 8, "textSize": 10, "priority": 15, "symbolSpacing": 500},
    "hotosm_omn_roads": {"layer": "roads", "file": "oman-roads.pmtiles",
        "sourceId": "hot-osm-oman-roads", "labelId": "road-names",
        "classification": "highway", "minZoom": 7, "textSize": 11, "priority": 25, "symbolSpacing": 300},
    "hotosm_omn_railways": {"layer": "railways", "file": "oman-railways.pmtiles",
        "sourceId": "hot-osm-oman-railways", "labelId": "railway-names",
        "classification": "railway", "minZoom": 8, "textSize": 10, "priority": 28, "symbolSpacing": 400},
    "hotosm_omn_airports": {"layer": "airports", "file": "oman-airports.pmtiles",
        "sourceId": "hot-osm-oman-airports", "labelId": "airport-names",
        "classification": "aeroway", "minZoom": 6, "textSize": 12, "priority": 10, "symbolSpacing": 300},
    "hotosm_omn_sea_ports": {"layer": "sea_ports", "file": "oman-sea-ports.pmtiles",
        "sourceId": "hot-osm-oman-sea-ports", "labelId": "sea-port-names",
        "classification": "harbour", "minZoom": 6, "textSize": 12, "priority": 11, "symbolSpacing": 300},
    "hotosm_omn_cultural_places": {"layer": "cultural_places", "file": "oman-cultural-places.pmtiles",
        "sourceId": "hot-osm-oman-cultural-places", "labelId": "cultural-names",
        "classification": "amenity", "minZoom": 9, "textSize": 11, "priority": 30, "symbolSpacing": 260},
    "hotosm_omn_health_facilities": {"layer": "health_facilities", "file": "oman-health-facilities.pmtiles",
        "sourceId": "hot-osm-oman-health-facilities", "labelId": "health-names",
        "classification": "amenity", "minZoom": 10, "textSize": 11, "priority": 32, "symbolSpacing": 260},
    "hotosm_omn_education_facilities": {"layer": "education_facilities", "file": "oman-education-facilities.pmtiles",
        "sourceId": "hot-osm-oman-education-facilities", "labelId": "education-names",
        "classification": "amenity", "minZoom": 10, "textSize": 11, "priority": 34, "symbolSpacing": 260},
    "hotosm_omn_financial_services": {"layer": "financial_services", "file": "oman-financial-services.pmtiles",
        "sourceId": "hot-osm-oman-financial-services", "labelId": "financial-names",
        "classification": "amenity", "minZoom": 11, "textSize": 10, "priority": 44, "symbolSpacing": 240},
    "hotosm_omn_points_of_interest": {"layer": "points_of_interest", "file": "oman-points-of-interest.pmtiles",
        "sourceId": "hot-osm-oman-points-of-interest", "labelId": "poi-names",
        "classification": "amenity", "minZoom": 9, "textSize": 11, "priority": 40, "symbolSpacing": 240},
}
MAX_VECTOR_ASSET = 64 * 1024 * 1024
MAX_GLYPH_FILE = 16 * 1024 * 1024
PROTOMAPS_HOSTS = {"raw.githubusercontent.com"}
FONT_COMMIT = "028c18f713baecad011301ff7a69acc39bcc2ae7"
FONT_STACK = "Noto Sans Regular"
GLYPH_RANGES = (
    "0-255", "256-511", "1536-1791", "1792-2047", "2048-2303",
    "64256-64511", "64512-64767", "64768-65023", "65024-65279",
)
FONT_BASE_URL = f"https://raw.githubusercontent.com/protomaps/basemaps-assets/{FONT_COMMIT}/fonts"

def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def validate_pmtiles_layout(data: bytes) -> None:
    if len(data) < 127 or data[:7] != b"PMTiles" or data[7] != 3:
        raise ValueError("HOT vector asset is not a PMTiles v3 archive")
    u64 = lambda offset: struct.unpack_from("<Q", data, offset)[0]
    root_offset, root_length = u64(8), u64(16)
    metadata_offset, metadata_length = u64(24), u64(32)
    leaf_offset, leaf_length = u64(40), u64(48)
    tile_offset, tile_length = u64(56), u64(64)
    size = len(data)
    if not (root_offset >= 127 and root_offset <= size and 0 < root_length <= size-root_offset
        and metadata_offset >= root_offset+root_length and metadata_offset <= size
        and 0 < metadata_length <= size-metadata_offset
        and leaf_offset >= metadata_offset+metadata_length and leaf_offset <= size
        and 0 <= leaf_length <= size-leaf_offset
        and tile_offset >= leaf_offset+leaf_length and tile_offset <= size
        and 0 <= tile_length <= size-tile_offset and u64(72) > 0):
        raise ValueError("PMTiles v3 header contains invalid section ranges")
    if data[99] != 1:
        raise ValueError("HOT asset must contain MVT vector tiles")

def validate_vector_inspection(inspection: dict[str, Any], collection_id: str) -> dict[str, Any]:
    expected = EXPECTED_COLLECTIONS[collection_id]
    if inspection.get("format") != "PMTiles" or inspection.get("version") != 3:
        raise ValueError(f"{collection_id} asset must be PMTiles v3")
    if inspection.get("tileType") != "mvt":
        raise ValueError(f"{collection_id} asset must contain MVT vector tiles")
    layers = [item for item in inspection.get("vectorLayers", []) if item.get("id") == expected["layer"]]
    if len(layers) != 1:
        raise ValueError(f"{collection_id} PMTiles metadata must contain exactly one '{expected['layer']}' source layer")
    fields = set(layers[0].get("fields", []))
    required = {"id", expected["classification"]}
    if not required.issubset(fields):
        raise ValueError(f"{expected['layer']} source layer is missing its feature ID or classification field")
    if not {"name", "name_ar", "name_en"}.intersection(fields):
        raise ValueError(f"{expected['layer']} source layer has no source-backed name fields")
    return layers[0]

def validate_collection(collection: dict[str, Any], collection_id: str) -> dict[str, Any]:
    expected = EXPECTED_COLLECTIONS[collection_id]
    if collection.get("collectionId") != collection_id:
        raise ValueError("Unexpected HOT collection")
    if collection.get("license") != "ODbL-1.0":
        raise ValueError(f"Unexpected {expected['layer']} licence: {collection.get('license')}")
    if collection.get("availabilityStatus") != "published_assets_found":
        raise ValueError(f"The latest HOT {expected['layer']} release has no published assets")
    if not collection.get("itemId") or not collection.get("itemDatetime"):
        raise ValueError(f"HOT {expected['layer']} release ID and timestamp are required")
    asset = collection.get("assets", {}).get("pmtiles")
    if not isinstance(asset, dict) or not asset.get("href"):
        raise ValueError(f"The current HOT {expected['layer']} release has no PMTiles asset")
    url = str(asset["href"])
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in HOT_HOSTS:
        raise ValueError(f"Refusing untrusted HOT {expected['layer']} asset URL: {url}")
    if asset.get("fileSize") is not None and int(asset["fileSize"]) > MAX_VECTOR_ASSET:
        raise ValueError(f"Published HOT {expected['layer']} PMTiles asset exceeds the 64 MiB safety limit")
    return asset

def make_manifest(collections: dict[str, dict[str, Any]],
                  vector_data: dict[str, tuple[dict[str, Any], bytes, dict[str, Any]]],
                  glyph_data: dict[str, bytes]) -> dict[str, Any]:
    timestamps = []
    sources = []
    assets = []
    quality = {}
    for collection_id, expected in EXPECTED_COLLECTIONS.items():
        collection = collections[collection_id]
        asset, data, inspection = vector_data[collection_id]
        layer = validate_vector_inspection(inspection, collection_id)
        timestamp = str(collection["itemDatetime"])
        try:
            release_date = dt.datetime.fromisoformat(timestamp.replace("Z", "+00:00")).date()
        except ValueError as exc:
            raise ValueError(f"HOT {expected['layer']} release timestamp is invalid") from exc
        timestamps.append(release_date)
        sources.append({
            "id": expected["sourceId"],
            "name": f"Humanitarian OpenStreetMap Team — {expected['layer'].capitalize()} of Oman",
            "url": str(asset["href"]),
            "release": f"{collection['itemId']} ({timestamp})",
            "license": "ODbL-1.0", "attribution": ATTRIBUTION
        })
        label_base = {
            "sourceLayer": layer["id"],
            "field": "name_ar", "fallbackField": "name_en",
            "fontStack": FONT_STACK, "minZoom": expected["minZoom"], "maxZoom": 22,
            "textSize": expected["textSize"], "priority": expected["priority"],
            "rotationAlignment": "map", "maxAngle": 35,
            "symbolSpacing": expected["symbolSpacing"], "textPadding": 90,
            "textColor": "#28536B" if collection_id == "hotosm_omn_waterways" else "#3D3A35",
            "haloColor": "#FFFFFF", "haloWidth": 1.6
        }
        if collection_id in {"hotosm_omn_waterways", "hotosm_omn_roads", "hotosm_omn_railways"}:
            label_layers = [
                {**label_base, "id": f"{expected['labelId']}-lines",
                 "geometryType": "LineString", "placement": "line-center"},
                {**label_base, "id": f"{expected['labelId']}-points",
                 "geometryType": "Point", "placement": "point"},
                {**label_base, "id": f"{expected['labelId']}-polygons",
                 "geometryType": "Polygon", "placement": "point"},
            ]
        else:
            label_layers = [
                {**label_base, "id": f"{expected['labelId']}-points",
                 "geometryType": "Point", "placement": "point"},
                {**label_base, "id": f"{expected['labelId']}-polygons",
                 "geometryType": "Polygon", "placement": "point"},
            ]
        assets.append({
            "file": expected["file"], "role": "vector",
            "sourceId": expected["sourceId"], "sourceLayer": layer["id"],
            "sha256": sha256_bytes(data),
            "labelLayers": label_layers
        })
        stats_layers = inspection.get("metadata", {}).get("tilestats", {}).get("layers", [])
        quality[collection_id] = {
            "itemId": collection["itemId"], "publishedAt": timestamp,
            "pmtilesMinZoom": inspection.get("minZoom"), "pmtilesMaxZoom": inspection.get("maxZoom"),
            "vectorFeatureCount": next((item.get("count") for item in stats_layers if item.get("layer") == layer["id"]), None),
            "sourceLayer": layer["id"],
            "availableNameFields": sorted(set(layer.get("fields", [])) & {"name", "name_ar", "name_en"}),
            "labelField": "name_ar", "fallbackLabelField": "name_en",
        }
    sources.append({
        "id": "protomaps-noto-sans-regular",
        "name": "Protomaps basemaps-assets — Noto Sans Regular glyphs",
        "url": f"https://github.com/protomaps/basemaps-assets/tree/{FONT_COMMIT}/fonts",
        "release": FONT_COMMIT, "license": "SIL Open Font License 1.1",
        "licenseUrl": f"https://github.com/protomaps/basemaps-assets/blob/{FONT_COMMIT}/fonts/OFL.txt",
        "attribution": "Noto Sans; SIL Open Font License 1.1; Protomaps basemaps-assets"
    })
    return {
        "packageSchemaVersion": 1, "packageId": "oman-roads-osm",
        "version": min(timestamps).strftime("%Y.%m.%d") + f".{PACK_REVISION}",
        "dataUpdatedAt": min(timestamps).strftime("%Y.%m.%d"), "region": "OM", "layerType": "road",
        "sources": sources, "assets": assets,
        "glyphs": {
            "template": "glyphs/{fontstack}/{range}.pbf", "fontStack": FONT_STACK,
            "sourceId": "protomaps-noto-sans-regular",
            "files": [{"file": f"glyphs/{FONT_STACK}/{r}.pbf", "sha256": sha256_bytes(glyph_data[r])}
                      for r in GLYPH_RANGES]
        },
        "dataQuality": {
            "publisher": "HOT / OpenStreetMap contributors",
            "collections": quality,
            "coverageNote": "Crowdsourced OSM coverage is incomplete and varies by area. This is not an official government map. Water features retain their source geometry and are not all classified as wadis."
        }
    }

def write_package(output: Path, manifest: dict[str, Any],
                  vector_data: dict[str, tuple[dict[str, Any], bytes, dict[str, Any]]],
                  glyph_data: dict[str, bytes]) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix(output.suffix + ".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_STORED) as archive:
            archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"))
            for collection_id, expected in EXPECTED_COLLECTIONS.items():
                archive.writestr(f"assets/{expected['file']}", vector_data[collection_id][1])
            for glyph_range, glyph_bytes in glyph_data.items():
                archive.writestr(f"glyphs/{FONT_STACK}/{glyph_range}.pbf", glyph_bytes)
        with zipfile.ZipFile(temporary, "r") as archive:
            names = [entry.filename for entry in archive.infolist()]
            if len(names) != len(set(names)):
                raise ValueError("Generated road/waterways package contains duplicate ZIP entries")
            if archive.testzip() is not None:
                raise ValueError("Generated Oman road/waterways package ZIP failed CRC verification")
            expected_entries = {"manifest.json"} | {f"assets/{x['file']}" for x in EXPECTED_COLLECTIONS.values()} | {
                f"glyphs/{FONT_STACK}/{r}.pbf" for r in glyph_data
            }
            if set(names) != expected_entries:
                raise ValueError("Generated road/waterways package contains unexpected entries")

            # Verify the bytes actually stored in the ZIP against the hashes
            # published in its manifest before atomically replacing a prior package.
            stored_manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
            if stored_manifest != manifest:
                raise ValueError("Generated package manifest does not match the requested manifest")
            listed_assets = {
                item.get("file"): item.get("sha256")
                for item in stored_manifest.get("assets", [])
                if isinstance(item, dict)
            }
            if set(listed_assets) != {item["file"] for item in EXPECTED_COLLECTIONS.values()}:
                raise ValueError("Generated package manifest has an incomplete asset inventory")
            for file_name, digest in listed_assets.items():
                if not isinstance(digest, str) or sha256_bytes(archive.read(f"assets/{file_name}")) != digest:
                    raise ValueError(f"Generated package asset hash mismatch: {file_name}")

            glyph_manifest = stored_manifest.get("glyphs", {}).get("files", [])
            listed_glyphs = {
                item.get("file"): item.get("sha256")
                for item in glyph_manifest if isinstance(item, dict)
            }
            expected_glyphs = {f"glyphs/{FONT_STACK}/{r}.pbf" for r in glyph_data}
            if set(listed_glyphs) != expected_glyphs:
                raise ValueError("Generated package manifest has an incomplete glyph inventory")
            for file_name, digest in listed_glyphs.items():
                if not isinstance(digest, str) or sha256_bytes(archive.read(file_name)) != digest:
                    raise ValueError(f"Generated package glyph hash mismatch: {file_name}")
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)

def build_package(registry: dict[str, Any], output: Path,
                  discover: Callable[[dict[str, Any]], list[dict[str, Any]]] = discover_hot_catalog_layers,
                  downloader: Callable[[str, set[str], int], bytes] = download_asset,
                  glyph_downloader: Callable[[str, set[str], int], bytes] = download_asset) -> dict[str, Any]:
    discovered = discover(registry)
    collections = {}
    vector_data = {}
    for collection_id in EXPECTED_COLLECTIONS:
        matches = [item for item in discovered if item.get("collectionId") == collection_id]
        if len(matches) != 1:
            raise RuntimeError(f"Expected exactly one HOT collection {collection_id}; found {len(matches)}")
        collection = matches[0]
        asset = validate_collection(collection, collection_id)
        data = downloader(str(asset["href"]), HOT_HOSTS, MAX_VECTOR_ASSET)
        if len(data) > MAX_VECTOR_ASSET:
            raise ValueError(f"Downloaded HOT asset exceeds the 64 MiB safety limit: {collection_id}")
        if asset.get("fileSize") is not None and int(asset["fileSize"]) != len(data):
            raise ValueError(f"Downloaded {collection_id} asset size does not match STAC release metadata")
        validate_pmtiles_layout(data)
        inspection = inspect_pmtiles(data)
        validate_vector_inspection(inspection, collection_id)
        collections[collection_id] = collection
        vector_data[collection_id] = (asset, data, inspection)
    glyph_data = {}
    for glyph_range in GLYPH_RANGES:
        glyph_url = f"{FONT_BASE_URL}/{quote(FONT_STACK, safe='')}/{glyph_range}.pbf"
        glyph_bytes = glyph_downloader(glyph_url, PROTOMAPS_HOSTS, MAX_GLYPH_FILE)
        if not glyph_bytes or len(glyph_bytes) > MAX_GLYPH_FILE:
            raise ValueError(f"Invalid local glyph PBF size for range {glyph_range}")
        glyph_data[glyph_range] = glyph_bytes
    manifest = make_manifest(collections, vector_data, glyph_data)
    write_package(output, manifest, vector_data, glyph_data)
    return {
        "output": str(output), "packageId": manifest["packageId"], "version": manifest["version"],
        "collections": {key: {"itemId": collections[key]["itemId"],
            "assetBytes": len(vector_data[key][1]), "sha256": manifest["assets"][i]["sha256"],
            "sourceLayer": manifest["assets"][i]["sourceLayer"],
            "maxZoom": vector_data[key][2].get("maxZoom")} for i, key in enumerate(EXPECTED_COLLECTIONS)},
        "glyphRanges": len(glyph_data), "glyphBytes": sum(map(len, glyph_data.values()))
    }

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "dist/oman-road-package.zip")
    parser.add_argument("--registry", type=Path, default=REGISTRY)
    args = parser.parse_args()
    registry = json.loads(args.registry.read_text(encoding="utf-8"))
    print(json.dumps(build_package(registry, args.output), ensure_ascii=False, indent=2))
    return 0

if __name__ == "__main__":
    sys.exit(main())
