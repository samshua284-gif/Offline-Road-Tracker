#!/usr/bin/env python3
"""Measure Sentinel-2 scene-footprint coverage against the authoritative Oman ADM0 polygon."""
from __future__ import annotations
import argparse, datetime as dt, json, sys, urllib.request
from pathlib import Path
from urllib.parse import urlparse

BOUNDARY_API = "https://www.geoboundaries.org/api/current/gbOpen/OMN/ADM0/"
USER_AGENT = "OfflineRoadTracker-SatelliteCoverage/1.0"

def fetch_json(url: str, hosts: set[str]) -> dict:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in hosts:
        raise ValueError("Untrusted boundary URL")
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=90) as response:
        raw = response.read(128 * 1024 * 1024 + 1)
    if len(raw) > 128 * 1024 * 1024:
        raise ValueError("Boundary document exceeds 128 MiB")
    value = json.loads(raw.decode("utf-8"))
    if not isinstance(value, dict):
        raise ValueError("Boundary response is not a JSON object")
    return value

def load_boundary(get_json=fetch_json):
    metadata = get_json(BOUNDARY_API, {"www.geoboundaries.org"})
    url = metadata.get("gjDownloadURL")
    if not isinstance(url, str):
        raise ValueError("geoBoundaries did not provide a GeoJSON URL")
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in {"github.com", "raw.githubusercontent.com", "www.geoboundaries.org"}:
        raise ValueError("Untrusted geoBoundaries GeoJSON URL")
    document = get_json(url, {parsed.hostname})
    from shapely.geometry import shape
    matches = []
    for feature in document.get("features", []):
        props = feature.get("properties") or {}
        codes = {str(props.get(k, "")).strip().upper() for k in ("shapeISO", "ISO_A3", "ISO3", "boundaryISO", "iso_a3")}
        if "OMN" in codes and feature.get("geometry"):
            matches.append(shape(feature["geometry"]))
    if len(matches) != 1:
        raise ValueError(f"Expected one authoritative Oman ADM0 geometry, found {len(matches)}")
    return matches[0], str(metadata.get("boundaryID") or metadata.get("buildDate") or "current")

def assess(report: dict, boundary, boundary_release: str) -> dict:
    from shapely.geometry import shape
    from shapely.ops import transform, unary_union
    from pyproj import Transformer
    satellites = report.get("satelliteSources")
    if not isinstance(satellites, list) or len(satellites) != 1:
        raise ValueError("Audit must contain exactly one Sentinel-2 source result")
    source = satellites[0]
    if not source.get("paginationComplete") or source.get("nextPageAvailable"):
        raise ValueError("Cannot assess national coverage from a truncated STAC search")
    scenes = source.get("selectedScenes") or []
    footprints = []
    missing = []
    for scene in scenes:
        geometry = scene.get("geometry")
        if not isinstance(geometry, dict):
            missing.append(scene.get("itemId"))
            continue
        footprint = shape(geometry)
        if not footprint.is_valid:
            footprint = footprint.buffer(0)
        if footprint.is_empty:
            missing.append(scene.get("itemId"))
            continue
        clipped = footprint.intersection(boundary)
        if not clipped.is_empty and clipped.area > 0:
            footprints.append(clipped)
    if not footprints:
        raise ValueError("No selected Sentinel-2 scene footprint intersects Oman ADM0")
    transformer = Transformer.from_crs("EPSG:4326", "EPSG:6933", always_xy=True).transform
    project = lambda geom: transform(transformer, geom)
    country_area = project(boundary).area
    covered = project(unary_union(footprints)).area
    percent = max(0.0, min(100.0, covered / country_area * 100.0))
    return {
        "schemaVersion": 1,
        "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
        "region": "OM",
        "boundarySource": BOUNDARY_API,
        "boundaryRelease": boundary_release,
        "stacPaginationComplete": True,
        "itemsScanned": source.get("itemsScanned"),
        "pagesScanned": source.get("pagesScanned"),
        "selectedSceneCount": len(scenes),
        "intersectingSceneFootprintCount": len(footprints),
        "scenesMissingGeometry": missing,
        "coveredAreaPercent": round(percent, 4),
        "uncoveredAreaPercent": round(max(0.0, 100.0 - percent), 4),
        "coverageMethod": "Union of selected Sentinel-2 STAC item geometries intersected with geoBoundaries Oman ADM0; area measured in EPSG:6933 equal-area projection.",
        "coverageStatus": "footprint_assessment_only",
        "limitations": [
            "Footprint coverage does not measure cloud-free pixel coverage, image quality, seam consistency, or raster mosaic completeness.",
            "The result is not a published satellite map and must not be presented as one.",
            "A cloud-masked pixel mosaic and post-build visual/metadata validation are still required."
        ]
    }

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--audit", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    try:
        report = json.loads(Path(args.audit).read_text(encoding="utf-8"))
        boundary, release = load_boundary()
        result = assess(report, boundary, release)
        output = Path(args.output)
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\\n", encoding="utf-8")
        print(f"Sentinel-2 scene footprint coverage intersects {result['coveredAreaPercent']:.4f}% of Oman ADM0")
        return 0
    except Exception as exc:
        print(f"Satellite footprint assessment failed: {exc}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
