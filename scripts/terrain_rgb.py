"""Lossless RGB encodings used by raster-dem tile formats.

This module converts individual elevation samples. It does not create a raster
pyramid or PMTiles archive; those require geospatial clipping and tiling.
"""
from __future__ import annotations

import math

_MAX_RGB = (1 << 24) - 1


def _validate_elevation(elevation_m: float) -> float:
    value = float(elevation_m)
    if not math.isfinite(value):
        raise ValueError("elevation must be finite")
    return value


def encode_mapbox_terrain_rgb(elevation_m: float) -> tuple[int, int, int]:
    """Encode metres as Mapbox Terrain-RGB (0.1 m quantization)."""
    value = _validate_elevation(elevation_m)
    packed = round((value + 10000.0) * 10.0)
    if not 0 <= packed <= _MAX_RGB:
        raise ValueError("elevation is outside the Mapbox Terrain-RGB range")
    return (packed >> 16, (packed >> 8) & 0xFF, packed & 0xFF)


def decode_mapbox_terrain_rgb(red: int, green: int, blue: int) -> float:
    """Decode one Mapbox Terrain-RGB pixel to metres."""
    packed = _pack_channels(red, green, blue)
    return packed * 0.1 - 10000.0


def encode_terrarium(elevation_m: float) -> tuple[int, int, int]:
    """Encode metres as Terrarium RGB (1/256 m quantization)."""
    value = _validate_elevation(elevation_m)
    packed = round((value + 32768.0) * 256.0)
    if not 0 <= packed <= _MAX_RGB:
        raise ValueError("elevation is outside the Terrarium range")
    return (packed >> 16, (packed >> 8) & 0xFF, packed & 0xFF)


def decode_terrarium(red: int, green: int, blue: int) -> float:
    """Decode one Terrarium RGB pixel to metres."""
    packed = _pack_channels(red, green, blue)
    return (packed >> 16) * 256.0 + ((packed >> 8) & 0xFF) + (packed & 0xFF) / 256.0 - 32768.0


def _pack_channels(red: int, green: int, blue: int) -> int:
    channels = (red, green, blue)
    if any(not isinstance(channel, int) or not 0 <= channel <= 255 for channel in channels):
        raise ValueError("RGB channels must be integers from 0 through 255")
    return (red << 16) | (green << 8) | blue
