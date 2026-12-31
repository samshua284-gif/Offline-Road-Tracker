# Native-resolution satellite pack (10 m, zoom 14, JPEG) for merged download (1.27.0).
#!/usr/bin/env python3
"""Build a cloud-screened, Oman-clipped Sentinel-2 true-colour raster PMTiles package.

The mosaic is built as independent horizontal strips in parallel.  A
finished strip is cached beside the output with a content key, so a
rerun in the same workspace resumes from finished strips instead of
re-reading every Sentinel-2 scene.  Publication remains gated on at
least 99% real clear pixels inside Oman.
"""
from __future__ import annotations

import argparse
import concurrent.futures
import datetime as dt
import hashlib
import json
import math
import os
import shutil
import signal
import sqlite3
import subprocess
import sys
import time
import traceback
import urllib.request
import zipfile
from pathlib import Path
from urllib.parse import urlparse

import numpy as np
import rasterio
from rasterio.enums import Resampling
from rasterio.features import geometry_mask
from rasterio.transform import from_origin
from rasterio.vrt import WarpedVRT
from rasterio.windows import Window, transform as window_transform
from shapely import from_wkb, to_wkb
from shapely.geometry import box, mapping, shape
from shapely.ops import transform as transform_geometry
from pyproj import Transformer

RESOLUTION_METRES = 10
BLOCK_SIZE = 2048
STRIP_HEIGHT = 4096
MIN_TILE_ZOOM = 5
MAX_TILE_ZOOM = 14
MAX_OUTPUT_PIXELS = 12_000_000_000
MAX_PACKAGE_BYTES = 1280 * 1024 * 1024
# Cloud-free gate (Hilal 2026-12-29): refuse publication unless at
# least 99% of Oman pixels are real clear acquisitions.  The workflow
# still passes 90; required_clear_coverage() enforces this floor.
# Trigger priority: satellite publishes first in the shared
# oman-offline-data-release concurrency group; hybrid follows via
# workflow_run on satellite success and the country bundle follows
# hybrid. Pushes touching only this file therefore start the chain
# in order without road/terrain runs competing for the group and
# cancelling the pending satellite/hybrid runs.
DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT = 99.0
# SCL 7 (unclassified) is real ground in arid Oman, not cloud; the
# spectral screen still guards bright cloud the SCL missed.
CLOUD_CLASSES = {0, 1, 3, 8, 9, 10, 11}
CLOUD_CLASS_LUT = np.zeros(256, dtype=bool)
CLOUD_CLASS_LUT[sorted(CLOUD_CLASSES)] = True
ALLOWED_ASSET_HOSTS = {
    "e84-earth-search-sentinel-data.s3.us-west-2.amazonaws.com",
    "sentinel-cogs.s3.us-west-2.amazonaws.com",
}
ATTRIBUTION = "Contains modified Copernicus Sentinel data"
# Highlight rolloff as a lookup table: identical curve to the former
# float32 curve, rounded to the nearest byte (255->191, 200->169,
# 128->120, 1->1), without allocating a float array for every block.
# Truncation instead of rounding would crush shadow value 1 to 0.
_TONE = np.arange(256, dtype=np.float32)
TONE_LUT = np.clip(
    np.rint(_TONE * (1.0 - 0.25 * (_TONE / 255.0) ** 2)), 0, 255
).astype(np.uint8)
STRIP_CACHE_VERSION = 8  # v8: supplemental alternates + third candidate slot; two-scene core verification unchanged
# Run #37 (.7) verified-clear was 98.9804%, 0.0196 points under the
# 99% gate.  The audit selection stops at eight alternates per MGRS
# tile once footprints cover the tile, so cloudy strips ran out of
# real acquisitions.  Supplemental scenes below add footprint-diverse
# alternates the audit did not select (three-year window, cloud up to
# 70%), appended after the primary scenes and opened lazily only for
# blocks still unresolved, so they cost reads only where needed.
SUPPLEMENTAL_STAC_URL = "https://earth-search.aws.element84.com/v1/search"
SUPPLEMENTAL_LOOKBACK_DAYS = 1095
SUPPLEMENTAL_MAX_CLOUD_PERCENT = 70.0
SUPPLEMENTAL_PER_TILE = 16
SUPPLEMENTAL_POOL_PER_TILE = 40
SUPPLEMENTAL_TOTAL_CAP = 900
SUPPLEMENTAL_MAX_PAGES = 80
CANDIDATE_SLOTS = 3


def required_clear_coverage(requested: float) -> float:
    """The 99% cloud-free floor always wins over a lower request."""
    return max(float(requested), DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT)


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _remove_path(path: Path) -> None:
    """Free one finished intermediate; missing paths are already free."""
    if path.is_dir() and not path.is_symlink():
        shutil.rmtree(path, ignore_errors=True)
    else:
        path.unlink(missing_ok=True)


def _free_intermediates(*paths: Path) -> None:
    for path in paths:
        _remove_path(path)


def _require_free_space(directory: Path, needed_bytes: int, label: str) -> None:
    free = shutil.disk_usage(directory).free
    print(f"Disk free before {label}: {free} bytes; needed {needed_bytes}", flush=True)
    if free < needed_bytes:
        raise OSError(
            f"Not enough disk space for {label}: {free} free, "
            f"{needed_bytes} needed after freeing intermediates")


def write_rgba_block(dst, rgb: np.ndarray, alpha: np.ndarray, window: Window) -> None:
    if rgb.ndim != 3 or rgb.shape[0] != 3:
        raise ValueError("RGB block must have exactly three bands")
    if alpha.shape != rgb.shape[1:]:
        raise ValueError("Alpha block dimensions must match RGB")
    dst.write(rgb, indexes=(1, 2, 3), window=window)
    dst.write(alpha, indexes=4, window=window)


def dilate_mask(mask: np.ndarray, radius: int = 2) -> np.ndarray:
    """Grow a boolean mask by radius pixels (cloud-edge safety).

    Separable shift-OR dilation: exactly the Chebyshev dilation the
    former radius-times 8-neighbour iteration produced (verified
    identical), at roughly half the array passes.  Radius 5 dilation
    runs on every scene read, so this is a large share of mosaic CPU.
    """
    if radius <= 0:
        return mask
    padded = np.pad(mask, ((0, 0), (radius, radius)),
                    mode="constant", constant_values=False)
    grown = np.zeros_like(mask)
    for dx in range(2 * radius + 1):
        grown |= padded[:, dx:dx + mask.shape[1]]
    padded = np.pad(grown, ((radius, radius), (0, 0)),
                    mode="constant", constant_values=False)
    result = np.zeros_like(mask)
    for dy in range(2 * radius + 1):
        result |= padded[dy:dy + mask.shape[0], :]
    return result


def spectral_cloud(values: np.ndarray) -> np.ndarray:
    """Conservative bright low-chroma blue-leaning cloud screen."""
    red = values[0].astype(np.int16)
    green = values[1].astype(np.int16)
    blue = values[2].astype(np.int16)
    brightest = np.maximum(np.maximum(red, green), blue)
    darkest = np.minimum(np.minimum(red, green), blue)
    # Thresholds aligned with the clear-area cloud scan measured on
    # Hilal's field screenshot (cloud blue/red about 0.90 and bright;
    # desert sand blue/red about 0.74 and darker).  The former
    # darkest>=150 screen let cloud edges and haze through, and the
    # old second pass then filled them back in (field screenshot
    # 2026-12-30: white cumulus and black shadows remained despite
    # 99.9410% reported coverage, which only counted filled pixels).
    return (
        (darkest >= 120)
        & ((brightest - darkest) <= 28)
        & (blue * 100 >= red * 84)
    )


def shadow_cloud(values: np.ndarray) -> np.ndarray:
    """Dark blue-leaning cloud-shadow screen SCL class 3 misses.

    Cloud shadow is lit by blue sky, so blue meets or beats red
    while every channel stays dark; dark desert rock and wadi
    shadow lean red instead and survive.
    """
    red = values[0].astype(np.int16)
    green = values[1].astype(np.int16)
    blue = values[2].astype(np.int16)
    brightest = np.maximum(np.maximum(red, green), blue)
    darkest = np.minimum(np.minimum(red, green), blue)
    return (
        (brightest <= 55)
        & ((brightest - darkest) <= 20)
        & (blue >= red)
    )


def validate_asset_url(value: str) -> str:
    parsed = urlparse(value)
    if parsed.scheme != "https" or parsed.hostname not in ALLOWED_ASSET_HOSTS or parsed.username or parsed.password:
        raise ValueError(f"Untrusted Sentinel-2 asset URL: {value}")
    return value


def validate_pmtiles(path: Path) -> dict:
    with path.open("rb") as stream:
        header = stream.read(127)
    if len(header) != 127 or header[:7] != b"PMTiles" or header[7] != 3:
        raise ValueError("Satellite output is not a PMTiles v3 archive")
    tile_count = int.from_bytes(header[72:80], "little")
    if header[99] != 3 or tile_count < 1:
        raise ValueError("Satellite PMTiles must contain JPEG raster tiles")
    if not (header[100] <= header[101] <= 22):
        raise ValueError("Satellite PMTiles zoom range is invalid")
    if header[100] != MIN_TILE_ZOOM or header[101] != MAX_TILE_ZOOM:
        raise ValueError(
            f"Satellite PMTiles must include zooms {MIN_TILE_ZOOM}-{MAX_TILE_ZOOM}; "
            f"found {header[100]}-{header[101]}"
        )
    return {"tileType": header[99], "minZoom": header[100],
            "maxZoom": header[101], "tileCount": tile_count}


def prepare_scenes(audit: dict):
    sources = audit.get("satelliteSources")
    if not isinstance(sources, list) or len(sources) != 1:
        raise ValueError("Audit must contain exactly one Sentinel-2 source")
    source = sources[0]
    if not source.get("paginationComplete") or source.get("nextPageAvailable"):
        raise ValueError("Refusing to build from a truncated Sentinel-2 search")
    selected = source.get("selectedScenes")
    if not isinstance(selected, list) or not selected:
        raise ValueError("Audit contains no selected Sentinel-2 scenes")
    scenes = []
    for item in selected:
        assets = item.get("assets") or {}
        if not all(key in assets for key in ("visual", "scl")):
            continue
        geometry = item.get("geometry")
        if not isinstance(geometry, dict):
            continue
        footprint = shape(geometry)
        if not footprint.is_valid:
            footprint = footprint.buffer(0)
        if footprint.is_empty:
            continue
        scenes.append({
            "itemId": str(item.get("itemId") or ""),
            "datetime": str(item.get("datetime") or ""),
            "footprint": footprint,
            "visualUrl": validate_asset_url(str(assets["visual"]["href"])),
            "sclUrl": validate_asset_url(str(assets["scl"]["href"])),
            "cloudCoverPercent": float(item.get("cloudCoverPercent", 100)),
            "mgrsTile": str(item.get("mgrsTile") or ""),
        })
    if not scenes:
        raise ValueError("No selected scenes have valid visual and SCL assets")
    scenes.sort(key=lambda s: s["datetime"], reverse=True)
    scenes.sort(key=lambda s: s["cloudCoverPercent"])
    return scenes


def _stac_post(body: dict) -> dict:
    request = urllib.request.Request(
        SUPPLEMENTAL_STAC_URL,
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.load(response)


def fetch_supplemental_scenes(primary: list, now=None, post=None) -> list:
    """Extra real alternates the audit selection did not keep.

    Sorted clearest-first over a three-year window with cloud up to
    70%, pooled per MGRS tile, then chosen greedily for marginal
    footprint area weighted by clarity.  Primary scenes are excluded
    by item id.  These scenes are appended after the primary set and
    opened lazily, so they are read only for blocks the primary set
    left unresolved.  A fetch failure warns and returns nothing; the
    99% gate still decides publication on whatever was built.
    """
    post = post or _stac_post
    current = now or dt.datetime.now(dt.timezone.utc)
    start = current - dt.timedelta(days=SUPPLEMENTAL_LOOKBACK_DAYS)
    known_ids = {scene["itemId"] for scene in primary if scene["itemId"]}
    tiles = {scene.get("mgrsTile") for scene in primary if scene.get("mgrsTile")}
    body = {
        "collections": ["sentinel-2-c1-l2a"],
        "bbox": [51.8, 16.6, 60.0, 26.5],
        "datetime": (f"{start.strftime('%Y-%m-%dT%H:%M:%SZ')}/"
                     f"{current.strftime('%Y-%m-%dT%H:%M:%SZ')}"),
        "limit": 100,
        "query": {"eo:cloud_cover": {"lte": SUPPLEMENTAL_MAX_CLOUD_PERCENT}},
        "sortby": [{"field": "properties.eo:cloud_cover",
                    "direction": "asc"}],
    }
    pool: dict[str, list] = {}
    try:
        for _page in range(SUPPLEMENTAL_MAX_PAGES):
            document = post(body)
            for feature in document.get("features") or []:
                item_id = str(feature.get("id") or "")
                if not item_id or item_id in known_ids:
                    continue
                props = feature.get("properties") or {}
                tile = str(props.get("grid:code") or "").removeprefix("MGRS-")
                if tiles and tile not in tiles:
                    continue
                if len(pool.get(tile, [])) >= SUPPLEMENTAL_POOL_PER_TILE:
                    continue
                assets = feature.get("assets") or {}
                if not all(k in assets for k in ("visual", "scl")):
                    continue
                geometry = feature.get("geometry")
                if not isinstance(geometry, dict):
                    continue
                try:
                    footprint = shape(geometry)
                    if not footprint.is_valid:
                        footprint = footprint.buffer(0)
                    if footprint.is_empty:
                        continue
                    visual_url = validate_asset_url(
                        str(assets["visual"]["href"]))
                    scl_url = validate_asset_url(str(assets["scl"]["href"]))
                    cloud = float(props.get("eo:cloud_cover", 100.0))
                except Exception:
                    continue
                if cloud > SUPPLEMENTAL_MAX_CLOUD_PERCENT:
                    continue
                known_ids.add(item_id)
                pool.setdefault(tile, []).append({
                    "itemId": item_id,
                    "datetime": str(props.get("datetime") or ""),
                    "footprint": footprint,
                    "visualUrl": visual_url,
                    "sclUrl": scl_url,
                    "cloudCoverPercent": cloud,
                    "mgrsTile": tile,
                })
            if tiles and all(
                    len(pool.get(tile, [])) >= SUPPLEMENTAL_POOL_PER_TILE
                    for tile in tiles):
                break
            next_links = [link for link in document.get("links") or []
                          if link.get("rel") == "next" and link.get("body")]
            if not next_links:
                break
            body = next_links[0]["body"]
    except Exception as error:  # supplemental only; gate still decides
        print(f"Supplemental scene fetch failed ({error}); "
              "continuing with primary scenes only", flush=True)
        return []
    from shapely.ops import unary_union
    chosen = []
    for tile in sorted(pool):
        candidates = list(pool[tile])
        covered = None
        kept = 0
        while candidates and kept < SUPPLEMENTAL_PER_TILE:
            def score(candidate):
                gain = (candidate["footprint"].area if covered is None
                        else candidate["footprint"].difference(covered).area)
                return (gain * (1.0 - candidate["cloudCoverPercent"] / 100.0)
                        + candidate["footprint"].area * 0.01
                        * (1.0 - candidate["cloudCoverPercent"] / 100.0))
            best = max(candidates, key=lambda c: (
                score(c), -c["cloudCoverPercent"], c["datetime"]))
            candidates.remove(best)
            chosen.append(best)
            kept += 1
            covered = (best["footprint"] if covered is None
                       else unary_union([covered, best["footprint"]]))
    chosen.sort(key=lambda scene: scene["cloudCoverPercent"])
    chosen = chosen[:SUPPLEMENTAL_TOTAL_CAP]
    print(f"Supplemental alternates: {len(chosen)} scenes across "
          f"{len(pool)} MGRS tiles (three-year window, cloud "
          f"<={SUPPLEMENTAL_MAX_CLOUD_PERCENT:.0f}%)", flush=True)
    return chosen


def _strip_cache_key(task: dict) -> str:
    payload = {
        "version": STRIP_CACHE_VERSION,
        "row": task["row"], "height": task["stripHeight"],
        "width": task["width"], "gridHeight": task["gridHeight"],
        "west": task["west"], "north": task["north"],
        "boundary": task["boundaryWkb"],
        "scenes": [
            [s["itemId"], s["datetime"], s["visualUrl"], s["sclUrl"]]
            for s in task["scenes"]
        ],
    }
    return hashlib.sha256(
        json.dumps(payload, sort_keys=True).encode("utf-8")
    ).hexdigest()


def _cached_strip(task: dict, key: str):
    strip = Path(task["stripPath"])
    record_path = strip.with_suffix(".json")
    if not strip.is_file() or not record_path.is_file():
        return None
    try:
        record = json.loads(record_path.read_text(encoding="utf-8"))
        if record.get("key") != key:
            return None
        with rasterio.open(strip) as dataset:
            if (dataset.width != task["width"]
                    or dataset.height != task["stripHeight"]
                    or dataset.count != 4):
                return None
        return {
            "row": task["row"], "path": str(strip),
            "clearPixels": int(record["clearPixels"]),
            "boundaryPixels": int(record["boundaryPixels"]),
            "cached": True,
        }
    except Exception:
        return None


def _build_strip(task: dict) -> dict:
    """Build (or resume) one horizontal strip of the Oman mosaic."""
    key = _strip_cache_key(task)
    cached = _cached_strip(task, key)
    if cached is not None:
        return cached

    width = task["width"]
    strip_height = task["stripHeight"]
    row0 = task["row"]
    grid_transform = from_origin(
        task["west"], task["north"], RESOLUTION_METRES, RESOLUTION_METRES)
    strip_transform = from_origin(
        task["west"], task["north"] - row0 * RESOLUTION_METRES,
        RESOLUTION_METRES, RESOLUTION_METRES)
    boundary_3857 = from_wkb(bytes.fromhex(task["boundaryWkb"]))
    strip_bounds = rasterio.windows.bounds(
        Window(0, row0, width, strip_height), grid_transform)
    # Only scenes whose footprint bbox meets this strip are opened.
    candidates = [
        s for s in task["scenes"]
        if not (s["bounds"][2] < strip_bounds[0]
                or s["bounds"][0] > strip_bounds[2]
                or s["bounds"][3] < strip_bounds[1]
                or s["bounds"][1] > strip_bounds[3])
    ]
    strip = Path(task["stripPath"])
    strip.parent.mkdir(parents=True, exist_ok=True)
    temporary = strip.with_suffix(".tmp.tif")
    profile = {
        "driver": "GTiff", "width": width, "height": strip_height,
        "count": 4, "dtype": "uint8", "crs": "EPSG:3857",
        "transform": strip_transform, "nodata": None, "tiled": True,
        "blockxsize": 512, "blockysize": 512,
        # ZSTD level 1 is several times faster than DEFLATE on this
        # photographic mosaic; the strip is an intermediate only.
        "compress": "ZSTD", "zstd_level": 1, "predictor": 2,
        "BIGTIFF": "IF_SAFER", "NUM_THREADS": 1, "SPARSE_OK": "YES",
    }
    clear_pixels = 0
    boundary_pixels = 0
    opened = []
    try:
        with rasterio.Env(
            GDAL_DISABLE_READDIR_ON_OPEN="EMPTY_DIR",
            CPL_VSIL_CURL_ALLOWED_EXTENSIONS=".tif,.TIF",
            GDAL_HTTP_MULTIRANGE="YES",
            GDAL_HTTP_MULTIPLEX="YES",
            GDAL_HTTP_VERSION="2",
            VSI_CACHE="TRUE",
            CPL_VSIL_CURL_CACHE_SIZE=67108864,
            GDAL_CACHEMAX=128,
        ):
            # Lazy opening: supplemental alternates sit after the
            # primary scenes and must cost nothing for blocks the
            # primary set already resolved.  A scene's remote COGs
            # open only when a block still has unresolved pixels
            # inside its footprint.
            opened_by_id = {}

            def open_scene(scene):
                entry = opened_by_id.get(scene["itemId"])
                if entry is not None:
                    return entry
                visual = rasterio.open(scene["visualUrl"])
                scl = rasterio.open(scene["sclUrl"])
                if visual.count < 3 or scl.count != 1:
                    visual.close()
                    scl.close()
                    raise ValueError(
                        f"Unexpected Sentinel asset bands for {scene['itemId']}")
                visual_vrt = WarpedVRT(
                    visual, crs="EPSG:3857", transform=grid_transform,
                    width=width, height=task["gridHeight"],
                    resampling=Resampling.cubic,
                    src_nodata=0, nodata=0, num_threads=1,
                )
                scl_vrt = WarpedVRT(
                    scl, crs="EPSG:3857", transform=grid_transform,
                    width=width, height=task["gridHeight"],
                    resampling=Resampling.nearest,
                    src_nodata=0, nodata=0, num_threads=1,
                )
                entry = (scene, visual, scl, visual_vrt, scl_vrt)
                opened_by_id[scene["itemId"]] = entry
                opened.append(entry)
                return entry

            with rasterio.open(temporary, "w", **profile) as dst:
                dst.update_tags(
                    AREA_OR_POINT="Area",
                    CLOUD_MASK="Sentinel-2 L2A SCL classes 0,1,3,8,9,10,11 excluded, mask dilated 5px, plus spectral cloud and shadow screens dilated 3px, single-pass temporal consistency; footprint-diverse alternates per MGRS tile over two years",
                )
                for row in range(0, strip_height, BLOCK_SIZE):
                    for col in range(0, width, BLOCK_SIZE):
                        h = min(BLOCK_SIZE, strip_height - row)
                        w = min(BLOCK_SIZE, width - col)
                        grid_window = Window(col, row0 + row, w, h)
                        inside = geometry_mask(
                            [mapping(boundary_3857)], out_shape=(h, w),
                            transform=window_transform(
                                grid_window, grid_transform),
                            invert=True, all_touched=False,
                        )
                        boundary_pixels += int(inside.sum())
                        if not inside.any():
                            continue
                        rgb = np.zeros((3, h, w), dtype=np.uint8)
                        alpha = np.zeros((h, w), dtype=np.uint8)
                        remaining = inside.copy()
                        # Single-pass temporal consistency.  The v6
                        # second pass re-read every other scene for
                        # every scene (N^2 remote COG reads per block)
                        # and timed out at GitHub's 240 minutes with
                        # no coverage printed.  Here each scene is
                        # read at most once per block: spectrally
                        # clean SCL-clear pixels fill immediately;
                        # spectrally rejected SCL-clear pixels (bright
                        # salt flats, dark shadow-screened ground)
                        # become candidates, verified only when a
                        # later SCL-clear scene agrees in colour
                        # (diff <= 30 per channel).  Clouds and their
                        # shadows move between acquisitions, real
                        # ground does not.  Three candidate slots
                        # (cloud, shadow and stable ground can all
                        # be present at once; two slots let cloud
                        # and shadow evict the ground pair) plus
                        # latest-wins replacement of the last slot
                        # cover candidates arriving before the
                        # stable ground pair.  Unverified pixels stay
                        # transparent and never count as clear.
                        cand_rgb = [np.zeros((3, h, w), dtype=np.uint8)
                                    for _ in range(CANDIDATE_SLOTS)]
                        cand_set = [np.zeros((h, w), dtype=bool)
                                    for _ in range(CANDIDATE_SLOTS)]
                        cand_agree = [np.zeros((h, w), dtype=np.uint8)
                                      for _ in range(CANDIDATE_SLOTS)]
                        cand_core = [np.zeros((h, w), dtype=bool)
                                     for _ in range(CANDIDATE_SLOTS)]
                        block_bounds = rasterio.windows.bounds(
                            grid_window, grid_transform)
                        for scene in candidates:
                            unresolved = remaining.copy()
                            for slot in range(CANDIDATE_SLOTS):
                                unresolved &= ~(
                                    (cand_agree[slot] >= 2)
                                    | ((cand_agree[slot] >= 1)
                                       & ~cand_core[slot]))
                            if not unresolved.any():
                                break
                            fb = scene["bounds"]
                            if (fb[2] < block_bounds[0]
                                    or fb[0] > block_bounds[2]
                                    or fb[3] < block_bounds[1]
                                    or fb[1] > block_bounds[3]):
                                continue
                            _sc, _v, _s, visual_vrt, scl_vrt = \
                                open_scene(scene)
                            # Only read the bounding box of the pixels
                            # still unresolved (padded for dilation).
                            rows = np.flatnonzero(unresolved.any(axis=1))
                            cols = np.flatnonzero(unresolved.any(axis=0))
                            y0 = max(0, int(rows[0]) - 6)
                            y1 = min(h, int(rows[-1]) + 7)
                            x0 = max(0, int(cols[0]) - 6)
                            x1 = min(w, int(cols[-1]) + 7)
                            sub_window = Window(
                                col + x0, row0 + row + y0, x1 - x0, y1 - y0)
                            sub_remaining = remaining[y0:y1, x0:x1]
                            classes = scl_vrt.read(1, window=sub_window)
                            valid = ~dilate_mask(
                                CLOUD_CLASS_LUT[classes], radius=5)
                            valid &= sub_remaining
                            if not valid.any():
                                continue
                            values = visual_vrt.read(
                                (1, 2, 3), window=sub_window)
                            valid &= np.all(values > 0, axis=0)
                            if not valid.any():
                                continue
                            core = spectral_cloud(values) | shadow_cloud(values)
                            suspect = valid & dilate_mask(core, radius=3)
                            clean = valid & ~suspect
                            if clean.any():
                                rgb[:, y0:y1, x0:x1][:, clean] = TONE_LUT[
                                    values[:, clean]]
                                alpha[y0:y1, x0:x1][clean] = 255
                                remaining[y0:y1, x0:x1][clean] = False
                            suspect &= remaining[y0:y1, x0:x1]
                            if not suspect.any():
                                continue
                            diffs = []
                            for slot in range(CANDIDATE_SLOTS):
                                need = (
                                    suspect
                                    & cand_set[slot][y0:y1, x0:x1]
                                    & (cand_agree[slot][y0:y1, x0:x1] < 2))
                                if need.any():
                                    diff = np.max(np.abs(
                                        values.astype(np.int16)
                                        - cand_rgb[slot][:, y0:y1, x0:x1]
                                        .astype(np.int16)), axis=0)
                                    diffs.append(diff)
                                    agree_now = need & (diff <= 30)
                                    cand_agree[slot][y0:y1, x0:x1][
                                        agree_now] += 1
                                else:
                                    diffs.append(None)
                            # Store into the first empty slot, but
                            # only where this scene disagrees with
                            # every occupied slot (agreement was
                            # already counted above).  When all slots
                            # are occupied and none has any agreement
                            # yet, the last slot is replaced so stable
                            # ground eventually pairs with itself.
                            disagrees_all = suspect.copy()
                            for slot in range(CANDIDATE_SLOTS):
                                if diffs[slot] is not None:
                                    disagrees_all &= (
                                        ~cand_set[slot][y0:y1, x0:x1]
                                        | (diffs[slot] > 30))
                            stored = np.zeros_like(suspect)
                            for slot in range(CANDIDATE_SLOTS):
                                take = (disagrees_all & ~stored
                                        & ~cand_set[slot][y0:y1, x0:x1])
                                if take.any():
                                    cand_rgb[slot][:, y0:y1, x0:x1][
                                        :, take] = values[:, take]
                                    cand_set[slot][y0:y1, x0:x1][
                                        take] = True
                                    cand_core[slot][y0:y1, x0:x1][
                                        take] = core[take]
                                    cand_agree[slot][y0:y1, x0:x1][
                                        take] = 0
                                    stored |= take
                            last = CANDIDATE_SLOTS - 1
                            replace = disagrees_all & ~stored
                            for slot in range(CANDIDATE_SLOTS):
                                replace &= (
                                    cand_agree[slot][y0:y1, x0:x1] == 0)
                            if replace.any():
                                cand_rgb[last][:, y0:y1, x0:x1][
                                    :, replace] = values[:, replace]
                                cand_set[last][y0:y1, x0:x1][
                                    replace] = True
                                cand_core[last][y0:y1, x0:x1][
                                    replace] = core[replace]
                                cand_agree[last][y0:y1, x0:x1][
                                    replace] = 0
                        for slot in range(CANDIDATE_SLOTS):
                            # Cloud/shadow-core candidates (Hilal
                            # 2026-12-31: white cumulus and black
                            # shadows still in the .6 pack) need TWO
                            # agreeing later scenes: two cloudy
                            # acquisitions can agree in white, three
                            # rarely do; stable salt/rock ground
                            # agrees every time.  Dilation-ring-only
                            # suspects keep one agreement.
                            verified = remaining & (
                                (cand_agree[slot] >= 2)
                                | ((cand_agree[slot] >= 1)
                                   & ~cand_core[slot]))
                            if verified.any():
                                rgb[:, verified] = TONE_LUT[
                                    cand_rgb[slot][:, verified]]
                                alpha[verified] = 255
                                remaining[verified] = False
                        if remaining.any():
                            # JPEG tiles carry no alpha: unverified
                            # holes left at rgb=0 rendered as black
                            # patches indistinguishable from cloud
                            # shadow (Hilal 2026-12-31).  Flat-fill
                            # them with the block's verified-clear
                            # mean colour - no invented detail, and
                            # they still do not count as clear.
                            verified_mask = alpha > 0
                            if verified_mask.any():
                                mean = rgb[:, verified_mask].mean(axis=1)
                            else:
                                mean = np.array([150.0, 130.0, 105.0])
                            for channel in range(3):
                                rgb[channel][remaining] = int(
                                    round(float(mean[channel])))
                        clear_pixels += int((alpha > 0).sum())
                        write_rgba_block(
                            dst, rgb, alpha, Window(col, row, w, h))
    finally:
        for _scene, visual, scl, visual_vrt, scl_vrt in opened:
            visual_vrt.close()
            scl_vrt.close()
            visual.close()
            scl.close()
    temporary.replace(strip)
    record = {
        "key": key, "clearPixels": clear_pixels,
        "boundaryPixels": boundary_pixels,
    }
    record_path = strip.with_suffix(".json")
    record_tmp = record_path.with_suffix(".json.tmp")
    record_tmp.write_text(json.dumps(record), encoding="utf-8")
    record_tmp.replace(record_path)
    return {
        "row": row0, "path": str(strip),
        "clearPixels": clear_pixels,
        "boundaryPixels": boundary_pixels, "cached": False,
    }


def _translate_to_mbtiles(mosaic_vrt: Path, mbtiles: Path) -> None:
    """Write the tile pyramid with bounded memory, retrying safest.

    Pass 2 (tile writing) died at 24% with no explicit error under
    unbounded GDAL threads and a 1 GiB GDAL cache: the signature
    of the runner killing the process (OOM) rather than GDAL
    reporting a data error.  Bound threads/cache first, and if the
    process still dies, delete the partial MBTiles and retry once
    single-threaded with a small cache.  The strips stay untouched,
    so the retry never rebuilds the cloud-free mosaic and coverage
    is unchanged.  A final failure names the exit signal, the last
    progress line, free disk and the partial file size instead of
    surfacing as a bare non-zero exit.
    """
    attempts = ((2, 256), (1, 128))
    last_error = None
    for attempt, (threads, cache_mb) in enumerate(attempts, start=1):
        _free_intermediates(mbtiles)
        for sidecar in mbtiles.parent.glob(mbtiles.name + "-*"):
            _remove_path(sidecar)
        env = dict(
            os.environ,
            GDAL_CACHEMAX=str(cache_mb),
            GDAL_NUM_THREADS=str(threads),
            GDAL_DISABLE_READDIR_ON_OPEN="EMPTY_DIR",
            VSI_CACHE="FALSE",
        )
        free = shutil.disk_usage(mbtiles.parent).free
        print(
            f"Tile writing attempt {attempt}: threads={threads} "
            f"cache={cache_mb}MiB freeDisk={free} bytes",
            flush=True,
        )
        process = subprocess.Popen(
            [
                "gdal_translate", "-of", "MBTILES",
                "-co", "TILE_FORMAT=JPEG", "-co", "QUALITY=85",
                "-co", f"MINZOOM={MIN_TILE_ZOOM}",
                "-co", f"MAXZOOM={MAX_TILE_ZOOM}",
                "-co", "RESAMPLING=AVERAGE",
                str(mosaic_vrt), str(mbtiles),
            ],
            env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, errors="replace",
        )
        tail = []
        assert process.stdout is not None
        for line in process.stdout:
            print(line, end="", flush=True)
            tail.append(line.rstrip())
            del tail[:-5]
        return_code = process.wait()
        if return_code == 0 and mbtiles.is_file() and mbtiles.stat().st_size > 0:
            return
        if return_code < 0:
            try:
                reason = f"killed by signal {signal.Signals(-return_code).name}"
            except ValueError:
                reason = f"killed by signal {-return_code}"
        else:
            reason = f"exit code {return_code}"
        partial = mbtiles.stat().st_size if mbtiles.exists() else 0
        free = shutil.disk_usage(mbtiles.parent).free
        last_error = RuntimeError(
            f"gdal_translate tile writing failed ({reason}) on attempt "
            f"{attempt}; partial MBTiles {partial} bytes; free disk "
            f"{free} bytes; last output: {' | '.join(tail) or 'none'}"
        )
        print(str(last_error), file=sys.stderr, flush=True)
    raise last_error


def _parent_tile(zoom: int, column: int, tms_row: int) -> tuple[int, int, int]:
    """Parent of an MBTiles (TMS row) tile as (zoom, column, TMS row)."""
    xyz_row = (1 << zoom) - 1 - tms_row
    parent_zoom = zoom - 1
    return parent_zoom, column // 2, (1 << parent_zoom) - 1 - (xyz_row // 2)


def _child_tiles(zoom: int, column: int, tms_row: int):
    """Children of an MBTiles tile as (zoom, column, TMS row, dx, dy)."""
    xyz_row = (1 << zoom) - 1 - tms_row
    children = []
    for dy in (0, 1):
        for dx in (0, 1):
            child_xyz_row = xyz_row * 2 + dy
            children.append((zoom + 1, column * 2 + dx,
                             (1 << (zoom + 1)) - 1 - child_xyz_row, dx, dy))
    return children


def _decode_jpeg_tile(data: bytes) -> np.ndarray:
    from rasterio.io import MemoryFile
    with MemoryFile(data) as memory:
        with memory.open() as dataset:
            return dataset.read().astype(np.uint8)


def _encode_jpeg_tile(array: np.ndarray) -> bytes:
    from rasterio.io import MemoryFile
    profile = {"driver": "JPEG", "height": array.shape[1],
               "width": array.shape[2], "count": array.shape[0],
               "dtype": "uint8", "quality": 85}
    with MemoryFile() as memory:
        with memory.open(**profile) as dataset:
            dataset.write(array)
        return memory.read()


def mbtiles_zooms(mbtiles: Path) -> list[int]:
    connection = sqlite3.connect(mbtiles)
    try:
        return [row[0] for row in connection.execute(
            "SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level")]
    finally:
        connection.close()


def fill_low_zoom_tiles(mbtiles: Path, min_zoom: int = MIN_TILE_ZOOM) -> list[int]:
    """Synthesise zooms below where gdaladdo stops, down to min_zoom.

    Proven in CI for Oman (terrain pack): gdaladdo overviews stop at
    zoom 7, so zooms 6 and 5 must be built level by level from the
    existing tiles.  Averaging is correct for true-colour imagery.
    Returns the sorted zoom levels present after filling.
    """
    connection = sqlite3.connect(mbtiles)
    try:
        zooms = [row[0] for row in connection.execute(
            "SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level")]
        if not zooms:
            raise ValueError("Satellite MBTiles contains no tiles")
        if min(zooms) > min_zoom + 2:
            raise ValueError(
                f"Satellite overview pyramid stopped at zoom {min(zooms)}; "
                f"refusing to synthesise down to {min_zoom} from there")
        for zoom in range(min(zooms) - 1, min_zoom - 1, -1):
            child_rows = connection.execute(
                "SELECT tile_column, tile_row, tile_data FROM tiles"
                " WHERE zoom_level = ?", (zoom + 1,)).fetchall()
            parents = {_parent_tile(zoom + 1, column, row)
                       for column, row, _ in child_rows}
            by_coord = {(column, row): data
                        for column, row, data in child_rows}
            for _, parent_column, parent_row in sorted(parents):
                canvas = np.zeros((3, 512, 512), dtype=np.uint8)
                for _z, child_column, child_row, dx, dy in _child_tiles(
                        zoom, parent_column, parent_row):
                    data = by_coord.get((child_column, child_row))
                    if data is None:
                        continue
                    tile = _decode_jpeg_tile(data)[:3, :256, :256]
                    canvas[:, dy * 256:dy * 256 + tile.shape[1],
                           dx * 256:dx * 256 + tile.shape[2]] = tile
                small = np.rint(canvas.reshape(3, 256, 2, 256, 2)
                                .mean(axis=(2, 4))).astype(np.uint8)
                connection.execute(
                    "INSERT OR REPLACE INTO tiles"
                    " (zoom_level, tile_column, tile_row, tile_data)"
                    " VALUES (?, ?, ?, ?)",
                    (zoom, parent_column, parent_row,
                     _encode_jpeg_tile(small)))
        zooms = [row[0] for row in connection.execute(
            "SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level")]
        for name, value in (("minzoom", str(min(zooms))),
                            ("maxzoom", str(max(zooms)))):
            connection.execute(
                "INSERT OR REPLACE INTO metadata (name, value)"
                " VALUES (?, ?)", (name, value))
        connection.commit()
        return zooms
    finally:
        connection.close()


def _build_overviews(mbtiles: Path) -> list[int]:
    """Build the zoom 5..13 overview pyramid on the zoom-14 MBTiles.

    gdal_translate MBTILES writes only the base zoom (MINZOOM/MAXZOOM
    are metadata, not a pyramid): run #31 proved it, publishing
    clear coverage 99.9410% then failing validation with PMTiles
    zooms 14-14.  The pyramid must be built explicitly with
    gdaladdo, bounded like tile writing, and any low zooms gdaladdo
    refuses (it stops at zoom 7 for Oman) are synthesised level by
    level.  The exact 5-14 set is a hard gate before conversion.
    """
    factors = [str(2 ** level)
               for level in range(1, MAX_TILE_ZOOM - MIN_TILE_ZOOM + 1)]
    attempts = ((2, 256), (1, 128))
    last_error = None
    for attempt, (threads, cache_mb) in enumerate(attempts, start=1):
        env = dict(
            os.environ,
            GDAL_CACHEMAX=str(cache_mb),
            GDAL_NUM_THREADS=str(threads),
            GDAL_DISABLE_READDIR_ON_OPEN="EMPTY_DIR",
            VSI_CACHE="FALSE",
        )
        print(
            f"Overview building attempt {attempt}: threads={threads} "
            f"cache={cache_mb}MiB factors={' '.join(factors)}",
            flush=True,
        )
        process = subprocess.Popen(
            ["gdaladdo", "-r", "average", str(mbtiles), *factors],
            env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, errors="replace",
        )
        tail = []
        assert process.stdout is not None
        for line in process.stdout:
            print(line, end="", flush=True)
            tail.append(line.rstrip())
            del tail[:-5]
        return_code = process.wait()
        if return_code == 0:
            break
        if return_code < 0:
            try:
                reason = f"killed by signal {signal.Signals(-return_code).name}"
            except ValueError:
                reason = f"killed by signal {-return_code}"
        else:
            reason = f"exit code {return_code}"
        free = shutil.disk_usage(mbtiles.parent).free
        last_error = RuntimeError(
            f"gdaladdo overview building failed ({reason}) on attempt "
            f"{attempt}; free disk {free} bytes; "
            f"last output: {' | '.join(tail) or 'none'}"
        )
        print(str(last_error), file=sys.stderr, flush=True)
    else:
        raise last_error
    zooms = fill_low_zoom_tiles(mbtiles, MIN_TILE_ZOOM)
    expected = list(range(MIN_TILE_ZOOM, MAX_TILE_ZOOM + 1))
    if zooms != expected:
        raise ValueError(
            f"Satellite zoom pyramid must be exactly "
            f"{MIN_TILE_ZOOM}-{MAX_TILE_ZOOM}; found {zooms}")
    print(f"Satellite zoom pyramid complete: {zooms}", flush=True)
    return zooms


def build(args: argparse.Namespace) -> dict:
    audit_path = Path(args.audit)
    audit = json.loads(audit_path.read_text(encoding="utf-8"))
    scenes = prepare_scenes(audit)
    scenes = scenes + fetch_supplemental_scenes(scenes)

    from audit_oman_sources import load_oman_satellite_boundary
    boundary, boundary_release = load_oman_satellite_boundary()
    to_mercator = Transformer.from_crs(
        "EPSG:4326", "EPSG:3857", always_xy=True).transform
    boundary_3857 = transform_geometry(to_mercator, boundary)
    if boundary_3857.is_empty or not boundary_3857.is_valid:
        raise ValueError("Projected Oman boundary is invalid")
    west, south, east, north = boundary_3857.bounds
    west = math.floor(west / RESOLUTION_METRES) * RESOLUTION_METRES
    north = math.ceil(north / RESOLUTION_METRES) * RESOLUTION_METRES
    width = int(math.ceil((east - west) / RESOLUTION_METRES))
    height = int(math.ceil((north - south) / RESOLUTION_METRES))
    pixel_count = width * height
    if pixel_count <= 0 or pixel_count > MAX_OUTPUT_PIXELS:
        raise ValueError(
            f"Satellite output grid is outside safe bounds: {width}x{height}")

    output = Path(args.output).resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    work = output.parent / "satellite-work"
    strips_dir = work / "strips"
    strips_dir.mkdir(parents=True, exist_ok=True)
    mbtiles = work / "oman-satellite.mbtiles"
    pmtiles = work / "oman-satellite.pmtiles"
    mosaic_vrt = work / "oman-satellite-rgb.vrt"
    # A failed prior run can leave a whole MBTiles/PMTiles/ZIP beside
    # the resumable strips.  Those outputs are regenerated, so free
    # them before building instead of carrying duplicates to the ZIP.
    _free_intermediates(mbtiles, pmtiles, mosaic_vrt,
                        output.with_suffix(output.suffix + ".tmp"))
    for stale in work.glob("oman-satellite.mbtiles-*"):
        _remove_path(stale)

    scene_records = []
    for scene in scenes:
        footprint = transform_geometry(to_mercator, scene["footprint"])
        scene_records.append({
            "itemId": scene["itemId"], "datetime": scene["datetime"],
            "visualUrl": scene["visualUrl"], "sclUrl": scene["sclUrl"],
            "bounds": list(footprint.bounds),
        })
    boundary_wkb = to_wkb(boundary_3857).hex()
    tasks = []
    for row in range(0, height, STRIP_HEIGHT):
        tasks.append({
            "row": row,
            "stripHeight": min(STRIP_HEIGHT, height - row),
            "width": width, "gridHeight": height,
            "west": west, "north": north,
            "boundaryWkb": boundary_wkb,
            "scenes": scene_records,
            "stripPath": str(strips_dir / f"strip-{row:06d}.tif"),
        })

    required = required_clear_coverage(args.minimum_clear_coverage)
    print(
        f"Clear-coverage gate enforced in code: {required:.2f}% "
        f"(workflow requested {args.minimum_clear_coverage:.2f}%; "
        f"the 99% floor always wins)", flush=True)
    build_started = time.monotonic()
    workers = int(os.environ.get(
        "SATELLITE_WORKERS", min(4, os.cpu_count() or 1)))
    workers = max(1, min(workers, len(tasks)))
    print(
        f"Satellite mosaic: {len(tasks)} strips, {workers} workers, "
        f"{len(scenes)} scenes", flush=True)
    results = []
    if workers == 1:
        for task in tasks:
            result = _build_strip(task)
            results.append(result)
            print(
                f"Strip row {result['row']} done"
                f"{' (cached)' if result['cached'] else ''}", flush=True)
    else:
        with concurrent.futures.ProcessPoolExecutor(
                max_workers=workers) as pool:
            futures = [pool.submit(_build_strip, task) for task in tasks]
            for future in concurrent.futures.as_completed(futures):
                result = future.result()
                results.append(result)
                done_clear = sum(r["clearPixels"] for r in results)
                done_boundary = sum(r["boundaryPixels"] for r in results)
                partial = (done_clear / done_boundary * 100.0
                           if done_boundary else 0.0)
                print(
                    f"Strip row {result['row']} done"
                    f"{' (cached)' if result['cached'] else ''} "
                    f"({len(results)}/{len(tasks)} strips, "
                    f"{time.monotonic() - build_started:.0f}s elapsed, "
                    f"verified-clear so far {partial:.4f}%)",
                    flush=True)
    results.sort(key=lambda r: r["row"])
    clear_pixels = sum(r["clearPixels"] for r in results)
    boundary_pixels = sum(r["boundaryPixels"] for r in results)
    if boundary_pixels <= 0:
        raise ValueError("No Oman boundary pixels were represented in the output grid")
    coverage = clear_pixels / boundary_pixels * 100.0
    print(
        f"Mosaic strips finished in "
        f"{time.monotonic() - build_started:.0f}s", flush=True)
    print(
        f"Clear-pixel coverage {coverage:.4f}% (required {required:.2f}%)",
        flush=True)
    if coverage < required:
        raise ValueError(
            f"Clear-pixel coverage {coverage:.2f}% is below required "
            f"{required:.2f}%; refusing package"
        )

    # gdal_translate MBTILES writes only the base zoom 14;
    # MINZOOM/MAXZOOM are metadata, not a pyramid (run #31: clear
    # coverage 99.9410%, then PMTiles zooms 14-14 failed validation).
    # The 5..13 overviews are built explicitly right after.
    subprocess.run(
        ["gdalbuildvrt", "-overwrite", str(mosaic_vrt)]
        + [r["path"] for r in results],
        check=True,
    )
    # -multi/-wo are gdalwarp-only flags; gdal_translate rejects them
    # ("unknown option") after the whole mosaic has been built.
    _translate_to_mbtiles(mosaic_vrt, mbtiles)
    _build_overviews(mbtiles)
    # Tiles now live in MBTiles.  The multi-gigabyte strip mosaic is
    # no longer needed; keeping it beside MBTiles+PMTiles+ZIP filled
    # the runner disk during packaging after the tiles were built.
    _free_intermediates(strips_dir, mosaic_vrt)
    subprocess.run(["pmtiles", "convert", str(mbtiles), str(pmtiles)], check=True)
    tile_info = validate_pmtiles(pmtiles)
    # PMTiles is validated; MBTiles (and SQLite sidecars) are a second
    # full copy of the tiles and must not survive into ZIP packaging.
    _free_intermediates(mbtiles)
    for sidecar in work.glob("oman-satellite.mbtiles-*"):
        _remove_path(sidecar)
    if pmtiles.stat().st_size > MAX_PACKAGE_BYTES:
        raise ValueError("Satellite PMTiles exceeds the strict package size limit")

    latest = max((scene["datetime"] for scene in scenes), default="")
    manifest = {
        "packageSchemaVersion": 1,
        "packageId": "oman-satellite-sentinel2",
        "version": dt.datetime.now(dt.timezone.utc).strftime("%Y.%m.%d") + ".7",
        "dataUpdatedAt": latest or dt.datetime.now(dt.timezone.utc).isoformat(),
        "region": "OM", "layerType": "satellite",
        "sources": [{
            "id": "sentinel-2-l2a", "name": "Copernicus Sentinel-2 L2A",
            "release": latest or "STAC-selected scene collection",
            "url": "https://earth-search.aws.element84.com/v1/collections/sentinel-2-c1-l2a",
            "license": "Copernicus Sentinel Data - free, full and open",
            "licenseUrl": "https://sentinels.copernicus.eu/documents/247904/690755/Sentinel_Data_Legal_Notice",
            "attribution": f"{ATTRIBUTION} {dt.datetime.now(dt.timezone.utc).year}",
        }, {
            "id": "geoboundaries-oman-adm0", "name": "geoBoundaries Open Oman ADM0",
            "release": boundary_release, "url": "https://www.geoboundaries.org/api/current/gbOpen/OMN/ADM0/",
            "license": "geoBoundaries gbOpen; see source metadata",
            "licenseUrl": "https://www.geoboundaries.org/api",
            "attribution": "geoBoundaries (gbOpen), Oman ADM0",
        }],
        "assets": [{
            "file": "oman-satellite.pmtiles", "role": "raster",
            "sourceId": "sentinel-2-l2a", "sha256": sha256(pmtiles),
            "encoding": "JPEG", "tileType": tile_info["tileType"],
        }],
        "dataQuality": {
            "nativeResolutionMetres": 10,
            "processingResolutionMetres": RESOLUTION_METRES,
            "crs": "EPSG:3857",
            "cloudMask": "Sentinel-2 SCL dilated 5px plus spectral cloud/shadow screens dilated 3px, single-pass temporal consistency, clearest-scene compositing",
            "maskedSclClasses": sorted(CLOUD_CLASSES),
            "selectedSceneCount": len(scenes),
            "clearPixelCoveragePercent": round(coverage, 4),
            "clearPixelCount": clear_pixels,
            "boundaryPixelCount": boundary_pixels,
            "tileCount": tile_info["tileCount"],
            "minZoom": tile_info["minZoom"],
            "maxZoom": tile_info["maxZoom"],
            "coverageMethod": "Verified clear pixels (SCL-clear and spectral/shadow-clean, or temporal-consistency verified) inside geoBoundaries Oman ADM0; filled-but-unverified pixels do not count.",
        },
    }
    temporary = output.with_suffix(output.suffix + ".tmp")
    _require_free_space(output.parent, pmtiles.stat().st_size + 16 * 1024 * 1024,
                        "satellite ZIP packaging")
    try:
        with zipfile.ZipFile(
                temporary, "w", compression=zipfile.ZIP_STORED) as archive:
            archive.writestr(
                "manifest.json",
                json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")
            archive.write(pmtiles, "assets/oman-satellite.pmtiles")
        # One streaming pass verifies both CRC and SHA-256; the former
        # testzip()+read() read the whole package twice.
        with zipfile.ZipFile(temporary) as archive:
            stored = json.loads(archive.read("manifest.json"))
            digest = hashlib.sha256()
            with archive.open("assets/oman-satellite.pmtiles") as stream:
                for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                    digest.update(chunk)
            if digest.hexdigest() != stored["assets"][0]["sha256"]:
                raise ValueError("Satellite PMTiles checksum mismatch")
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)
    # The verified ZIP is the package; do not leave PMTiles/work copies
    # to consume the disk of the following hybrid/complete steps.
    _free_intermediates(work)
    return {
        "package": str(output), "packageBytes": output.stat().st_size,
        "sha256": sha256(output), "sceneCount": len(scenes),
        "clearPixelCoveragePercent": round(coverage, 4),
        "boundaryPixelCount": boundary_pixels,
        "clearPixelCount": clear_pixels,
        "grid": {"width": width, "height": height,
                 "resolutionMetres": RESOLUTION_METRES},
        "tileInfo": tile_info,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--audit", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument(
        "--minimum-clear-coverage", type=float,
        default=DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT)
    args = parser.parse_args()
    if not 1 <= args.minimum_clear_coverage <= 100:
        parser.error("--minimum-clear-coverage must be between 1 and 100")
    try:
        print(json.dumps(build(args), ensure_ascii=False))
        return 0
    except Exception as exc:
        traceback.print_exc()
        print(f"Satellite package build failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
