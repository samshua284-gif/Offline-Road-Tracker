#!/usr/bin/env python3
"""Build a verified, importable Oman road PMTiles package from the latest HOT release."""
from __future__ import annotations
import argparse, datetime as dt, hashlib, json, struct, sys, zipfile
from pathlib import Path
from typing import Any, Callable
from urllib.parse import quote
try:
    from .audit_oman_sources import ROOT, REGISTRY, discover_hot_catalog_layers
    from .inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_pmtiles
except ImportError:
    from audit_oman_sources import ROOT, REGISTRY, discover_hot_catalog_layers
    from inspect_oman_assets import HOT_HOSTS, MAX_ASSET_BYTES, download_asset, inspect_pmtiles

ATTRIBUTION = "© OpenStreetMap contributors"
EXPECTED_COLLECTION = "hotosm_omn_roads"
EXPECTED_LAYER = "roads"
MAX_ROAD_ASSET = 64 * 1024 * 1024
MAX_GLYPH_FILE = 16 * 1024 * 1024
PROTOMAPS_HOSTS = {"raw.githubusercontent.com"}
FONT_COMMIT = "028c18f713baecad011301ff7a69acc39bcc2ae7"
FONT_STACK = "Noto Sans Regular"
GLYPH_RANGES = (
    "0-255", "256-511",
    "1536-1791", "1792-2047", "2048-2303",
    "64256-64511", "64512-64767", "64768-65023", "65024-65279",
)
FONT_BASE_URL = f"https://raw.githubusercontent.com/protomaps/basemaps-assets/{FONT_COMMIT}/fonts"

def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def validate_pmtiles_layout(data: bytes) -> None:
    if len(data) < 127 or data[:7] != b"PMTiles" or data[7] != 3:
        raise ValueError("Road asset is not a PMTiles v3 archive")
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
        raise ValueError("Oman road asset must contain MVT vector tiles")

def validate_road_inspection(inspection: dict[str, Any]) -> dict[str, Any]:
    if inspection.get("format") != "PMTiles" or inspection.get("version") != 3:
        raise ValueError("Road asset must be PMTiles v3")
    if inspection.get("tileType") != "mvt":
        raise ValueError("Road asset must contain MVT vector tiles")
    layers = [item for item in inspection.get("vectorLayers", []) if item.get("id") == EXPECTED_LAYER]
    if len(layers) != 1:
        raise ValueError("PMTiles metadata does not contain exactly one 'roads' source layer")
    fields = set(layers[0].get("fields", []))
    if not {"id", "highway"}.issubset(fields):
        raise ValueError("Roads source layer is missing its feature ID or highway classification")
    if not {"name", "name_ar", "name_en"}.intersection(fields):
        raise ValueError("Roads source layer has no source-backed name fields")
    return layers[0]

def make_manifest(collection: dict[str, Any], asset: dict[str, Any],
                  asset_bytes: bytes, inspection: dict[str, Any],
                  glyph_data: dict[str, bytes]) -> dict[str, Any]:
    if collection.get("collectionId") != EXPECTED_COLLECTION:
        raise ValueError("Unexpected HOT collection; only the Oman roads collection is accepted")
    if collection.get("license") != "ODbL-1.0":
        raise ValueError(f"Unexpected HOT roads licence: {collection.get('license')}")
    if collection.get("availabilityStatus") != "published_assets_found":
        raise ValueError("The latest HOT roads release has no published assets")
    if not collection.get("itemId") or not collection.get("itemDatetime"):
        raise ValueError("HOT road release ID and publication timestamp are required")
    if asset.get("fileSize") is not None and int(asset["fileSize"]) != len(asset_bytes):
        raise ValueError("Downloaded road asset size does not match the STAC release metadata")
    layer = validate_road_inspection(inspection)
    timestamp = str(collection["itemDatetime"])
    try:
        release_date = dt.datetime.fromisoformat(timestamp.replace("Z", "+00:00")).date()
    except ValueError as exc:
        raise ValueError("HOT road release timestamp is invalid") from exc
    source_url = str(asset.get("href") or "")
    if not source_url.startswith("https://"):
        raise ValueError("HOT road asset URL must use HTTPS")
    return {
        "packageSchemaVersion": 1, "packageId": "oman-roads-osm",
        "version": release_date.strftime("%Y.%m.%d"), "region": "OM", "layerType": "road",
        "sources": [{
            "id": "hot-osm-oman-roads",
            "name": "Humanitarian OpenStreetMap Team — Roads of Oman",
            "url": source_url,
            "release": f"{collection['itemId']} ({timestamp})",
            "license": "ODbL-1.0", "attribution": ATTRIBUTION
        }, {
            "id": "protomaps-noto-sans-regular",
            "name": "Protomaps basemaps-assets — Noto Sans Regular glyphs",
            "url": f"https://github.com/protomaps/basemaps-assets/tree/{FONT_COMMIT}/fonts",
            "release": FONT_COMMIT,
            "license": "SIL Open Font License 1.1",
            "licenseUrl": f"https://github.com/protomaps/basemaps-assets/blob/{FONT_COMMIT}/fonts/OFL.txt",
            "attribution": "Noto Sans; SIL Open Font License 1.1; Protomaps basemaps-assets"
        }],
        "assets": [{
            "file": "oman-roads.pmtiles", "role": "vector",
            "sourceId": "hot-osm-oman-roads", "sourceLayer": layer["id"],
            "sha256": sha256_bytes(asset_bytes),
            "labelLayers": [{
                "id": "road-names", "sourceLayer": layer["id"],
                "field": "name_ar", "fallbackField": "name_en",
                "fontStack": FONT_STACK, "minZoom": 8, "maxZoom": 12,
                "textSize": 11, "priority": 25, "placement": "line-center",
                "rotationAlignment": "map", "maxAngle": 35,
                "symbolSpacing": 300, "textPadding": 2,
                "textColor": "#3D3A35", "haloColor": "#FFFFFF", "haloWidth": 1.3
            }]
        }],
        "glyphs": {
            "template": "glyphs/{fontstack}/{range}.pbf",
            "fontStack": FONT_STACK,
            "sourceId": "protomaps-noto-sans-regular",
            "files": [{
                "file": f"glyphs/{FONT_STACK}/{glyph_range}.pbf",
                "sha256": sha256_bytes(glyph_data[glyph_range])
            } for glyph_range in GLYPH_RANGES]
        },
        "dataQuality": {
            "publisher": "HOT / OpenStreetMap contributors",
            "collectionId": EXPECTED_COLLECTION, "itemId": collection["itemId"],
            "publishedAt": timestamp, "pmtilesMinZoom": inspection.get("minZoom"),
            "pmtilesMaxZoom": inspection.get("maxZoom"),
            "vectorFeatureCount": inspection.get("metadata", {}).get("tilestats", {}).get("layers", [{}])[0].get("count"),
            "availableNameFields": sorted(set(layer.get("fields", [])) & {"name", "name_ar", "name_en"}),
            "sourceLayer": layer["id"],
            "labelField": "name_ar", "fallbackLabelField": "name_en",
            "glyphFontStack": FONT_STACK, "glyphRangeCount": len(GLYPH_RANGES),
            "coverageNote": "Crowdsourced OSM coverage is incomplete and varies by area. This is not an official government map."
        }
    }

def write_package(output: Path, manifest: dict[str, Any], asset_bytes: bytes,
                  glyph_data: dict[str, bytes]) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix(output.suffix + ".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_STORED) as archive:
            archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"))
            archive.writestr("assets/oman-roads.pmtiles", asset_bytes)
            for glyph_range, glyph_bytes in glyph_data.items():
                archive.writestr(f"glyphs/{FONT_STACK}/{glyph_range}.pbf", glyph_bytes)
        with zipfile.ZipFile(temporary, "r") as archive:
            if archive.testzip() is not None:
                raise ValueError("Generated Oman road package ZIP failed CRC verification")
            expected_entries = {"manifest.json", "assets/oman-roads.pmtiles"} | {
                f"glyphs/{FONT_STACK}/{glyph_range}.pbf" for glyph_range in glyph_data
            }
            if set(archive.namelist()) != expected_entries:
                raise ValueError("Generated road package contains unexpected entries")
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)

def build_package(registry: dict[str, Any], output: Path,
                  discover: Callable[[dict[str, Any]], list[dict[str, Any]]] = discover_hot_catalog_layers,
                  downloader: Callable[[str, set[str], int], bytes] = download_asset,
                  glyph_downloader: Callable[[str, set[str], int], bytes] = download_asset) -> dict[str, Any]:
    collections = discover(registry)
    matches = [item for item in collections if item.get("collectionId") == EXPECTED_COLLECTION]
    if len(matches) != 1:
        raise RuntimeError(f"Expected exactly one Oman HOT roads collection; found {len(matches)}")
    collection = matches[0]
    if collection.get("availabilityStatus") != "published_assets_found":
        raise RuntimeError("The Oman HOT roads collection has no published release")
    asset = collection.get("assets", {}).get("pmtiles")
    if not isinstance(asset, dict) or not asset.get("href"):
        raise RuntimeError("The current Oman HOT roads release has no PMTiles asset")
    url = str(asset["href"])
    from urllib.parse import urlparse
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in HOT_HOSTS:
        raise ValueError(f"Refusing untrusted HOT road asset URL: {url}")
    expected_size = asset.get("fileSize")
    if expected_size is not None and int(expected_size) > MAX_ROAD_ASSET:
        raise ValueError("Published road PMTiles asset exceeds the 64 MiB safety limit")
    data = downloader(url, HOT_HOSTS, MAX_ROAD_ASSET)
    if len(data) > MAX_ROAD_ASSET:
        raise ValueError("Downloaded road PMTiles asset exceeds the 64 MiB safety limit")
    validate_pmtiles_layout(data)
    inspection = inspect_pmtiles(data)
    validate_road_inspection(inspection)
    glyph_data = {}
    for glyph_range in GLYPH_RANGES:
        glyph_url = f"{FONT_BASE_URL}/{quote(FONT_STACK, safe='')}/{glyph_range}.pbf"
        glyph_bytes = glyph_downloader(glyph_url, PROTOMAPS_HOSTS, MAX_GLYPH_FILE)
        if not glyph_bytes or len(glyph_bytes) > MAX_GLYPH_FILE:
            raise ValueError(f"Invalid local glyph PBF size for range {glyph_range}")
        glyph_data[glyph_range] = glyph_bytes
    manifest = make_manifest(collection, asset, data, inspection, glyph_data)
    write_package(output, manifest, data, glyph_data)
    return {"output": str(output), "packageId": manifest["packageId"],
        "version": manifest["version"], "itemId": collection["itemId"],
        "assetBytes": len(data), "sha256": manifest["assets"][0]["sha256"],
        "sourceLayer": manifest["assets"][0]["sourceLayer"],
        "maxZoom": inspection.get("maxZoom"), "license": manifest["sources"][0]["license"],
        "glyphRanges": len(glyph_data), "glyphBytes": sum(map(len, glyph_data.values())),
        "labels": manifest["assets"][0]["labelLayers"][0]["field"]}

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
