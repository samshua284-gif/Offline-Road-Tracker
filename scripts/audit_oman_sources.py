#!/usr/bin/env python3
"""Resolve the current Oman HOT STAC releases without downloading map data."""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Callable
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
REGISTRY = ROOT / "data/sources/oman-geographic-sources.json"
USER_AGENT = "OfflineRoadTracker-DataAudit/1.0 (open-source dataset provenance audit)"
ALLOWED_HOT_HOSTS = {"production-raw-data-api.s3.amazonaws.com"}


def fetch_json(url: str) -> dict[str, Any]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in ALLOWED_HOT_HOSTS:
        raise ValueError(f"Refusing untrusted STAC URL: {url}")
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=45) as response:
        if response.status != 200:
            raise RuntimeError(f"HTTP {response.status} while reading {url}")
        raw = response.read(12 * 1024 * 1024 + 1)
    if len(raw) > 12 * 1024 * 1024:
        raise ValueError(f"STAC document exceeds 12 MiB: {url}")
    value = json.loads(raw.decode("utf-8"))
    if not isinstance(value, dict):
        raise ValueError(f"STAC document is not a JSON object: {url}")
    return value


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
    candidates = [link for link in links(country, "child") if link.get("href")]
    for link in candidates:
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


def resolve_hot_sources(registry: dict[str, Any], get_json: Callable[[str], dict[str, Any]] = fetch_json) -> list[dict[str, Any]]:
    hot_sources = [source for source in registry["sources"] if source.get("catalog") and source.get("collectionId")]
    if not hot_sources:
        raise RuntimeError("Registry has no HOT STAC sources")
    root_url = str(hot_sources[0]["catalog"])
    root = get_json(require_https(root_url, ALLOWED_HOT_HOSTS))
    country_code = str(registry["region"]["id"])
    country_links = [link for link in links(root, "child") if link.get("href", "").rstrip("/").endswith(f"/{country_code}/catalog.json")]
    if len(country_links) != 1:
        raise RuntimeError(f"Expected one country catalog for {country_code}; found {len(country_links)}")
    country = get_json(require_https(str(country_links[0]["href"]), ALLOWED_HOT_HOSTS))

    resolved = []
    for source in hot_sources:
        collection = resolve_collection(country, str(source["collectionId"]), get_json)
        item = resolve_latest_item(collection, get_json)
        assets = item["assets"]
        selected = {}
        for expected in source.get("expectedFormats", []):
            asset = assets.get(expected)
            if asset is None:
                continue
            href = require_https(str(asset.get("href", "")), ALLOWED_HOT_HOSTS)
            selected[expected] = {
                "href": href,
                "type": asset.get("type"),
                "roles": asset.get("roles", []),
                "title": asset.get("title"),
                "fileSize": asset.get("file:size") or asset.get("size"),
                "checksum": asset.get("file:checksum") or asset.get("checksum:multihash"),
            }
        if not selected:
            raise RuntimeError(f"No expected GeoParquet/PMTiles assets found for {source['id']}")
        resolved.append({
            "sourceId": source["id"],
            "collectionId": collection["id"],
            "collectionTitle": collection.get("title"),
            "itemId": item.get("id"),
            "itemDatetime": item_timestamp(item),
            "itemUrl": next((x.get("href") for x in links(item, "self")), None),
            "license": source.get("license"),
            "attribution": source.get("attribution"),
            "assets": selected,
            "stacProperties": {
                key: value for key, value in (item.get("properties") or {}).items()
                if key in {"datetime", "created", "updated", "start_datetime", "end_datetime", "license", "version"}
            },
        })
    return resolved


def head_source(url: str) -> dict[str, Any]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname != "download.geonames.org":
        raise ValueError(f"Unexpected GeoNames download host: {url}")
    request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=45) as response:
        return {
            "url": response.geturl(),
            "httpStatus": response.status,
            "contentLength": response.headers.get("Content-Length"),
            "lastModified": response.headers.get("Last-Modified"),
            "contentType": response.headers.get("Content-Type"),
        }


def build_report(registry_path: Path = REGISTRY, get_json: Callable[[str], dict[str, Any]] = fetch_json,
                 head: Callable[[str], dict[str, Any]] = head_source) -> dict[str, Any]:
    raw = registry_path.read_bytes()
    registry = json.loads(raw.decode("utf-8"))
    hot = resolve_hot_sources(registry, get_json)
    geonames = []
    for source in registry["sources"]:
        if source.get("id", "").startswith("geonames-") and source.get("download"):
            geonames.append({
                "sourceId": source["id"],
                "license": source.get("license"),
                "attribution": source.get("attribution"),
                "asset": head(str(source["download"])),
            })
    return {
        "reportSchemaVersion": 1,
        "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
        "region": registry["region"],
        "registrySha256": hashlib.sha256(raw).hexdigest(),
        "hotCollections": hot,
        "geonamesSources": geonames,
        "limitations": [
            "This is a source-resolution audit only; it does not download or package map data.",
            "HOT PMTiles source-layer names and GeoParquet columns/geometries still require inspection before package generation.",
            "No Arabic names are inferred or translated by this report.",
            "Resolved asset URLs may change at the next upstream release; rerun the audit before every data build."
        ]
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", default="oman-source-audit.json")
    args = parser.parse_args()
    try:
        report = build_report()
        output = Path(args.output)
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Resolved {len(report['hotCollections'])} HOT collections; report: {output}")
        for collection in report["hotCollections"]:
            print(f"- {collection['collectionId']} / {collection['itemId']}: {', '.join(collection['assets'])}")
        return 0
    except (OSError, ValueError, RuntimeError, urllib.error.URLError, json.JSONDecodeError) as exc:
        print(f"Source audit failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
