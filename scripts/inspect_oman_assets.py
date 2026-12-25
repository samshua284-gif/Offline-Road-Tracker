"""Download and inspect the small, published HOT Oman vector assets safely."""
from __future__ import annotations

import gzip
import hashlib
import io
import json
import struct
import zlib
import time
import urllib.error
import urllib.request
from typing import Any, Callable
from urllib.parse import urlparse

HOT_HOSTS = {"production-raw-data-api.s3.amazonaws.com"}
USER_AGENT = "OfflineRoadTracker-DataAudit/1.2 (open-source dataset provenance audit)"
MAX_ASSET_BYTES = 64 * 1024 * 1024
PMTILES_HEADER_SIZE = 127
MAX_PMTILES_METADATA_BYTES = 16 * 1024 * 1024


def download_asset(url: str, allowed_hosts: set[str] = HOT_HOSTS,
                   max_bytes: int = MAX_ASSET_BYTES) -> bytes:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in allowed_hosts:
        raise ValueError(f"Refusing untrusted data asset URL: {url}")
    raw = b""
    last_error: Exception | None = None
    for attempt in range(3):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=120) as response:
                final = urlparse(response.geturl())
                if final.scheme != "https" or final.hostname not in allowed_hosts:
                    raise ValueError(f"Data asset redirected to an untrusted host: {response.geturl()}")
                chunks = []
                total = 0
                while total <= max_bytes:
                    chunk = response.read(min(1024 * 1024, max_bytes + 1 - total))
                    if not chunk:
                        break
                    chunks.append(chunk)
                    total += len(chunk)
                raw = b"".join(chunks)
                declared = response.headers.get("Content-Length")
                if declared is not None and declared.isdigit() and len(raw) != int(declared):
                    raise ConnectionError(
                        f"Truncated download: {len(raw)} of {declared} bytes")
            break
        except (urllib.error.URLError, TimeoutError, ConnectionError) as exc:
            last_error = exc
            if attempt == 2:
                raise
            time.sleep(2 * (attempt + 1))
    if len(raw) > max_bytes:
        raise ValueError(f"Data asset exceeds {max_bytes} bytes: {url}")
    if not raw:
        raise ValueError(f"Data asset is empty: {url}")
    return raw


def _decompress_metadata(raw: bytes, compression: int) -> bytes:
    if compression == 1:
        result = raw
    elif compression == 2:
        decoder = zlib.decompressobj(16 + zlib.MAX_WBITS)
        try:
            result = decoder.decompress(raw, MAX_PMTILES_METADATA_BYTES + 1)
        except zlib.error as exc:
            raise ValueError("PMTiles gzip metadata is invalid") from exc
        if len(result) > MAX_PMTILES_METADATA_BYTES or decoder.unconsumed_tail:
            raise ValueError("PMTiles metadata exceeds the 16 MiB decompressed safety limit")
        try:
            result += decoder.flush(MAX_PMTILES_METADATA_BYTES + 1 - len(result))
        except zlib.error as exc:
            raise ValueError("PMTiles gzip metadata is invalid") from exc
        if not decoder.eof or decoder.unused_data:
            raise ValueError("PMTiles gzip metadata stream is incomplete or has trailing data")
    elif compression == 3:
        try:
            import brotli
        except ImportError as exc:
            raise RuntimeError("brotli is required to inspect this PMTiles metadata") from exc
        result = brotli.decompress(raw)
    else:
        raise ValueError(f"Unsupported PMTiles internal compression value: {compression}")
    if len(result) > MAX_PMTILES_METADATA_BYTES:
        raise ValueError("PMTiles metadata exceeds the 16 MiB decompressed safety limit")
    return result


def inspect_pmtiles(raw: bytes) -> dict[str, Any]:
    if len(raw) < PMTILES_HEADER_SIZE:
        raise ValueError("PMTiles asset is shorter than its v3 header")
    if raw[:7] != b"PMTiles" or raw[7] != 3:
        raise ValueError("Asset is not PMTiles version 3")
    read_u64 = lambda offset: struct.unpack_from("<Q", raw, offset)[0]
    metadata_offset = read_u64(24)
    metadata_length = read_u64(32)
    if metadata_offset < PMTILES_HEADER_SIZE or metadata_length <= 0:
        raise ValueError("PMTiles metadata section has invalid offsets")
    if metadata_offset > len(raw) or metadata_length > len(raw) - metadata_offset:
        raise ValueError("PMTiles metadata section exceeds downloaded asset")
    compression = raw[97]
    metadata_bytes = _decompress_metadata(raw[metadata_offset:metadata_offset + metadata_length], compression)
    metadata = json.loads(metadata_bytes.decode("utf-8"))
    if not isinstance(metadata, dict):
        raise ValueError("PMTiles metadata must be a JSON object")
    layers = metadata.get("vector_layers", [])
    if not isinstance(layers, list):
        raise ValueError("PMTiles vector_layers metadata must be an array")
    vector_layers = []
    seen_layer_ids = set()
    for index, layer in enumerate(layers):
        if not isinstance(layer, dict) or not isinstance(layer.get("id"), str) or not layer["id"].strip():
            raise ValueError(f"PMTiles vector layer {index} has no valid id")
        if layer["id"] in seen_layer_ids:
            raise ValueError("PMTiles metadata contains duplicate vector layer id")
        seen_layer_ids.add(layer["id"])
        fields = layer.get("fields", {})
        if not isinstance(fields, dict) or any(not isinstance(key, str) for key in fields):
            raise ValueError("PMTiles vector layer fields must be an object with string keys")
        for zoom_key in ("minzoom", "maxzoom"):
            zoom = layer.get(zoom_key)
            if zoom is not None and (isinstance(zoom, bool) or not isinstance(zoom, (int, float)) or not 0 <= zoom <= 30):
                raise ValueError(f"PMTiles vector layer has invalid {zoom_key}")
        if layer.get("minzoom") is not None and layer.get("maxzoom") is not None and layer["minzoom"] > layer["maxzoom"]:
            raise ValueError("PMTiles vector layer minzoom exceeds maxzoom")
        vector_layers.append({
            "id": layer["id"],
            "fields": sorted(fields.keys()),
            "minzoom": layer.get("minzoom"),
            "maxzoom": layer.get("maxzoom"),
            "description": layer.get("description"),
        })
    tile_type = raw[99]
    tile_type_names = {1: "mvt", 2: "png", 3: "jpeg", 4: "webp", 5: "avif"}
    if tile_type not in tile_type_names:
        raise ValueError(f"Unsupported PMTiles tile type: {tile_type}")
    return {
        "format": "PMTiles",
        "version": raw[7],
        "tileType": tile_type_names[tile_type],
        "internalCompression": compression,
        "minZoom": raw[100],
        "maxZoom": raw[101],
        "addressedTiles": read_u64(72),
        "tileEntries": read_u64(80),
        "tileContents": read_u64(88),
        "metadata": metadata,
        "vectorLayers": vector_layers,
    }


def inspect_geoparquet(raw: bytes) -> dict[str, Any]:
    try:
        import pyarrow.parquet as pq
    except ImportError as exc:
        raise RuntimeError("pyarrow is required to inspect GeoParquet schemas") from exc
    parquet = pq.ParquetFile(io.BytesIO(raw))
    schema = parquet.schema_arrow
    schema_metadata = schema.metadata or {}
    geo_raw = schema_metadata.get(b"geo")
    if not geo_raw:
        raise ValueError("Parquet file has no GeoParquet 'geo' metadata")
    geo = json.loads(geo_raw.decode("utf-8"))
    geometry_columns = geo.get("columns", {})
    if not isinstance(geometry_columns, dict) or not geometry_columns:
        raise ValueError("GeoParquet metadata declares no geometry columns")
    geometry_summary = {}
    for name, details in geometry_columns.items():
        if not isinstance(details, dict):
            continue
        geometry_summary[name] = {
            "encoding": details.get("encoding"),
            "geometryTypes": details.get("geometry_types", []),
            "crs": details.get("crs"),
            "bbox": details.get("bbox"),
            "orientation": details.get("orientation"),
        }
    return {
        "format": "GeoParquet",
        "geoParquetVersion": geo.get("version"),
        "primaryColumn": geo.get("primary_column"),
        "rowCount": parquet.metadata.num_rows,
        "columns": [{"name": field.name, "type": str(field.type), "nullable": field.nullable}
                    for field in schema],
        "geometryColumns": geometry_summary,
    }


def inspect_hot_collections(hot_collections: list[dict[str, Any]],
                            downloader: Callable[[str, set[str], int], bytes] = download_asset
                            ) -> list[dict[str, Any]]:
    reports = []
    for collection in hot_collections:
        inspected_assets = {}
        for key, asset in collection.get("assets", {}).items():
            url = str(asset.get("href", ""))
            raw = downloader(url, HOT_HOSTS, MAX_ASSET_BYTES)
            expected_size = asset.get("fileSize")
            if expected_size is not None and int(expected_size) != len(raw):
                raise ValueError(
                    f"HOT asset size mismatch for {collection.get('sourceId')}/{key}: "
                    f"expected {expected_size}, received {len(raw)}"
                )
            digest = hashlib.sha256(raw).hexdigest()
            if key == "pmtiles":
                details = inspect_pmtiles(raw)
                if details["tileType"] != "mvt":
                    raise ValueError(f"HOT vector asset is not MVT: {collection.get('sourceId')}")
            elif key == "geoparquet":
                details = inspect_geoparquet(raw)
            else:
                continue
            inspected_assets[key] = {
                "url": url,
                "byteLength": len(raw),
                "sha256": digest,
                "inspection": details,
            }
        if not inspected_assets:
            raise RuntimeError(f"No inspectable HOT vector assets for {collection.get('sourceId')}")
        reports.append({
            "sourceId": collection.get("sourceId"),
            "collectionId": collection.get("collectionId"),
            "itemId": collection.get("itemId"),
            "itemDatetime": collection.get("itemDatetime"),
            "license": collection.get("license"),
            "attribution": collection.get("attribution"),
            "assets": inspected_assets,
        })
    return reports
