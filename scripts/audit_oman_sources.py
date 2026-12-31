#!/usr/bin/env python3
"""Resolve current licensed source releases for the four Oman offline map types."""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import math
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Callable
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
REGISTRY = ROOT / "data/sources/oman-geographic-sources.json"
USER_AGENT = "OfflineRoadTracker-DataAudit/1.1 (open-source dataset provenance audit)"
ALLOWED_HOT_HOSTS = {"production-raw-data-api.s3.amazonaws.com"}
ALLOWED_EARTH_SEARCH_HOSTS = {"earth-search.aws.element84.com"}
DEM_TILE_PATTERN = re.compile(r"^Copernicus_DSM_COG_(?:10|30)_(N|S)(\d{2})_00_(E|W)(\d{3})_00_DEM$")


def fetch_json(url: str) -> dict[str, Any]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in ALLOWED_HOT_HOSTS:
        raise ValueError(f"Refusing untrusted HOT STAC URL: {url}")
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=45) as response:
        raw = response.read(12 * 1024 * 1024 + 1)
    if len(raw) > 12 * 1024 * 1024:
        raise ValueError(f"STAC document exceeds 12 MiB: {url}")
    value = json.loads(raw.decode("utf-8"))
    if not isinstance(value, dict):
        raise ValueError(f"STAC document is not a JSON object: {url}")
    return value


def fetch_external_json(url: str, allowed_hosts: set[str]) -> dict[str, Any]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in allowed_hosts:
        raise ValueError(f"Refusing untrusted external JSON URL: {url}")
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/geo+json, application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        raw = response.read(24 * 1024 * 1024 + 1)
    if len(raw) > 24 * 1024 * 1024:
        raise ValueError(f"External JSON document exceeds 24 MiB: {url}")
    value = json.loads(raw.decode("utf-8"))
    if not isinstance(value, dict):
        raise ValueError(f"External JSON document is not an object: {url}")
    return value


def fetch_text(url: str, allowed_hosts: set[str], max_bytes: int = 8 * 1024 * 1024) -> str:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in allowed_hosts:
        raise ValueError(f"Refusing untrusted text URL: {url}")
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        raw = response.read(max_bytes + 1)
    if len(raw) > max_bytes:
        raise ValueError(f"Text source exceeds {max_bytes} bytes: {url}")
    return raw.decode("utf-8")


def links(document: dict[str, Any], rel: str) -> list[dict[str, Any]]:
    return [item for item in document.get("links", []) if isinstance(item, dict) and item.get("rel") == rel]


def require_https(url: str, allowed_hosts: set[str]) -> str:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in allowed_hosts:
        raise ValueError(f"Unexpected or insecure source URL: {url}")
    return url


def item_timestamp(item: dict[str, Any]) -> str:
    properties = item.get("properties") or {}
    return str(properties.get("datetime") or properties.get("created") or properties.get("updated") or "")


def resolve_collection(country: dict[str, Any], collection_id: str, get_json: Callable[[str], dict[str, Any]]) -> dict[str, Any]:
    for link in links(country, "child"):
        if not link.get("href"):
            continue
        collection = get_json(require_https(str(link["href"]), ALLOWED_HOT_HOSTS))
        if collection.get("id") == collection_id:
            return collection
    raise RuntimeError(f"Collection not found in Oman STAC catalog: {collection_id}")


def resolve_latest_item(collection: dict[str, Any], get_json: Callable[[str], dict[str, Any]]) -> dict[str, Any]:
    item_links = [link for link in links(collection, "item") if link.get("href")]
    if not item_links:
        item_links = [link for link in links(collection, "child") if link.get("href")]
    items = []
    for link in item_links:
        item = get_json(require_https(str(link["href"]), ALLOWED_HOT_HOSTS))
        if item.get("type") == "Feature" and isinstance(item.get("assets"), dict):
            items.append(item)
    if not items:
        raise RuntimeError(f"No STAC item with assets found for {collection.get('id')}")
    return max(items, key=item_timestamp)


def discover_hot_catalog_layers(registry: dict[str, Any],
                               get_json: Callable[[str], dict[str, Any]] = fetch_json) -> list[dict[str, Any]]:
    """List every Oman HOT collection and its current published vector assets."""
    hot_sources = [source for source in registry["sources"] if source.get("catalog") and source.get("collectionId")]
    if not hot_sources:
        raise RuntimeError("Registry has no HOT STAC catalog source")
    catalog_url = require_https(str(hot_sources[0]["catalog"]), ALLOWED_HOT_HOSTS)
    root = get_json(catalog_url)
    country_code = str(registry["region"]["id"])
    country_links = [link for link in links(root, "child")
                     if str(link.get("href", "")).rstrip("/").endswith(f"/{country_code}/catalog.json")]
    if len(country_links) != 1:
        raise RuntimeError(f"Expected one country catalog for {country_code}; found {len(country_links)}")
    country = get_json(require_https(str(country_links[0]["href"]), ALLOWED_HOT_HOSTS))
    discovered = []
    for child in links(country, "child"):
        href = child.get("href")
        if not href:
            continue
        collection = get_json(require_https(str(href), ALLOWED_HOT_HOSTS))
        collection_id = str(collection.get("id") or "")
        if not collection_id:
            raise RuntimeError(f"HOT child collection has no ID: {href}")
        item_links = [link for link in links(collection, "item") if link.get("href")]
        if not item_links:
            item_links = [link for link in links(collection, "child") if link.get("href")]
        latest = None
        if item_links:
            latest = resolve_latest_item(collection, get_json)
        assets = {}
        if latest:
            for key, asset in latest.get("assets", {}).items():
                if not isinstance(asset, dict) or not asset.get("href"):
                    continue
                asset_url = require_https(str(asset["href"]), ALLOWED_HOT_HOSTS)
                assets[str(key)] = {
                    "href": asset_url,
                    "type": asset.get("type"),
                    "roles": asset.get("roles", []),
                    "title": asset.get("title"),
                    "fileSize": asset.get("file:size") or asset.get("size"),
                    "checksum": asset.get("file:checksum") or asset.get("checksum:multihash"),
                }
        discovered.append({
            "collectionId": collection_id,
            "title": collection.get("title"),
            "description": collection.get("description"),
            "license": collection.get("license"),
            "keywords": collection.get("keywords", []),
            "itemId": latest.get("id") if latest else None,
            "itemDatetime": item_timestamp(latest) if latest else None,
            "assets": assets,
            "availabilityStatus": "published_assets_found" if assets else "no_published_item_assets",
        })
    return sorted(discovered, key=lambda item: item["collectionId"])


def resolve_hot_sources(registry: dict[str, Any], get_json: Callable[[str], dict[str, Any]] = fetch_json) -> list[dict[str, Any]]:
    hot_sources = [source for source in registry["sources"] if source.get("catalog") and source.get("collectionId")]
    if not hot_sources:
        raise RuntimeError("Registry has no HOT STAC sources")
    root = get_json(require_https(str(hot_sources[0]["catalog"]), ALLOWED_HOT_HOSTS))
    country_code = str(registry["region"]["id"])
    country_links = [link for link in links(root, "child") if link.get("href", "").rstrip("/").endswith(f"/{country_code}/catalog.json")]
    if len(country_links) != 1:
        raise RuntimeError(f"Expected one country catalog for {country_code}; found {len(country_links)}")
    country = get_json(require_https(str(country_links[0]["href"]), ALLOWED_HOT_HOSTS))
    resolved = []
    for source in hot_sources:
        collection = resolve_collection(country, str(source["collectionId"]), get_json)
        item = resolve_latest_item(collection, get_json)
        selected = {}
        for expected in source.get("expectedFormats", []):
            asset = item["assets"].get(expected)
            if asset is None:
                continue
            href = require_https(str(asset.get("href", "")), ALLOWED_HOT_HOSTS)
            selected[expected] = {
                "href": href, "type": asset.get("type"), "roles": asset.get("roles", []),
                "title": asset.get("title"), "fileSize": asset.get("file:size") or asset.get("size"),
                "checksum": asset.get("file:checksum") or asset.get("checksum:multihash"),
            }
        if not selected:
            raise RuntimeError(f"No expected GeoParquet/PMTiles assets found for {source['id']}")
        resolved.append({
            "sourceId": source["id"], "collectionId": collection["id"],
            "collectionTitle": collection.get("title"), "itemId": item.get("id"),
            "itemDatetime": item_timestamp(item),
            "itemUrl": next((x.get("href") for x in links(item, "self")), None),
            "license": source.get("license"), "attribution": source.get("attribution"),
            "assets": selected,
            "stacProperties": {key: value for key, value in (item.get("properties") or {}).items()
                               if key in {"datetime", "created", "updated", "start_datetime", "end_datetime", "license", "version"}},
        })
    return resolved


def resolve_satellite_source(source: dict[str, Any], now: dt.datetime | None = None,
                             get_json: Callable[[str, set[str]], dict[str, Any]] = fetch_external_json,
                             max_pages: int = 100, boundary_geometry: Any | None = None) -> dict[str, Any]:
    host = urlparse(str(source["stacApi"])).hostname
    allowed_hosts = {str(host)}
    current = now or dt.datetime.now(dt.timezone.utc)
    start = current - dt.timedelta(days=int(source.get("lookbackDays", 730)))
    # A single two-year national search exceeds the per-query page
    # budget (100 pages x 100 = 10,000 scenes) and was truncated, so
    # the cloud-free build rightly refused it. Split adaptively
    # instead: when a partition cannot be paged to completion within
    # the budget, divide it in time, then in space (longest bbox
    # axis), alternating, until every leaf partition pages fully.
    # numberMatched, when the API reports it, triggers the split
    # after one probe page instead of wasting the whole budget.
    # Scenes on shared split edges are deduplicated by item id.
    page_size = 100
    capacity = max(1, int(max_pages)) * page_size
    max_partitions = 64
    stats = {"pages": 0, "partitions": 0, "splits": 0, "truncated": False}
    items_by_id: dict[str, dict[str, Any]] = {}

    def fmt_coord(value: float) -> str:
        return str(int(value)) if float(value).is_integer() else repr(float(value))

    def matched_count(document: dict[str, Any]) -> int | None:
        for value in (document.get("numberMatched"),
                      (document.get("context") or {}).get("matched")):
            try:
                return int(value)
            except (TypeError, ValueError):
                continue
        return None

    def split_partition(bbox, span_start, span_end, depth):
        """Return two child partitions, or None when unsplittable."""
        if stats["partitions"] + 2 > max_partitions:
            return None
        west_, south_, east_, north_ = bbox
        # Alternate time and space so both dimensions shrink; fall
        # back to whichever dimension can still divide.
        for prefer_time in ((depth % 2 == 0), (depth % 2 != 0)):
            if prefer_time:
                if span_end - span_start > dt.timedelta(days=2):
                    mid = span_start + (span_end - span_start) / 2
                    stats["splits"] += 1
                    return [(bbox, span_start, mid),
                            (bbox, mid + dt.timedelta(seconds=1), span_end)]
            else:
                if max(east_ - west_, north_ - south_) > 0.5:
                    stats["splits"] += 1
                    if east_ - west_ >= north_ - south_:
                        mid = (west_ + east_) / 2
                        return [([west_, south_, mid, north_], span_start, span_end),
                                ([mid, south_, east_, north_], span_start, span_end)]
                    mid = (south_ + north_) / 2
                    return [([west_, south_, east_, mid], span_start, span_end),
                            ([west_, mid, east_, north_], span_start, span_end)]
        return None

    def fetch_partition(bbox, span_start, span_end, depth):
        stats["partitions"] += 1
        params = urllib.parse.urlencode({
            "collections": source["collectionId"],
            "bbox": ",".join(fmt_coord(x) for x in bbox),
            "datetime": (f"{span_start.strftime('%Y-%m-%dT%H:%M:%SZ')}/"
                         f"{span_end.strftime('%Y-%m-%dT%H:%M:%SZ')}"),
            "limit": str(page_size),
        })
        url = str(source["stacApi"]) + "?" + params
        visited_page_urls: set[str] = set()
        for page in range(max(1, int(max_pages))):
            page_url = require_https(url, allowed_hosts)
            if page_url in visited_page_urls:
                raise RuntimeError(f"Sentinel-2 STAC pagination loop detected at page {page + 1}")
            visited_page_urls.add(page_url)
            document = get_json(page_url, allowed_hosts)
            stats["pages"] += 1
            features = document.get("features")
            if not isinstance(features, list):
                raise RuntimeError("Sentinel-2 STAC search returned no features array")
            if page == 0:
                matched = matched_count(document)
                if matched is not None and matched > capacity:
                    children = split_partition(bbox, span_start, span_end, depth)
                    if children is not None:
                        for child in children:
                            fetch_partition(*child, depth + 1)
                        return
            for feature in features:
                if isinstance(feature, dict) and isinstance(feature.get("assets"), dict):
                    key = str(feature.get("id") or id(feature))
                    items_by_id.setdefault(key, feature)
            next_links = [link for link in links(document, "next") if link.get("href")]
            if not next_links:
                return
            url = require_https(str(next_links[0]["href"]), allowed_hosts)
            if url in visited_page_urls:
                raise RuntimeError(f"Sentinel-2 STAC pagination loop detected at page {page + 1}")
        # Page budget exhausted with a next page still available:
        # split this partition and page each half to completion.
        children = split_partition(bbox, span_start, span_end, depth)
        if children is None:
            stats["truncated"] = True
            return
        for child in children:
            fetch_partition(*child, depth + 1)

    fetch_partition([float(x) for x in source["bbox"]], start, current, 0)
    items = list(items_by_id.values())
    next_links = [{}] if stats["truncated"] else []
    if not items:
        raise RuntimeError("No Sentinel-2 L2A scenes found for Oman in the configured lookback period")

    # Prefer geometrically complementary scenes over one arbitrary scene per MGRS tile.
    # The greedy pass uses equal-area measurements and rejects redundant footprints.
    from shapely.geometry import box, shape
    from shapely.ops import transform, unary_union
    from pyproj import Transformer

    west, south, east, north = [float(value) for value in source["bbox"]]
    search_area = boundary_geometry if boundary_geometry is not None else box(west, south, east, north)
    if not search_area.is_valid:
        search_area = search_area.buffer(0)
    if search_area.is_empty or search_area.area <= 0:
        raise RuntimeError("Oman satellite selection boundary is empty or invalid")
    project = Transformer.from_crs("EPSG:4326", "EPSG:6933", always_xy=True).transform
    candidates: list[dict[str, Any]] = []
    best_without_geometry: dict[str, dict[str, Any]] = {}
    for item in items:
        props = item.get("properties") or {}
        try:
            cloud = float(props.get("eo:cloud_cover", 100.0))
        except (TypeError, ValueError):
            cloud = 100.0
        if not math.isfinite(cloud) or cloud > float(source.get("maxCloudCoverPercent", 100)):
            continue
        tile_value = props.get("s2:mgrs_tile") or props.get("mgrs:tile") or props.get("grid:code")
        if tile_value:
            tile = str(tile_value).removeprefix("MGRS-")
        else:
            zone, band, square = props.get("mgrs:utm_zone"), props.get("mgrs:latitude_band"), props.get("mgrs:grid_square")
            if zone is None or not band or not square:
                raise RuntimeError(f"Sentinel scene {item.get('id')} has no recognized MGRS tile metadata")
            tile = f"{int(zone):02d}{band}{square}"
        geometry = item.get("geometry")
        if isinstance(geometry, dict):
            try:
                footprint = shape(geometry)
                if not footprint.is_valid:
                    footprint = footprint.buffer(0)
                footprint = footprint.intersection(search_area)
                if footprint.is_empty or footprint.area <= 0:
                    continue
                projected = transform(project, footprint)
                if projected.is_empty or projected.area <= 0:
                    continue
                candidates.append({"item": item, "cloud": cloud, "tile": tile, "footprint": projected})
            except Exception:
                # Invalid or unprojectable geometries are not eligible for spatial selection.
                continue
        else:
            record = {"item": item, "cloud": cloud, "tile": tile}
            previous = best_without_geometry.get(tile)
            if previous is None or cloud < previous["cloud"] or (cloud == previous["cloud"] and item_timestamp(item) > item_timestamp(previous["item"])):
                best_without_geometry[tile] = record

    selected_records: list[dict[str, Any]] = []
    covered_geometry = None
    max_scenes = max(1, int(source.get("maxSelectedScenes", 250)))
    min_gain_percent = max(0.0, float(source.get("minimumMarginalCoveragePercent", 0.02)))
    total_area = transform(project, search_area).area
    while candidates and len(selected_records) < max_scenes:
        scored = []
        for candidate in candidates:
            gain = candidate["footprint"].area if covered_geometry is None else candidate["footprint"].difference(covered_geometry).area
            gain_percent = gain / total_area * 100.0 if total_area else 0.0
            scored.append((gain_percent, candidate["cloud"], item_timestamp(candidate["item"]), candidate))
        gain_percent, _cloud, _date, best = max(scored, key=lambda value: (value[0], -value[1], value[2]))
        if gain_percent < min_gain_percent:
            break
        selected_records.append(best)
        covered_geometry = best["footprint"] if covered_geometry is None else unary_union([covered_geometry, best["footprint"]])
        candidates.remove(best)

    # Footprint coverage alone leaves cloud pixels with no other real
    # acquisition to fill them (Hilal's field cloud), and the clearest
    # scenes of a tile can all be partial swaths missing the same strip
    # (SCL class 0), which capped clear coverage near 71%. Keep up to
    # twenty-four alternates per MGRS tile chosen greedily for marginal
    # footprint area weighted by clarity, so footprint diversity fills
    # the class-0 strips and clarity fills the cloud pixels.
    chosen_ids = {id(record["item"]) for record in selected_records}
    by_tile: dict[str, list[dict[str, Any]]] = {}
    for candidate in candidates:
        by_tile.setdefault(candidate["tile"], []).append(candidate)
    for tile in sorted(by_tile):
        pool = [c for c in by_tile[tile] if id(c["item"]) not in chosen_ids]
        kept_records = [r for r in selected_records if r["tile"] == tile]
        kept = len(kept_records)
        tile_union = None
        for record in kept_records + pool:
            tile_union = record["footprint"] if tile_union is None else unary_union([tile_union, record["footprint"]])
        tile_area = tile_union.area if tile_union is not None else 0.0
        covered = None
        for record in kept_records:
            covered = record["footprint"] if covered is None else unary_union([covered, record["footprint"]])
        while pool and kept < 24 and len(selected_records) < max_scenes:
            if (kept >= 8 and covered is not None and tile_area > 0
                    and covered.area >= 0.999 * tile_area):
                break
            def alternate_score(candidate):
                gain = (candidate["footprint"].area if covered is None
                        else candidate["footprint"].difference(covered).area)
                return (gain * (1.0 - candidate["cloud"] / 100.0)
                        + candidate["footprint"].area * 0.01
                        * (1.0 - candidate["cloud"] / 100.0))
            best = max(pool, key=lambda c: (alternate_score(c), -c["cloud"], item_timestamp(c["item"])))
            pool.remove(best)
            selected_records.append(best)
            chosen_ids.add(id(best["item"]))
            kept += 1
            covered = best["footprint"] if covered is None else unary_union([covered, best["footprint"]])

    # Geometry-free records are retained only for legacy STAC fixtures and are never
    # allowed to displace a spatially measured candidate for the same tile.
    selected_tiles = {record["tile"] for record in selected_records}
    selected_records.extend(record for tile, record in sorted(best_without_geometry.items()) if tile not in selected_tiles)
    if not selected_records:
        raise RuntimeError("Sentinel-2 scenes were found, but none met the configured cloud/geometry requirements")
    selected = []
    for record in sorted(selected_records, key=lambda value: (value["tile"], item_timestamp(value["item"]), value["item"].get("id", ""))):
        item = record["item"]
        asset_records = {}
        for asset_key in source.get("assets", []):
            asset = (item.get("assets") or {}).get(asset_key)
            if not isinstance(asset, dict) or not asset.get("href"):
                continue
            href = str(asset["href"])
            parsed = urlparse(href)
            if parsed.scheme != "https" or parsed.hostname not in set(source.get("allowedAssetHosts", [])):
                raise ValueError(f"Unexpected Sentinel asset URL: {href}")
            asset_records[asset_key] = {"href": href, "type": asset.get("type"), "roles": asset.get("roles", [])}
        if source.get("preferredAsset") not in asset_records and not all(k in asset_records for k in ("red", "green", "blue")):
            raise RuntimeError(f"Sentinel scene {item.get('id')} lacks a true-colour asset")
        selected.append({
            "mgrsTile": record["tile"], "itemId": item.get("id"), "datetime": item_timestamp(item),
            "bbox": item.get("bbox"), "geometry": item.get("geometry"),
            "cloudCoverPercent": record["cloud"], "assets": asset_records,
            "license": source.get("license"), "attribution": source.get("attribution"),
        })
    return {
        "sourceId": source["id"], "collectionId": source["collectionId"],
        "bbox": source["bbox"], "targetResolutionMetres": source["groundSampleDistanceMetres"],
        "lookbackStart": start.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "itemsScanned": len(items), "pagesScanned": stats["pages"],
        "searchPartitions": stats["partitions"], "searchSplits": stats["splits"],
        "paginationComplete": not bool(next_links),
        "nextPageAvailable": bool(next_links),
        "selectedSceneCount": len(selected), "selectedScenes": selected,
        "selectionMethod": "greedy_max_marginal_footprint_area_epsg6933",
        "selectionMaxScenes": max_scenes,
        "selectionMinimumMarginalCoveragePercent": min_gain_percent,
        "selectionPolicy": source["selectionPolicy"],
        "note": "Selected scenes are inputs to a later cloud-masked mosaic. They are not yet a seamless national satellite map. If paginationComplete is false, the scene selection is a bounded sample and must not be treated as full regional coverage."
    }


def parse_dem_tile(name: str) -> tuple[int, int] | None:
    match = DEM_TILE_PATTERN.fullmatch(name.strip())
    if not match:
        return None
    lat = int(match.group(2)) * (1 if match.group(1) == "N" else -1)
    lon = int(match.group(4)) * (1 if match.group(3) == "E" else -1)
    return lat, lon


def load_oman_satellite_boundary(get_json: Callable[[str, set[str]], dict[str, Any]] = fetch_external_json):
    """Load the authoritative geoBoundaries Oman ADM0 polygon for scene selection."""
    from shapely.geometry import shape
    metadata_url = "https://www.geoboundaries.org/api/current/gbOpen/OMN/ADM0/"
    metadata = get_json(metadata_url, {"www.geoboundaries.org"})
    download_url = metadata.get("gjDownloadURL")
    if not isinstance(download_url, str):
        raise ValueError("geoBoundaries did not provide an Oman GeoJSON URL")
    parsed = urlparse(download_url)
    allowed = {"github.com", "raw.githubusercontent.com", "www.geoboundaries.org"}
    if parsed.scheme != "https" or parsed.hostname not in allowed:
        raise ValueError("Untrusted geoBoundaries Oman GeoJSON URL")
    document = get_json(download_url, {parsed.hostname})
    matches = []
    for feature in document.get("features", []):
        properties = feature.get("properties") or {}
        codes = {str(properties.get(key, "")).strip().upper() for key in ("shapeISO", "ISO_A3", "ISO3", "boundaryISO", "iso_a3")}
        if "OMN" in codes and feature.get("geometry"):
            geometry = shape(feature["geometry"])
            if not geometry.is_valid:
                geometry = geometry.buffer(0)
            if not geometry.is_empty:
                matches.append(geometry)
    if len(matches) != 1:
        raise ValueError(f"Expected one geoBoundaries Oman ADM0 polygon, found {len(matches)}")
    return matches[0], str(metadata.get("boundaryID") or metadata.get("buildDate") or "current")

def resolve_dem_source(source: dict[str, Any], bbox: list[float],
                       get_text: Callable[[str, set[str]], str] = fetch_text) -> dict[str, Any]:
    base = str(source["tileList"])
    host = urlparse(base).hostname
    if not host or not host.endswith(".s3.amazonaws.com"):
        raise ValueError(f"Unexpected DEM tile-list host: {base}")
    lines = get_text(base, {host}).splitlines()
    available = {line.strip() for line in lines if parse_dem_tile(line.strip()) is not None}
    west, south, east, north = bbox
    required = {(lat, lon) for lat in range(math.floor(south), math.ceil(north))
                for lon in range(math.floor(west), math.ceil(east))}
    found = sorted(name for name in available if (coords := parse_dem_tile(name)) in required)
    present_coords = {parse_dem_tile(name) for name in found}
    bbox_unlisted = sorted(f"{lat:+03d}/{lon:+04d}" for lat, lon in required if (lat, lon) not in present_coords)
    return {
        "sourceId": source["id"], "resolutionMetres": source["resolutionMetres"],
        "tileListUrl": base, "candidateGridCellCount": len(required),
        "listedTileCount": len(found), "listedTiles": found,
        "bboxUnlistedGridCells": bbox_unlisted,
        "coverageAssessment": "requires_authoritative_boundary_intersection",
        "unlistedCellsAreNotCoverageGaps": True,
        "license": source.get("license"),
        "attribution": source.get("attribution"),
        "note": "Unlisted cells are calculated only against a search bounding box. They are not coverage gaps: intersect grid cells with an authoritative national land boundary before assessing missing land coverage."
    }


def head_source(url: str) -> dict[str, Any]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname != "download.geonames.org":
        raise ValueError(f"Unexpected GeoNames download host: {url}")
    request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=45) as response:
        return {"url": response.geturl(), "httpStatus": response.status,
                "contentLength": response.headers.get("Content-Length"),
                "lastModified": response.headers.get("Last-Modified"),
                "contentType": response.headers.get("Content-Type")}


def build_report(registry_path: Path = REGISTRY, get_json: Callable[[str], dict[str, Any]] = fetch_json,
                 head: Callable[[str], dict[str, Any]] = head_source,
                 external_json: Callable[[str, set[str]], dict[str, Any]] = fetch_external_json,
                 get_text: Callable[[str, set[str]], str] = fetch_text,
                 satellite_max_pages: int = 50, satellite_boundary: Any | None = None,
                 satellite_boundary_release: str | None = None) -> dict[str, Any]:
    raw = registry_path.read_bytes()
    registry = json.loads(raw.decode("utf-8"))
    hot = resolve_hot_sources(registry, get_json)
    hot_catalog_layers = discover_hot_catalog_layers(registry, get_json)
    try:
        from .inspect_oman_assets import inspect_hot_collections
    except ImportError:
        from inspect_oman_assets import inspect_hot_collections
    catalog_inspection_inputs = [
        {
            "sourceId": item["collectionId"],
            "collectionId": item["collectionId"],
            "itemId": item.get("itemId"),
            "itemDatetime": item.get("itemDatetime"),
            "license": item.get("license") or "ODbL-1.0",
            "attribution": "© OpenStreetMap contributors",
            "assets": {
                key: asset for key, asset in item.get("assets", {}).items()
                if key in {"pmtiles", "geoparquet"}
            },
        }
        for item in hot_catalog_layers
        if item.get("availabilityStatus") == "published_assets_found"
    ]
    hot_asset_inspections = inspect_hot_collections(catalog_inspection_inputs)
    geonames = []
    for source in registry["sources"]:
        if source.get("id", "").startswith("geonames-") and source.get("download"):
            geonames.append({"sourceId": source["id"], "license": source.get("license"),
                             "attribution": source.get("attribution"), "asset": head(str(source["download"]))})
    satellite_sources = [s for s in registry["sources"] if s.get("stacApi")]
    satellite = [resolve_satellite_source(s, get_json=external_json, max_pages=satellite_max_pages, boundary_geometry=satellite_boundary)
                 for s in satellite_sources]
    terrain_sources = [s for s in registry["sources"] if s.get("tileList")]
    terrain = [resolve_dem_source(s, registry["region"].get("bbox", [51.8, 16.6, 60.0, 26.5]), get_text)
               for s in terrain_sources]
    return {
        "reportSchemaVersion": 2,
        "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
        "region": registry["region"], "mapTypes": registry.get("mapTypes", []),
        "registrySha256": hashlib.sha256(raw).hexdigest(),
        "hotCollections": hot, "hotCatalogLayers": hot_catalog_layers,
        "hotAssetInspections": hot_asset_inspections,
        "satelliteSources": satellite,
        "satelliteBoundaryRelease": satellite_boundary_release,
        "terrainSources": terrain, "geonamesSources": geonames,
        "limitations": [
            "This is a source-resolution audit only; it does not download, mosaic, or package map data.",
            "Sentinel-2 scenes are selected inputs, not a cloud-free national mosaic; 10 m is not street-level imagery.",
            "A Sentinel-2 search is split in time and space until every partition pages to completion within the configured per-partition page limit; paginationComplete is false only if a partition still cannot complete, and then its selected scenes are a bounded sample, not complete regional coverage.",
            "Copernicus DEM tile availability is reported against a search bounding box only; unlisted cells are not land-coverage gaps until intersected with an authoritative national boundary.",
            "Copernicus DEM is a DSM, not a bare-earth DTM.",
            "Published HOT PMTiles metadata and GeoParquet schemas are inspected and checksummed for every discovered Oman collection; source data still needs transformation, coverage validation and package generation.",
            "No Arabic names are inferred or translated by this report.",
            "Official Oman map publication and redistribution requirements must be cleared with the national authority."
        ]
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", default="oman-source-audit.json")
    parser.add_argument("--satellite-max-pages", type=int, default=100,
                        help="Maximum Sentinel-2 STAC pages per search partition; larger searches split in time and space (default: 100; hard limit: 100)")
    args = parser.parse_args()
    if not 1 <= args.satellite_max_pages <= 100:
        parser.error("--satellite-max-pages must be between 1 and 100")
    try:
        boundary, boundary_release = load_oman_satellite_boundary()
        report = build_report(satellite_max_pages=args.satellite_max_pages, satellite_boundary=boundary, satellite_boundary_release=boundary_release)
        output = Path(args.output)
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Resolved {len(report['hotCollections'])} HOT collections, "
              f"{len(report['satelliteSources'])} satellite source(s), "
              f"{len(report['terrainSources'])} terrain source(s); report: {output}")
        return 0
    except (OSError, ValueError, RuntimeError, urllib.error.URLError, json.JSONDecodeError) as exc:
        print(f"Source audit failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
