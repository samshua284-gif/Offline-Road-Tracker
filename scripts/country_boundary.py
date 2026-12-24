"""Country-boundary validation and geometry clipping for provenance-safe map packages.

The module deliberately requires an explicit boundary polygon and a complete
single-source manifest. Bounding boxes are never accepted as country borders.
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any

try:
    from shapely.geometry import shape, mapping
    from shapely.geometry.base import BaseGeometry
except ImportError as exc:  # pragma: no cover - exercised by the CI dependency setup
    raise RuntimeError("shapely is required for country-boundary validation") from exc

REQUIRED_MANIFEST_FIELDS = {
    "schemaVersion", "countryCode", "countryName", "boundaryFile",
    "boundarySha256", "crs", "source",
}
REQUIRED_SOURCE_FIELDS = {
    "id", "publisher", "dataset", "release", "sourceUrl",
    "retrievedAt", "license", "licenseUrl", "attribution", "authorityLevel",
}
ALLOWED_AUTHORITY_LEVELS = {"national_official", "global_reference", "local_official"}
ALLOWED_LICENSE_SCHEMES = {"https"}


def validate_boundary_manifest(manifest: dict[str, Any]) -> None:
    """Reject incomplete, ambiguous, or multi-source boundary provenance."""
    if not isinstance(manifest, dict) or not REQUIRED_MANIFEST_FIELDS.issubset(manifest):
        missing = sorted(REQUIRED_MANIFEST_FIELDS - set(manifest or {}))
        raise ValueError(f"Boundary manifest is missing required fields: {missing}")
    if manifest.get("schemaVersion") != 1:
        raise ValueError("Unsupported country-boundary manifest schema")
    code = str(manifest.get("countryCode", ""))
    if len(code) != 2 or not code.isalpha() or code.upper() != code:
        raise ValueError("countryCode must be an uppercase ISO 3166-1 alpha-2 code")
    if not str(manifest.get("countryName", "")).strip():
        raise ValueError("countryName is required")
    if manifest.get("crs") != "EPSG:4326":
        raise ValueError("Country boundaries must explicitly use EPSG:4326")
    digest = str(manifest.get("boundarySha256", ""))
    if len(digest) != 64 or any(ch not in "0123456789abcdef" for ch in digest.lower()):
        raise ValueError("boundarySha256 must be a SHA-256 hex digest")
    source = manifest.get("source")
    if not isinstance(source, dict) or not REQUIRED_SOURCE_FIELDS.issubset(source):
        raise ValueError("Exactly one complete source record is required for a boundary")
    if source.get("authorityLevel") not in ALLOWED_AUTHORITY_LEVELS:
        raise ValueError("Boundary source authorityLevel is not recognized")
    for field in ("id", "publisher", "dataset", "release", "license", "attribution", "retrievedAt"):
        if not str(source.get(field, "")).strip():
            raise ValueError(f"Boundary source field {field} is required")
    for field in ("sourceUrl", "licenseUrl"):
        from urllib.parse import urlparse
        parsed = urlparse(str(source.get(field, "")))
        if parsed.scheme not in ALLOWED_LICENSE_SCHEMES or not parsed.netloc:
            raise ValueError(f"Boundary source {field} must be an HTTPS URL")
    if isinstance(source.get("additionalSources"), list) and source["additionalSources"]:
        raise ValueError("Do not combine boundary sources in one manifest; keep each source version separate")


def load_country_boundary(
    geojson_bytes: bytes,
    manifest: dict[str, Any],
    expected_country_code: str,
    country_code_property: str = "ISO_A2",
) -> BaseGeometry:
    """Load exactly one country polygon after manifest, checksum and identity checks."""
    validate_boundary_manifest(manifest)
    if manifest["countryCode"] != expected_country_code:
        raise ValueError("Boundary manifest country does not match the requested country")
    actual_digest = hashlib.sha256(geojson_bytes).hexdigest()
    if actual_digest != manifest["boundarySha256"].lower():
        raise ValueError("Country-boundary file checksum does not match its manifest")
    try:
        document = json.loads(geojson_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("Country-boundary asset must be valid UTF-8 GeoJSON") from exc
    if document.get("type") != "FeatureCollection" or not isinstance(document.get("features"), list):
        raise ValueError("Country-boundary asset must be a GeoJSON FeatureCollection")
    matches = [
        feature for feature in document["features"]
        if isinstance(feature, dict)
        and str((feature.get("properties") or {}).get(country_code_property, "")).upper()
        == expected_country_code
    ]
    if len(matches) != 1:
        raise ValueError(f"Expected exactly one boundary feature for {expected_country_code}; found {len(matches)}")
    geometry_doc = matches[0].get("geometry")
    if not isinstance(geometry_doc, dict) or geometry_doc.get("type") not in {"Polygon", "MultiPolygon"}:
        raise ValueError("Country boundary must be a Polygon or MultiPolygon")
    boundary = shape(geometry_doc)
    if boundary.is_empty or not boundary.is_valid:
        raise ValueError("Country boundary geometry is empty or invalid")
    min_x, min_y, max_x, max_y = boundary.bounds
    if min_x < -180 or max_x > 180 or min_y < -90 or max_y > 90:
        raise ValueError("Country boundary coordinates are outside WGS84 longitude/latitude ranges")
    if not (-180 <= min_x < max_x <= 180 and -90 <= min_y < max_y <= 90):
        raise ValueError("Country boundary has invalid WGS84 bounds")
    return boundary


def clip_geometry_to_country(geometry: BaseGeometry, boundary: BaseGeometry) -> BaseGeometry | None:
    """Clip source geometry to the verified country polygon; return None if outside."""
    if geometry is None or geometry.is_empty or not geometry.is_valid:
        raise ValueError("Source feature geometry must be non-empty and valid")
    if boundary is None or boundary.is_empty or not boundary.is_valid:
        raise ValueError("A verified, valid country polygon is required before clipping")
    clipped = geometry.intersection(boundary)
    if clipped.is_empty:
        return None
    if not clipped.is_valid:
        raise ValueError("Clipped source geometry is invalid; refusing lossy repair")
    return clipped


def clip_geojson_feature_to_country(
    feature: dict[str, Any], boundary: BaseGeometry
) -> dict[str, Any] | None:
    """Return a clipped GeoJSON feature while preserving source properties and ID."""
    if not isinstance(feature, dict) or feature.get("type") != "Feature":
        raise ValueError("Expected a GeoJSON Feature")
    geometry_doc = feature.get("geometry")
    if not isinstance(geometry_doc, dict):
        raise ValueError("Source feature has no geometry")
    clipped = clip_geometry_to_country(shape(geometry_doc), boundary)
    if clipped is None:
        return None
    result = dict(feature)
    result["geometry"] = mapping(clipped)
    return result
