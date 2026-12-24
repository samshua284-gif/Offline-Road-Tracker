import hashlib
import json
import unittest

from shapely.geometry import LineString, Polygon, shape

from scripts.country_boundary import (
    clip_geojson_feature_to_country,
    clip_geometry_to_country,
    load_country_boundary,
    validate_boundary_manifest,
)


def boundary_fixture():
    geometry = {
        "type": "Polygon",
        "coordinates": [[[0, 0], [2, 0], [2, 2], [0, 2], [0, 0]]],
    }
    document = {
        "type": "FeatureCollection",
        "features": [{"type": "Feature", "properties": {"ISO_A2": "OM"},
                      "geometry": geometry}],
    }
    raw = json.dumps(document, separators=(",", ":")).encode()
    manifest = {
        "schemaVersion": 1, "countryCode": "OM", "countryName": "Oman",
        "boundaryFile": "boundary.geojson", "boundarySha256": hashlib.sha256(raw).hexdigest(),
        "crs": "EPSG:4326",
        "source": {
            "id": "test-national-boundary", "publisher": "Test authority",
            "dataset": "Administrative boundaries", "release": "2026-01",
            "sourceUrl": "https://example.org/boundaries", "retrievedAt": "2026-12-24",
            "license": "Test open licence", "licenseUrl": "https://example.org/license",
            "attribution": "Test authority", "authorityLevel": "national_official",
        },
    }
    return raw, manifest


class CountryBoundaryTests(unittest.TestCase):
    def test_loads_only_manifested_country_polygon(self):
        raw, manifest = boundary_fixture()
        boundary = load_country_boundary(raw, manifest, "OM")
        self.assertEqual(boundary.geom_type, "Polygon")
        self.assertAlmostEqual(boundary.area, 4.0)

    def test_rejects_bbox_without_polygon(self):
        raw, manifest = boundary_fixture()
        doc = json.loads(raw)
        doc["features"][0]["geometry"] = None
        changed = json.dumps(doc, separators=(",", ":")).encode()
        manifest["boundarySha256"] = hashlib.sha256(changed).hexdigest()
        with self.assertRaises(ValueError):
            load_country_boundary(changed, manifest, "OM")

    def test_rejects_wrong_country_even_when_bbox_matches(self):
        raw, manifest = boundary_fixture()
        with self.assertRaises(ValueError):
            load_country_boundary(raw, manifest, "AE")

    def test_rejects_missing_license_provenance(self):
        _raw, manifest = boundary_fixture()
        del manifest["source"]["licenseUrl"]
        with self.assertRaises(ValueError):
            validate_boundary_manifest(manifest)

    def test_rejects_mixed_boundary_sources(self):
        _raw, manifest = boundary_fixture()
        manifest["source"]["additionalSources"] = [{"id": "other"}]
        with self.assertRaises(ValueError):
            validate_boundary_manifest(manifest)

    def test_rejects_checksum_mismatch(self):
        raw, manifest = boundary_fixture()
        manifest["boundarySha256"] = "0" * 64
        with self.assertRaises(ValueError):
            load_country_boundary(raw, manifest, "OM")

    def test_clips_cross_border_geometry_to_actual_polygon(self):
        _raw, manifest = boundary_fixture()
        raw, manifest = boundary_fixture()
        boundary = load_country_boundary(raw, manifest, "OM")
        source = LineString([(-1, 1), (3, 1)])
        clipped = clip_geometry_to_country(source, boundary)
        self.assertEqual(list(clipped.coords), [(0.0, 1.0), (2.0, 1.0)])

    def test_rejects_geometry_wholly_outside_country(self):
        _raw, manifest = boundary_fixture()
        raw, manifest = boundary_fixture()
        boundary = load_country_boundary(raw, manifest, "OM")
        self.assertIsNone(clip_geometry_to_country(LineString([(3, 3), (4, 4)]), boundary))

    def test_clips_geojson_and_preserves_identity(self):
        raw, manifest = boundary_fixture()
        boundary = load_country_boundary(raw, manifest, "OM")
        feature = {
            "type": "Feature", "id": "source-17",
            "properties": {"name": "border road"},
            "geometry": {"type": "LineString", "coordinates": [[-1, 1], [3, 1]]},
        }
        result = clip_geojson_feature_to_country(feature, boundary)
        self.assertEqual(result["id"], "source-17")
        self.assertEqual(result["properties"], feature["properties"])
        self.assertEqual(shape(result["geometry"]).length, 2.0)

    def test_rejects_invalid_source_geometry_instead_of_repairing_it(self):
        _raw, manifest = boundary_fixture()
        raw, manifest = boundary_fixture()
        boundary = load_country_boundary(raw, manifest, "OM")
        invalid = Polygon([(0, 0), (2, 2), (0, 2), (2, 0), (0, 0)])
        with self.assertRaises(ValueError):
            clip_geometry_to_country(invalid, boundary)


if __name__ == "__main__":
    unittest.main()
