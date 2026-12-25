#!/usr/bin/env python3
"""Merge a newly verified layer into the durable Oman catalog without dropping other layers."""
from __future__ import annotations
import argparse
import datetime as dt
import hashlib
import json
import zipfile
from pathlib import Path
from urllib.parse import urlparse

REGION = "OM"
ALLOWED_HOST = "github.com"
RELEASE_PREFIX = "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/"
LAYERS = {"road", "satellite", "hybrid", "terrain"}


def load_existing(path: Path | None) -> dict:
    if path is None or not path.exists():
        return {"schemaVersion": 1, "region": REGION, "packages": []}
    value = json.loads(path.read_text(encoding="utf-8"))
    if value.get("schemaVersion") != 1 or value.get("region") != REGION:
        raise ValueError("Existing catalog has an unsupported schema or region")
    packages = value.get("packages")
    if not isinstance(packages, list):
        raise ValueError("Existing catalog packages must be a list")
    seen = set()
    for item in packages:
        validate_entry(item)
        layer = item["layerType"]
        if layer in seen:
            raise ValueError("Existing catalog contains duplicate layer entries")
        seen.add(layer)
    return value


def validate_entry(item: dict) -> None:
    if not isinstance(item, dict):
        raise ValueError("Catalog package entry must be an object")
    layer = item.get("layerType")
    if layer not in LAYERS:
        raise ValueError("Catalog contains an unsupported layer type")
    if item.get("region") != REGION:
        raise ValueError("Catalog package region must be OM")
    package_id = item.get("packageId")
    if not isinstance(package_id, str) or not package_id or len(package_id) > 120:
        raise ValueError("Catalog packageId is invalid")
    version = item.get("version")
    if not isinstance(version, str) or not version.strip():
        raise ValueError("Catalog package version is missing")
    digest = item.get("sha256")
    if not isinstance(digest, str) or len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
        raise ValueError("Catalog package SHA-256 is invalid")
    url = item.get("url")
    parsed = urlparse(url if isinstance(url, str) else "")
    if parsed.scheme != "https" or parsed.hostname != ALLOWED_HOST or parsed.username or parsed.password:
        raise ValueError("Catalog package URL must be an official HTTPS GitHub release URL")
    if not url.startswith(RELEASE_PREFIX):
        raise ValueError("Catalog package URL is outside the official Oman data release")


def build_entry(package_path: Path, layer_url: str) -> dict:
    with zipfile.ZipFile(package_path) as archive:
        if archive.testzip() is not None:
            raise ValueError("Layer package ZIP failed CRC validation")
        infos = archive.infolist()
        names = [info.filename for info in infos]
        if len(names) != len(set(names)):
            raise ValueError("Layer package ZIP contains duplicate paths")
        files = {info.filename: archive.read(info) for info in infos if not info.is_dir()}
        if "manifest.json" not in files:
            raise ValueError("Layer package manifest is missing")
        manifest = json.loads(files["manifest.json"].decode("utf-8"))
    if manifest.get("packageSchemaVersion") != 1 or manifest.get("region") != REGION:
        raise ValueError("Layer package manifest has unsupported schema or region")
    layer = manifest.get("layerType")
    if layer not in LAYERS:
        raise ValueError("Layer package manifest has unsupported layerType")
    if not isinstance(manifest.get("assets"), list) or not manifest["assets"]:
        raise ValueError("Layer package must contain at least one verified asset")
    for asset in manifest["assets"]:
        name, digest = asset.get("file"), asset.get("sha256")
        if (not isinstance(name, str) or not name or name.startswith("/")
                or "\\" in name or "\x00" in name or ".." in Path(name).parts
                or not isinstance(digest, str) or len(digest) != 64
                or any(c not in "0123456789abcdef" for c in digest)):
            raise ValueError("Layer package contains an invalid asset inventory")
        data = files.get(name)
        if data is None:
            data = files.get("assets/" + name)
        if data is None:
            raise ValueError("Layer package asset is missing: " + name)
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError("Layer package asset hash mismatch: " + name)
    version = manifest.get("version")
    sources = manifest.get("sources", [])
    if not isinstance(sources, list):
        raise ValueError("Layer package sources must be a list")
    source_releases = []
    for source in sources:
        if not isinstance(source, dict):
            raise ValueError("Layer package source metadata must be an object")
        name = str(source.get("name") or source.get("id") or "").strip()
        release = str(source.get("release") or "").strip()
        if not name or not release:
            raise ValueError("Layer package source name and release are required")
        source_releases.append(f"{name}: {release}")
    entry = {
        "layerType": layer,
        "packageId": manifest.get("packageId"),
        "version": version,
        "dataUpdatedAt": manifest.get("dataUpdatedAt") or version,
        "sourceReleases": source_releases,
        "region": REGION,
        "url": layer_url,
        "sha256": hashlib.sha256(package_path.read_bytes()).hexdigest(),
    }
    validate_entry(entry)
    return entry

def merge(existing: dict, entry: dict) -> dict:
    validate_entry(entry)
    packages = [item for item in existing["packages"] if item["layerType"] != entry["layerType"]]
    packages.append(entry)
    packages.sort(key=lambda item: ("road", "satellite", "hybrid", "terrain").index(item["layerType"]))
    return {
        "schemaVersion": 1,
        "region": REGION,
        "generatedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        "packages": packages,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--existing", type=Path)
    parser.add_argument("--package", type=Path, required=True)
    parser.add_argument("--url", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = merge(load_existing(args.existing), build_entry(args.package, args.url))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(args.output.suffix + ".tmp")
    try:
        temporary.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        json.loads(temporary.read_text(encoding="utf-8"))
        temporary.replace(args.output)
    finally:
        temporary.unlink(missing_ok=True)
    print(json.dumps({"layers": [item["layerType"] for item in result["packages"]]}, ensure_ascii=False))


if __name__ == "__main__":
    main()
