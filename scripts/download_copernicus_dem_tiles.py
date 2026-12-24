#!/usr/bin/env python3
"""Download source-authentic Copernicus DEM GLO-30/GLO-90 COG tiles for a bbox.

This is an ingestion stage only: it preserves original elevation samples and
source files. It does not claim country coverage or produce a clipped map.
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import http.client
import json
import math
import re
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Iterable

TILE_RE = re.compile(
    r"Copernicus_DSM_COG_(?P<resolution>10|30)_(?P<ns>[NS])(?P<lat>\d{2})_00_"
    r"(?P<ew>[EW])(?P<lon>\d{3})_00_DEM"
)
BASES = {
    "glo30": ("https://copernicus-dem-30m.s3.eu-central-1.amazonaws.com", "10"),
    "glo90": ("https://copernicus-dem-90m.s3.eu-central-1.amazonaws.com", "30"),
}
ATTRIBUTION = (
    "© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 "
    "provided under COPERNICUS by the European Union and ESA; all rights reserved"
)


def parse_tile_name(value: str, expected_resolution: str) -> dict | None:
    match = TILE_RE.search(value)
    if not match or match.group("resolution") != expected_resolution:
        return None
    lat_abs, lon_abs = int(match.group("lat")), int(match.group("lon"))
    south = -lat_abs if match.group("ns") == "S" else lat_abs
    west = -lon_abs if match.group("ew") == "W" else lon_abs
    # A one-degree tile must remain inside the valid geographic domain.
    # Reject malformed edge names rather than publishing out-of-range bounds.
    if not (-90 <= south < south + 1 <= 90 and -180 <= west < west + 1 <= 180):
        return None
    return {
        "name": match.group(0),
        "south": south,
        "north": south + 1,
        "west": west,
        "east": west + 1,
    }


def intersects(tile: dict, bbox: tuple[float, float, float, float]) -> bool:
    west, south, east, north = bbox
    return tile["west"] < east and tile["east"] > west and tile["south"] < north and tile["north"] > south


def parse_tile_list(text: str, resolution: str) -> list[dict]:
    found = {}
    for line in text.splitlines():
        tile = parse_tile_name(line, resolution)
        if tile:
            found[tile["name"]] = tile
    return sorted(found.values(), key=lambda item: (item["south"], item["west"], item["name"]))


def validate_bbox(values: Iterable[float]) -> tuple[float, float, float, float]:
    west, south, east, north = tuple(values)
    if not (-180 <= west <= 180 and -180 <= east <= 180 and west != east
            and -90 <= south < north <= 90):
        raise ValueError("bbox must be valid W,S,E,N coordinates; west may exceed east only across the antimeridian")
    return west, south, east, north


def split_antimeridian_bbox(
    bbox: tuple[float, float, float, float],
) -> tuple[tuple[float, float, float, float], ...]:
    """Split an antimeridian-crossing bbox into ordinary west-to-east boxes."""
    west, south, east, north = bbox
    if west < east:
        return (bbox,)
    # Exact ±180° endpoints create an empty half; omit it so callers receive
    # only ordinary, non-zero-width boxes.
    return tuple(
        box for box in (
            (west, south, 180.0, north),
            (-180.0, south, east, north),
        )
        if box[0] < box[2]
    )


def fetch(url: str, destination: Path, max_bytes: int, retries: int = 3) -> tuple[int, str]:
    if retries < 1:
        raise ValueError("retries must be at least one")
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(destination.suffix + ".part")
    retryable_http = {408, 429, 500, 502, 503, 504}
    try:
        for attempt in range(retries):
            digest = hashlib.sha256()
            size = 0
            request = urllib.request.Request(url, headers={"User-Agent": "OfflineRoadTracker/1.0"})
            try:
                with urllib.request.urlopen(request, timeout=90) as response, temporary.open("wb") as out:
                    if response.status != 200:
                        raise RuntimeError(f"HTTP {response.status} for {url}")
                    content_length = response.headers.get("Content-Length")
                    expected_size = int(content_length) if content_length is not None else None
                    while True:
                        chunk = response.read(1024 * 1024)
                        if not chunk:
                            break
                        size += len(chunk)
                        if size > max_bytes:
                            raise ValueError(f"source tile exceeds {max_bytes} byte limit")
                        digest.update(chunk)
                        out.write(chunk)
                if expected_size is not None and size != expected_size:
                    raise ConnectionError(
                        f"incomplete download for {url}: expected {expected_size} bytes, received {size}"
                    )
                with temporary.open("rb") as source:
                    header = source.read(4)
                if header not in (b"II*\x00", b"MM\x00*"):
                    raise ValueError(f"download is not a TIFF/COG: {url}")
                temporary.replace(destination)
                return size, digest.hexdigest()
            except urllib.error.HTTPError as error:
                if error.code not in retryable_http or attempt + 1 >= retries:
                    raise
            except (urllib.error.URLError, http.client.IncompleteRead, OSError, TimeoutError, ConnectionError):
                if attempt + 1 >= retries:
                    raise
            finally:
                temporary.unlink(missing_ok=True)
            time.sleep(min(2 ** attempt, 8))
    finally:
        temporary.unlink(missing_ok=True)
    raise RuntimeError(f"download failed after {retries} attempts: {url}")


def write_manifest(path: Path, manifest: dict) -> None:
    """Publish a complete manifest atomically, preserving any previous valid file."""
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_name(path.name + ".part")
    payload = (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    try:
        with temporary.open("wb") as output:
            output.write(payload)
            output.flush()
            import os
            os.fsync(output.fileno())
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def build(args: argparse.Namespace) -> dict:
    resolution = "10" if args.resolution == "glo30" else "30"
    base, _ = BASES[args.resolution]
    bbox = validate_bbox(args.bbox)
    if args.max_tiles < 1:
        raise ValueError("max_tiles must be at least one")
    if args.max_tile_bytes < 1024:
        raise ValueError("max_tile_bytes must be at least 1024")
    with urllib.request.urlopen(base + "/tileList.txt", timeout=60) as response:
        listing = response.read(32 * 1024 * 1024 + 1)
    if len(listing) > 32 * 1024 * 1024:
        raise ValueError("Copernicus tile index exceeds the 32 MiB safety limit")
    available = parse_tile_list(listing.decode("utf-8-sig"), resolution)
    requested_boxes = split_antimeridian_bbox(bbox)
    selected = [
        tile for tile in available
        if any(intersects(tile, box) for box in requested_boxes)
    ]
    if not selected:
        raise ValueError("No published Copernicus DEM tiles intersect the requested bbox")
    if len(selected) > args.max_tiles:
        raise ValueError(f"bbox selects {len(selected)} tiles; max_tiles is {args.max_tiles}")
    out = Path(args.output).resolve()
    out.mkdir(parents=True, exist_ok=True)
    records = []
    for tile in selected:
        name = tile["name"]
        url = f"{base}/{name}/{name}.tif"
        path = out / f"{name}.tif"
        size, digest = fetch(url, path, args.max_tile_bytes)
        records.append({
            **tile, "file": path.name, "url": url, "bytes": size, "sha256": digest
        })
    manifest = {
        "schemaVersion": 1,
        "dataset": "Copernicus DEM " + args.resolution.upper(),
        "datasetRelease": "Copernicus DEM 2021 public AWS distribution",
        "layerType": "terrain-source-ingest",
        "requestedBboxWsen": list(bbox),
        "requestedBboxesWsen": [list(box) for box in requested_boxes],
        "coverageAssessment": "source_tiles_intersecting_bbox_only",
        "countryBoundaryApplied": False,
        "nativeResolutionMetres": 30 if args.resolution == "glo30" else 90,
        "elevationModelType": "DSM",
        "verticalUnits": "metres",
        "sourceIndexUrl": base + "/tileList.txt",
        "sourceReleaseAccessedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        "license": "Copernicus DEM GLO-30 Public terms" if args.resolution == "glo30" else "Copernicus DEM GLO-90 terms",
        "licenseUrl": "https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM",
        "attribution": ATTRIBUTION,
        "tileCount": len(records),
        "tiles": records,
        "processingNote": "Original COG elevation samples retained. Apply an authoritative country polygon before publishing country packages; never infer land coverage from the bbox."
    }
    write_manifest(out / "source-manifest.json", manifest)
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--resolution", choices=sorted(BASES), default="glo30")
    parser.add_argument("--bbox", nargs=4, type=float, required=True, metavar=("WEST", "SOUTH", "EAST", "NORTH"))
    parser.add_argument("--output", required=True)
    parser.add_argument("--max-tiles", type=int, default=64)
    parser.add_argument("--max-tile-bytes", type=int, default=512 * 1024 * 1024)
    args = parser.parse_args()
    if args.max_tiles < 1 or args.max_tile_bytes < 1024:
        parser.error("safety limits must be positive")
    result = build(args)
    print(json.dumps({"tileCount": result["tileCount"], "resolutionMetres": result["nativeResolutionMetres"], "manifest": str(Path(args.output) / "source-manifest.json")}, ensure_ascii=False))


if __name__ == "__main__":
    main()
