"""Web-Mercator tile math for deterministic raster-DEM pyramid generation.

This module only calculates tile coordinates and bounds. It does not fetch,
clip, resample, or publish elevation data.
"""
from __future__ import annotations

import math

WEB_MERCATOR_MAX_LAT = 85.0511287798066


def _validate_zoom(zoom: int) -> int:
    if not isinstance(zoom, int) or isinstance(zoom, bool) or not 0 <= zoom <= 30:
        raise ValueError("zoom must be an integer from 0 through 30")
    return zoom


def lon_lat_to_tile(lon: float, lat: float, zoom: int) -> tuple[int, int]:
    """Return the XYZ tile containing a longitude/latitude coordinate."""
    zoom = _validate_zoom(zoom)
    lon, lat = float(lon), float(lat)
    if not math.isfinite(lon) or not math.isfinite(lat):
        raise ValueError("longitude and latitude must be finite")
    if not -180.0 <= lon <= 180.0 or not -90.0 <= lat <= 90.0:
        raise ValueError("coordinate is outside geographic limits")

    count = 1 << zoom
    # Longitude +180 belongs to the final tile, not the next world copy.
    x = min(count - 1, max(0, int(math.floor((lon + 180.0) / 360.0 * count))))
    clipped_lat = min(WEB_MERCATOR_MAX_LAT, max(-WEB_MERCATOR_MAX_LAT, lat))
    radians = math.radians(clipped_lat)
    y_float = (1.0 - math.asinh(math.tan(radians)) / math.pi) * 0.5 * count
    y = min(count - 1, max(0, int(math.floor(y_float))))
    return x, y


def tile_bounds(x: int, y: int, zoom: int) -> tuple[float, float, float, float]:
    """Return XYZ tile bounds as west, south, east, north in EPSG:4326."""
    zoom = _validate_zoom(zoom)
    count = 1 << zoom
    if any(not isinstance(v, int) or isinstance(v, bool) for v in (x, y)):
        raise ValueError("tile x and y must be integers")
    if not 0 <= x < count or not 0 <= y < count:
        raise ValueError("tile coordinate is outside the zoom matrix")

    def latitude(tile_y: float) -> float:
        return math.degrees(math.atan(math.sinh(math.pi * (1.0 - 2.0 * tile_y / count))))

    west = x / count * 360.0 - 180.0
    east = (x + 1) / count * 360.0 - 180.0
    north = latitude(y)
    south = latitude(y + 1)
    return west, south, east, north


def bbox_to_tile_range(
    west: float, south: float, east: float, north: float, zoom: int
) -> tuple[int, int, int, int]:
    """Return inclusive XYZ tile range (min_x, min_y, max_x, max_y).

    The geographic bbox must be ordered W,S,E,N and may not cross the
    antimeridian. Exact east/south tile edges are excluded from the range.
    """
    zoom = _validate_zoom(zoom)
    values = tuple(float(v) for v in (west, south, east, north))
    west, south, east, north = values
    if not all(math.isfinite(v) for v in values):
        raise ValueError("bbox coordinates must be finite")
    if not (-180.0 <= west < east <= 180.0 and -90.0 <= south < north <= 90.0):
        raise ValueError("bbox must be ordered W,S,E,N within geographic limits")

    min_x, min_y = lon_lat_to_tile(west, north, zoom)
    max_x, max_y = lon_lat_to_tile(
        math.nextafter(east, -math.inf),
        math.nextafter(south, math.inf),
        zoom,
    )
    return min_x, min_y, max_x, max_y


def tile_pixel_center_lon_lat(
    x: int, y: int, zoom: int, column: int, row: int, tile_size: int = 256
) -> tuple[float, float]:
    """Return the EPSG:4326 center coordinate of a pixel in an XYZ tile."""
    zoom = _validate_zoom(zoom)
    tile_bounds(x, y, zoom)  # validates tile coordinates
    if not isinstance(tile_size, int) or isinstance(tile_size, bool) or tile_size < 1:
        raise ValueError("tile_size must be a positive integer")
    if (not isinstance(column, int) or isinstance(column, bool)
            or not isinstance(row, int) or isinstance(row, bool)
            or not 0 <= column < tile_size or not 0 <= row < tile_size):
        raise ValueError("pixel column and row must be inside the tile")

    count = 1 << zoom
    world_x = (x + (column + 0.5) / tile_size) / count
    world_y = (y + (row + 0.5) / tile_size) / count
    lon = world_x * 360.0 - 180.0
    lat = math.degrees(math.atan(math.sinh(math.pi * (1.0 - 2.0 * world_y))))
    return lon, lat
