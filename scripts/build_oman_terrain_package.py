#!/usr/bin/env python3
"""Build a verified, country-clipped Oman Copernicus DEM raster-dem PMTiles package."""
from __future__ import annotations
import argparse, datetime as dt, hashlib, json, os, sqlite3, subprocess, urllib.request, zipfile
from pathlib import Path
from urllib.parse import urlparse

API = "https://www.geoboundaries.org/api/current/gbOpen/OMN/ADM0/"
ATTRIBUTION = "© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved"
BOUNDARY_ATTRIBUTION = "geoBoundaries (gbOpen), Oman ADM0; cite geoBoundaries and the boundary source metadata."
MAX_SOURCE_BYTES = 2 * 1024 * 1024 * 1024


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch_json(url: str) -> dict:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname != "www.geoboundaries.org":
        raise ValueError("Boundary metadata URL must use the official geoBoundaries HTTPS host")
    request = urllib.request.Request(url, headers={"User-Agent": "OfflineRoadTracker/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        raw = response.read(8 * 1024 * 1024 + 1)
    if len(raw) > 8 * 1024 * 1024:
        raise ValueError("Boundary metadata exceeds its size limit")
    value = json.loads(raw.decode("utf-8"))
    if not isinstance(value, dict):
        raise ValueError("geoBoundaries metadata must be an object")
    return value


def fetch_bytes(url: str, destination: Path, limit: int = 256 * 1024 * 1024) -> bytes:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in {"github.com", "raw.githubusercontent.com", "www.geoboundaries.org"}:
        raise ValueError("Boundary asset must use a trusted geoBoundaries/GitHub HTTPS host")
    request = urllib.request.Request(url, headers={"User-Agent": "OfflineRoadTracker/1.0"})
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(destination.suffix + ".part")
    total = 0
    try:
        with urllib.request.urlopen(request, timeout=120) as response, temporary.open("wb") as out:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > limit:
                    raise ValueError("Source asset exceeds configured size limit")
                out.write(chunk)
        temporary.replace(destination)
        return destination.read_bytes()
    finally:
        temporary.unlink(missing_ok=True)


def normalized_boundary(metadata: dict, output: Path) -> tuple[dict, dict, str]:
    url = metadata.get("gjDownloadURL")
    if not isinstance(url, str):
        raise ValueError("geoBoundaries metadata does not publish a GeoJSON download URL")
    raw_path = output.with_name("oman-boundary-source.geojson")
    raw = fetch_bytes(url, raw_path, 128 * 1024 * 1024)
    document = json.loads(raw.decode("utf-8"))
    if document.get("type") != "FeatureCollection" or not isinstance(document.get("features"), list):
        raise ValueError("Oman boundary is not a GeoJSON FeatureCollection")
    candidates = []
    for feature in document["features"]:
        props = feature.get("properties") or {}
        codes = [str(props.get(k, "")).strip().upper() for k in
                 ("shapeISO", "ISO_A3", "ISO3", "boundaryISO", "iso_a3")]
        if "OMN" in codes:
            candidates.append(feature)
    if len(candidates) != 1:
        raise ValueError(f"Expected exactly one Oman ADM0 feature identified as OMN; found {len(candidates)}")
    props = dict(candidates[0].get("properties") or {})
    props["ISO_A2"] = "OM"
    candidates[0]["properties"] = props
    normalized = {"type": "FeatureCollection", "features": [candidates[0]]}
    encoded = (json.dumps(normalized, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    output.write_bytes(encoded)
    license_text = str(metadata.get("license") or metadata.get("licenseDetail") or "geoBoundaries gbOpen; verify per-boundary license metadata")
    source = {
        "id": "geoboundaries-oman-adm0",
        "publisher": "William & Mary geoLab — geoBoundaries",
        "dataset": "geoBoundaries Open Oman ADM0",
        "release": str(metadata.get("boundaryID") or metadata.get("buildDate") or metadata.get("boundaryYearRepresented") or "current API snapshot"),
        "sourceUrl": API,
        "retrievedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        "license": license_text,
        "licenseUrl": "https://www.geoboundaries.org/api",
        "attribution": BOUNDARY_ATTRIBUTION,
        "authorityLevel": "global_reference",
    }
    manifest = {
        "schemaVersion": 1, "countryCode": "OM", "countryName": "Oman",
        "boundaryFile": output.name, "boundarySha256": hashlib.sha256(encoded).hexdigest(),
        "crs": "EPSG:4326", "source": source,
    }
    return normalized, manifest, url


def encode_terrarium_geotiff(source_path: Path, output_path: Path) -> dict:
    import numpy as np
    import rasterio
    from rasterio.windows import Window
    with rasterio.open(source_path) as src:
        if src.crs is None or src.crs.to_string() != "EPSG:3857":
            raise ValueError("Clipped DEM must be in EPSG:3857 before tile encoding")
        if src.count < 2:
            raise ValueError("Clipped DEM must contain elevation and alpha mask bands")
        profile = src.profile.copy()
        profile.update(driver="GTiff", count=4, dtype="uint8", nodata=None,
                       compress="DEFLATE", tiled=True, blockxsize=256, blockysize=256,
                       photometric="RGB", interleave="pixel")
        # Encode in row strips: the full 30 m Oman grid is over a billion
        # pixels, and whole-array float64 copies would exhaust build memory.
        minimum = None
        maximum = None
        valid_total = 0
        with rasterio.open(output_path, "w", **profile) as dst:
            for row in range(0, src.height, 512):
                height = min(512, src.height - row)
                window = Window(0, row, src.width, height)
                elevation = src.read(1, window=window).astype("float64")
                alpha = src.read(2, window=window)
                valid = (alpha > 0) & np.isfinite(elevation)
                if src.nodata is not None:
                    valid &= elevation != src.nodata
                if np.any(valid):
                    lo = float(elevation[valid].min())
                    hi = float(elevation[valid].max())
                    minimum = lo if minimum is None else min(minimum, lo)
                    maximum = hi if maximum is None else max(maximum, hi)
                    valid_total += int(valid.sum())
                packed = np.zeros(elevation.shape, dtype=np.uint32)
                packed[valid] = np.rint((elevation[valid] + 32768.0) * 256.0).astype(np.uint32)
                rgba = np.zeros((4, height, src.width), dtype=np.uint8)
                rgba[0] = ((packed >> 16) & 255).astype(np.uint8)
                rgba[1] = ((packed >> 8) & 255).astype(np.uint8)
                rgba[2] = (packed & 255).astype(np.uint8)
                rgba[3] = np.where(valid, 255, 0).astype(np.uint8)
                dst.write(rgba, window=window)
            dst.colorinterp = (rasterio.enums.ColorInterp.red, rasterio.enums.ColorInterp.green,
                               rasterio.enums.ColorInterp.blue, rasterio.enums.ColorInterp.alpha)
        if minimum is None or valid_total == 0:
            raise ValueError("Oman clipped DEM contains no valid elevation samples")
        if minimum < -32768 or maximum >= 32768:
            raise ValueError("Elevation values exceed Terrarium encoding limits")
        return {"minElevationMetres": minimum, "maxElevationMetres": maximum,
                "validPixelCount": valid_total, "width": int(src.width), "height": int(src.height)}


def render_shaded_relief(source_path: Path, output_path: Path) -> dict:
    """Pre-rendered shaded relief raster under the DEM hillshade.

    Field video: during zoom the DEM tiles for the new zoom arrive late
    and hillshade/color-relief drop to the flat background, so mountains
    flicker away. A plain raster layer keeps its parent tiles while
    zooming, so relief never disappears; the DEM layers above only add
    detail. Colour follows the same elevation ramp the app draws.
    """
    import numpy as np
    import rasterio
    from rasterio.windows import Window
    ramp_elev = np.array([-10, 0, 100, 300, 600, 1000, 1500, 2500, 3000], dtype="float64")
    ramp_rgb = np.array([
        [237, 227, 200], [231, 217, 184], [216, 185, 133], [196, 154, 99],
        [168, 126, 76], [166, 126, 85], [140, 104, 66], [112, 80, 47],
        [92, 65, 40]], dtype="float64")
    with rasterio.open(source_path) as src:
        profile = src.profile.copy()
        profile.update(driver="GTiff", count=4, dtype="uint8", nodata=None,
                       compress="DEFLATE", tiled=True, blockxsize=256, blockysize=256,
                       photometric="RGB", interleave="pixel")
        with rasterio.open(output_path, "w", **profile) as dst:
            for row in range(0, src.height, 512):
                height = min(512, src.height - row)
                halo_top = 1 if row > 0 else 0
                halo_bottom = 1 if row + height < src.height else 0
                window = Window(0, row - halo_top, src.width, height + halo_top + halo_bottom)
                elevation = src.read(1, window=window).astype("float64")
                alpha = src.read(2, window=window)
                valid = (alpha > 0) & np.isfinite(elevation)
                if src.nodata is not None:
                    valid &= elevation != src.nodata
                filled = np.where(valid, elevation, 0.0)
                dz_dy, dz_dx = np.gradient(filled, 30.0, 30.0)
                # Light from the north-west, matching the app hillshade.
                shade = np.clip(0.72 - 1.15 * (dz_dx - dz_dy) / np.sqrt(2.0), 0.42, 1.12)
                core = slice(halo_top, halo_top + height)
                elev_core = np.clip(filled[core], ramp_elev[0], ramp_elev[-1])
                rgba = np.zeros((4, height, src.width), dtype="uint8")
                for band in range(3):
                    colour = np.interp(elev_core, ramp_elev, ramp_rgb[:, band])
                    rgba[band] = np.clip(colour * shade[core], 0, 255).astype("uint8")
                rgba[3] = np.where(valid[core], 255, 0).astype("uint8")
                # JPEG relief tiles carry no alpha: paint outside-Oman with
                # the app terrain background so tile edges stay invisible.
                outside = ~valid[core]
                for band, bg in enumerate((231, 217, 184)):
                    rgba[band][outside] = bg
                dst.write(rgba, window=Window(0, row, src.width, height))
            dst.colorinterp = (rasterio.enums.ColorInterp.red, rasterio.enums.ColorInterp.green,
                               rasterio.enums.ColorInterp.blue, rasterio.enums.ColorInterp.alpha)
    return {"width": int(src.width), "height": int(src.height)}


def validate_pmtiles(path: Path) -> dict:
    with path.open("rb") as stream:
        header = stream.read(127)
    if len(header) < 127 or header[:7] != b"PMTiles" or header[7] != 3:
        raise ValueError("Terrain output is not a PMTiles v3 archive")
    u64 = lambda offset: int.from_bytes(header[offset:offset + 8], "little")
    if header[99] not in (2, 3) or u64(72) < 1:
        raise ValueError("Terrain PMTiles must contain non-empty raster tiles")
    if not (header[100] <= header[101] <= 22):
        raise ValueError("Terrain PMTiles zoom range is invalid")
    return {"tileType": header[99], "minZoom": header[100], "maxZoom": header[101],
            "tileCount": u64(72)}


def parent_tile(zoom: int, column: int, tms_row: int) -> tuple[int, int, int]:
    """Parent of an MBTiles (TMS row) tile, returned as (zoom, column, TMS row)."""
    xyz_row = (1 << zoom) - 1 - tms_row
    parent_zoom = zoom - 1
    return parent_zoom, column // 2, (1 << parent_zoom) - 1 - (xyz_row // 2)


def child_tiles(zoom: int, column: int, tms_row: int) -> list[tuple[int, int, int, int, int]]:
    """Children of an MBTiles tile as (zoom, column, TMS row, dx, dy-from-top)."""
    xyz_row = (1 << zoom) - 1 - tms_row
    children = []
    for dy in (0, 1):
        for dx in (0, 1):
            child_xyz_row = xyz_row * 2 + dy
            children.append((zoom + 1, column * 2 + dx,
                             (1 << (zoom + 1)) - 1 - child_xyz_row, dx, dy))
    return children


def _decode_tile(data: bytes):
    import numpy as np
    from rasterio.io import MemoryFile
    with MemoryFile(data) as memory:
        with memory.open() as dataset:
            return dataset.read().astype(np.uint8)


def _encode_tile(array, tile_format: str) -> bytes:
    from rasterio.io import MemoryFile
    profile = {"driver": tile_format, "height": array.shape[1], "width": array.shape[2],
               "count": array.shape[0], "dtype": "uint8"}
    if tile_format == "JPEG":
        profile["quality"] = 85
    with MemoryFile() as memory:
        with memory.open(**profile) as dataset:
            dataset.write(array)
        return memory.read()


def fill_low_zoom_tiles(mbtiles_path: Path, tile_format: str, resampling: str,
                        bands: int, background: tuple[int, ...]) -> list[int]:
    """Synthesise zoom 0..min-1 tiles that gdaladdo refuses to build.

    Proven in CI: gdaladdo on the Oman MBTiles stopped at zoom 7 (its
    overviews end at the 256 px tile/block size), so the pack failed the
    zoom-0 gate and relief vanished zoomed out. Downscaling the existing
    tiles level by level to zoom 0 is deterministic: nearest keeps valid
    Terrarium samples for the DEM, average is correct for relief colour.
    Returns the sorted zoom levels present after filling.
    """
    import numpy as np
    connection = sqlite3.connect(mbtiles_path)
    try:
        zooms = [row[0] for row in connection.execute(
            "SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level")]
        if not zooms:
            raise ValueError("Terrain MBTiles contains no tiles")
        for zoom in range(min(zooms) - 1, -1, -1):
            child_rows = connection.execute(
                "SELECT tile_column, tile_row, tile_data FROM tiles WHERE zoom_level = ?",
                (zoom + 1,)).fetchall()
            parents = {parent_tile(zoom + 1, column, row) for column, row, _ in child_rows}
            by_coord = {(column, row): data for column, row, data in child_rows}
            for _, parent_column, parent_row in sorted(parents):
                canvas = np.zeros((bands, 512, 512), dtype=np.uint8)
                for band, value in enumerate(background[:bands]):
                    canvas[band, :, :] = value
                for _, child_column, child_row, dx, dy in child_tiles(zoom, parent_column, parent_row):
                    data = by_coord.get((child_column, child_row))
                    if data is None:
                        continue
                    tile = _decode_tile(data)
                    if tile.shape[0] < bands:
                        pad = np.full((bands - tile.shape[0], tile.shape[1], tile.shape[2]),
                                      255, dtype=np.uint8)
                        tile = np.concatenate([tile, pad], axis=0)
                    tile = tile[:bands, :256, :256]
                    canvas[:, dy * 256:dy * 256 + tile.shape[1],
                           dx * 256:dx * 256 + tile.shape[2]] = tile
                if resampling == "nearest":
                    small = canvas[:, ::2, ::2]
                else:
                    small = np.rint(canvas.reshape(bands, 256, 2, 256, 2)
                                    .mean(axis=(2, 4))).astype(np.uint8)
                connection.execute(
                    "INSERT OR REPLACE INTO tiles (zoom_level, tile_column, tile_row, tile_data)"
                    " VALUES (?, ?, ?, ?)",
                    (zoom, parent_column, parent_row, _encode_tile(small, tile_format)))
        zooms = [row[0] for row in connection.execute(
            "SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level")]
        for name, value in (("minzoom", str(min(zooms))), ("maxzoom", str(max(zooms)))):
            connection.execute(
                "INSERT OR REPLACE INTO metadata (name, value) VALUES (?, ?)", (name, value))
        connection.commit()
        return zooms
    finally:
        connection.close()


def run(command: list[str]) -> None:
    subprocess.run(command, check=True)


def build(args: argparse.Namespace) -> dict:
    out = Path(args.output).resolve()
    work = out.parent / "terrain-work"
    work.mkdir(parents=True, exist_ok=True)
    metadata = fetch_json(API)
    boundary_path = work / "oman-boundary.geojson"
    _, boundary_manifest, boundary_url = normalized_boundary(metadata, boundary_path)
    from country_boundary import load_country_boundary
    boundary_bytes = boundary_path.read_bytes()
    boundary = load_country_boundary(boundary_bytes, boundary_manifest, "OM", "ISO_A2")
    west, south, east, north = boundary.bounds

    from download_copernicus_dem_tiles import BASES, fetch as fetch_cog, parse_tile_list
    base, resolution_code = BASES["glo30"]
    with urllib.request.urlopen(base + "/tileList.txt", timeout=60) as response:
        listing = response.read(32 * 1024 * 1024 + 1)
    if len(listing) > 32 * 1024 * 1024:
        raise ValueError("Copernicus GLO-30 tile index exceeds 32 MiB")
    from shapely.geometry import box
    candidates = parse_tile_list(listing.decode("utf-8-sig"), resolution_code)
    selected = [tile for tile in candidates if boundary.intersects(
        box(tile["west"], tile["south"], tile["east"], tile["north"]))]
    if not selected or len(selected) > 128:
        raise ValueError(f"Expected 1..128 GLO-30 tiles intersecting Oman boundary; found {len(selected)}")
    cog_dir = work / "dem-cogs"
    cog_dir.mkdir(parents=True, exist_ok=True)
    dem_tiles = []
    for tile in selected:
        name = tile["name"]
        source_url = f"{base}/{name}/{name}.tif"
        destination = cog_dir / f"{name}.tif"
        size, digest = fetch_cog(source_url, destination, 512 * 1024 * 1024)
        dem_tiles.append({**tile, "file": destination.name, "url": source_url,
                          "bytes": size, "sha256": digest})
    dem_manifest = {"dataset": "Copernicus DEM GLO-30", "tiles": dem_tiles}
    source_total = sum(int(tile["bytes"]) for tile in dem_tiles)
    if source_total > MAX_SOURCE_BYTES:
        raise ValueError("Downloaded DEM source tiles exceed the 2 GiB safety budget")

    vrt = work / "oman-dem.vrt"
    clipped = work / "oman-dem-3857.tif"
    encoded = work / "oman-terrain-terrarium.tif"
    mbtiles = work / "oman-terrain.mbtiles"
    pmtiles = work / "oman-terrain.pmtiles"
    cog_paths = [str(work / "dem-cogs" / tile["file"]) for tile in dem_tiles]
    run(["gdalbuildvrt", "-resolution", "highest", str(vrt), *cog_paths])
    # Nearest resampling for MBTILES overviews: bilinear averaging of
    # Terrarium-encoded RGB destroys elevation at low zooms, so relief
    # vanished zoomed out (field video). Nearest keeps valid encoded
    # elevation samples at every overview zoom (30 m native grid, zoom 13 pack).
    run(["gdalwarp", "-overwrite", "-cutline", str(boundary_path), "-crop_to_cutline",
         "-dstalpha", "-t_srs", "EPSG:3857", "-tr", "30", "30", "-r", "bilinear",
         "-multi", "-wo", "NUM_THREADS=2", "-co", "COMPRESS=DEFLATE",
         "-co", "TILED=YES", "-co", "BIGTIFF=IF_SAFER", str(vrt), str(clipped)])
    quality = encode_terrarium_geotiff(clipped, encoded)
    # Strict pyramid (field failure, every version): the published pack
    # contained zoom-12 tiles ONLY (PMTiles header min=max=12), so relief
    # existed at full zoom-in and vanished on zoom-out. gdal_translate
    # MBTILES writes only the base zoom; the overview pyramid must be
    # built explicitly with gdaladdo, exactly as the satellite pack does
    # (its header proves min 5 / max 11). Base zoom 12 matches the 30 m
    # native grid; zoom 13 would quadruple PNG DEM size for no new data.
    run(["gdal_translate", "-of", "MBTILES", "-co", "TILE_FORMAT=PNG",
         "-co", "MINZOOM=0", "-co", "MAXZOOM=12", "-co", "RESAMPLING=nearest",
         str(encoded), str(mbtiles)])
    run(["gdaladdo", "-r", "nearest", str(mbtiles),
         *(str(2 ** level) for level in range(1, 13))])
    # gdaladdo stopped at zoom 7 in CI; synthesise 6..0 strictly.
    dem_zooms = fill_low_zoom_tiles(mbtiles, "PNG", "nearest", 4, (0, 0, 0, 0))
    if dem_zooms != list(range(0, 13)):
        raise ValueError(f"Terrain DEM zoom pyramid must be exactly 0-12; found {dem_zooms}")
    run(["pmtiles", "convert", str(mbtiles), str(pmtiles)])
    tile_info = validate_pmtiles(pmtiles)
    if tile_info["tileType"] != 2:
        raise ValueError("Terrain DEM tiles must stay lossless PNG")
    if tile_info["minZoom"] != 0 or tile_info["maxZoom"] != 12:
        raise ValueError("Terrain pack must contain tiles from zoom 0 so relief survives zoom-out")
    relief_tif = work / "oman-terrain-relief.tif"
    relief_mbtiles = work / "oman-terrain-relief.mbtiles"
    relief_pmtiles = work / "oman-terrain-relief.pmtiles"
    render_shaded_relief(clipped, relief_tif)
    # Colour raster: averaging overviews is correct here (unlike the
    # Terrarium-encoded DEM, which must keep nearest samples). JPEG keeps
    # the relief pyramid small; outside-Oman is painted the app terrain
    # background colour in render_shaded_relief, so no alpha is needed.
    run(["gdal_translate", "-of", "MBTILES", "-co", "TILE_FORMAT=JPEG",
         "-co", "QUALITY=85",
         "-co", "MINZOOM=0", "-co", "MAXZOOM=12", "-co", "RESAMPLING=average",
         str(relief_tif), str(relief_mbtiles)])
    run(["gdaladdo", "-r", "average", str(relief_mbtiles),
         *(str(2 ** level) for level in range(1, 13))])
    relief_zooms = fill_low_zoom_tiles(relief_mbtiles, "JPEG", "average", 3, (231, 217, 184))
    if relief_zooms != list(range(0, 13)):
        raise ValueError(f"Terrain relief zoom pyramid must be exactly 0-12; found {relief_zooms}")
    run(["pmtiles", "convert", str(relief_mbtiles), str(relief_pmtiles)])
    relief_info = validate_pmtiles(relief_pmtiles)
    if relief_info["minZoom"] != 0 or relief_info["maxZoom"] != 12:
        raise ValueError("Terrain relief raster must contain tiles from zoom 0")
    if pmtiles.stat().st_size > MAX_SOURCE_BYTES:
        raise ValueError("Terrain PMTiles exceeds the 2 GiB package limit")

    source_release = str(metadata.get("boundaryYearRepresented") or metadata.get("buildDate") or "Copernicus DEM 2021 public AWS distribution")
    manifest = {
        "packageSchemaVersion": 1, "packageId": "oman-terrain-copernicus-glo30",
        "version": dt.datetime.now(dt.timezone.utc).strftime("%Y.%m.%d") + ".4",  # revision: strict zoom 0-12 pyramid (gdaladdo to 7 + synthesised 6-0), merged download must update incomplete packs
        "region": "OM", "layerType": "terrain",
        "sources": [
            {"id": "copernicus-dem-glo30", "name": "Copernicus DEM GLO-30",
             "url": "https://copernicus-dem-30m.s3.eu-central-1.amazonaws.com/",
             "release": "Copernicus DEM 2021 public AWS distribution",
             "license": "Copernicus DEM GLO-30 public terms",
             "licenseUrl": "https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM",
             "attribution": ATTRIBUTION},
            {"id": "geoboundaries-oman-adm0", "name": "geoBoundaries Open Oman ADM0",
             "url": API, "release": source_release,
             "license": boundary_manifest["source"]["license"],
             "licenseUrl": boundary_manifest["source"]["licenseUrl"],
             "attribution": BOUNDARY_ATTRIBUTION},
        ],
        "assets": [
            {"file": "oman-terrain-relief.pmtiles", "role": "raster",
             "sourceId": "copernicus-dem-glo30", "sha256": sha256(relief_pmtiles)},
            {"file": "oman-terrain.pmtiles", "role": "raster-dem",
             "sourceId": "copernicus-dem-glo30", "sha256": sha256(pmtiles),
             "encoding": "terrarium"},
        ],
        "dataQuality": {
            "elevationModelType": "DSM", "nativeResolutionMetres": 30,
            "processingResolutionMetres": 30, "tilePyramid": "zoom 0-12 strict: gdaladdo overviews plus synthesised low zooms, verified exact", "verticalUnits": "metres",
            "boundarySource": boundary_url, "boundarySha256": boundary_manifest["boundarySha256"],
            "sourceTileCount": len(dem_manifest["tiles"]), "sourceBytes": source_total,
            "validPixelCount": quality["validPixelCount"],
            "minElevationMetres": quality["minElevationMetres"],
            "maxElevationMetres": quality["maxElevationMetres"],
            "rasterWidth": quality["width"], "rasterHeight": quality["height"],
            "tileType": tile_info["tileType"], "minZoom": tile_info["minZoom"],
            "maxZoom": tile_info["maxZoom"], "tileCount": tile_info["tileCount"], "reliefTileCount": relief_info["tileCount"],
            "coverageNote": "Clipped to the geoBoundaries Oman ADM0 polygon. Copernicus DEM is a digital surface model (DSM), not bare-earth terrain."
        }
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    temporary = out.with_suffix(out.suffix + ".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_STORED) as archive:
            archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")
            archive.write(relief_pmtiles, "assets/oman-terrain-relief.pmtiles")
            archive.write(pmtiles, "assets/oman-terrain.pmtiles")
        with zipfile.ZipFile(temporary) as archive:
            if archive.testzip() is not None:
                raise ValueError("Terrain package ZIP failed CRC verification")
            stored = json.loads(archive.read("manifest.json"))
            for asset in stored["assets"]:
                data = archive.read("assets/" + asset["file"])
                if hashlib.sha256(data).hexdigest() != asset["sha256"]:
                    raise ValueError("Terrain PMTiles checksum differs from package manifest")
        temporary.replace(out)
    finally:
        temporary.unlink(missing_ok=True)
    return {"package": str(out), "packageBytes": out.stat().st_size,
            "sourceTileCount": len(dem_manifest["tiles"]), "tileInfo": tile_info,
            "quality": quality, "sha256": sha256(out)}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    print(json.dumps(build(args), ensure_ascii=False))


if __name__ == "__main__":
    main()
